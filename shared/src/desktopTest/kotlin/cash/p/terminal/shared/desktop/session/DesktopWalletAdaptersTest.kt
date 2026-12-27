package cash.p.terminal.shared.desktop.session

import cash.p.terminal.core.managers.DeletedAccountsCleanup
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.modules.walletconnect.WalletConnectAvailability
import cash.p.terminal.shared.desktop.DesktopAppExit
import cash.p.terminal.shared.desktop.DesktopWipeCoordinator
import cash.p.terminal.shared.desktop.vault.CreateOutcome
import cash.p.terminal.shared.desktop.vault.DesktopVaultFiles
import cash.p.terminal.shared.desktop.vault.UnlockOutcome
import cash.p.terminal.shared.desktop.vault.password
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAdapter
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IBalanceAdapter
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import com.reown.walletkit.client.WalletKit
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.core.signer.Signer
import io.horizontalsystems.ethereumkit.models.Chain
import io.mockk.every
import io.mockk.just
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.TimeSource

/** The desktop wallet services over the real graph; the EVM network stays paused, so no kit goes online. */
class DesktopWalletAdaptersTest {

    private val graph = DesktopWalletGraph(createTempDirectory("desktop-adapters").toFile()).start()

    private val adapterManager: IAdapterManager get() = graph.koin.get()
    private val ethereumKits: File get() = File(graph.koin.get<DesktopVaultFiles>().kitsDirectory, "ethereum")

    private val previousLogWriters = Logger.config.logWriterList
    private val errors = MutableStateFlow<List<String>>(emptyList()).also { errors ->
        Logger.setLogWriters(previousLogWriters + object : LogWriter() {
            override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
                if (severity >= Severity.Error) errors.update { it + "$tag: $message $throwable" }
            }
        })
    }

    @AfterTest
    fun tearDown() = runBlocking<Unit> {
        Logger.setLogWriters(previousLogWriters)
        graph.stop()
        graph.dataDirectory.deleteRecursively()
    }

    @Test
    fun receiveAddress_mnemonicAccount_isTheAndroidSignerAddress() = runBlocking<Unit> {
        val account = createWithOfflineEthereumAccount()
        val ethereum = wallet(ETHEREUM, account)
        graph.activeWallets.value = listOf(ethereum)
        awaitAdapter(ethereum)

        val address = adapterManager.getReceiveAdapterForWallet(ethereum)?.receiveAddress

        val seed = (account.type as AccountType.Mnemonic).seed
        assertEquals(Signer.address(seed, Chain.Ethereum).eip55, address)
        assertEquals(BIP39_VECTOR_ETHEREUM_ADDRESS, address)
    }

    @Test
    fun wipe_runningEvmAdapter_erasesTheVaultAndRequestsARelaunch() = runBlocking<Unit> {
        val account = createWithOfflineEthereumAccount()
        val ethereum = wallet(ETHEREUM, account)
        graph.activeWallets.value = listOf(ethereum)
        awaitAdapter(ethereum)
        val files = graph.koin.get<DesktopVaultFiles>()
        graph.checkPremiumUseCase.stopWarmUp()

        graph.koin.get<DesktopWipeCoordinator>().wipe()
        withTimeout(HANG_GUARD_MS) { graph.koin.get<DesktopAppExit>().requested.first { it } }

        verify { graph.relauncher.relaunch(wipeFailed = false) }
        assertTrue(files.slotFiles().none(File::exists), "a vault slot outlived the wipe")
        assertFalse(files.vaultDirectory.exists(), "the databases outlived the wipe")
        // A kit still writing after the wipe leaves files behind: the next vault starts without them.
        File(ethereumKits.apply { mkdirs() }, "residual.db").writeText("left over")
        graph.restart()
        assertEquals(CreateOutcome.SUCCESS, graph.vault.create(password()))
        assertFalse(File(ethereumKits, "residual.db").exists(), "the new vault kept a residual kit file")
    }

    @Test
    fun deletedAccountsCleanup_deletedEvmAccount_removesItsDirectoryAndNoOtherAccountsData() = runBlocking<Unit> {
        val account = createWithOfflineEthereumAccount()
        val other = mnemonicAccount(isBackedUp = true)
        graph.accountManager.save(other)
        graph.koin.get<OfflineModeManager>().persistAndPublish(other.id, BlockchainType.Ethereum, offline = true)
        val ethereum = wallet(ETHEREUM, account)
        val otherEthereum = wallet(ETHEREUM, other)
        graph.activeWallets.value = listOf(ethereum, otherEthereum)
        awaitAdapter(ethereum)
        awaitAdapter(otherEthereum)
        val directory = accountDirectory(account)
        val otherDirectory = accountDirectory(other)
        val otherFiles = otherDirectory.walkTopDown().filter(File::isFile).toList()
        val otherKey = checkNotNull(graph.vault.openSession()?.kitKey(other.id, "evm")).bytes.copyOf()
        assertTrue(directory.walkTopDown().count(File::isFile) > 1, "the EVM adapter created no kit database")

        graph.accountManager.delete(account.id)
        graph.activeWallets.value = emptyList()
        graph.restart()
        assertEquals(UnlockOutcome.Success, graph.vault.unlock(password()))
        withWalletConnectAvailable { graph.koin.get<DeletedAccountsCleanup>().invoke() }

        assertFalse(directory.exists(), "the directory of the deleted account stayed")
        assertTrue(otherFiles.all(File::exists), "files of another account: ${otherFiles.filterNot(File::exists)}")
        assertContentEquals(otherKey, graph.vault.openSession()?.kitKey(other.id, "evm")?.bytes)
    }

    /** The SDK does not start in this graph, and without it no account counts as cleaned. */
    private suspend fun withWalletConnectAvailable(block: suspend () -> Unit) {
        mockkObject(WalletKit)
        try {
            every { WalletKit.deleteSessionsLocally(any()) } just runs
            graph.koin.get<WalletConnectAvailability>().onInitialized()
            block()
        } finally {
            unmockkObject(WalletKit)
        }
    }

    /** Ends at the adapter or at its creation error; the guard only stops a hang, a loaded runner is just slow. */
    private suspend fun awaitAdapter(wallet: Wallet): IBalanceAdapter {
        val started = TimeSource.Monotonic.markNow()
        val adapter = withTimeoutOrNull(HANG_GUARD_MS) {
            merge<IBalanceAdapter?>(
                flow { emit(adapterManager.awaitAdapterForWallet<IBalanceAdapter>(wallet, HANG_GUARD_MS)) },
                errors.filter { logged -> logged.any(::isAdapterCreationError) }.map { null },
            ).first()
        }
        return adapter ?: fail(
            "no adapter for ${wallet.token.coin.code} after ${started.elapsedNow()}; " +
                "initializing=${adapterManager.initializationInProgressFlow.value}, " +
                "now=${adapterManager.getAdapterForWallet<IAdapter>(wallet)}, " +
                "errors=${errors.value}"
        )
    }

    private fun isAdapterCreationError(logged: String) =
        logged.startsWith("AdapterFactory:") || logged.startsWith("AdapterManager:")

    /** Offline before any adapter exists, so the EVM kit never starts its sync. */
    private suspend fun createWithOfflineEthereumAccount(): Account {
        assertEquals(CreateOutcome.SUCCESS, graph.vault.create(password()))
        val account = mnemonicAccount(isBackedUp = true)
        graph.accountManager.save(account)
        graph.koin.get<OfflineModeManager>().persistAndPublish(account.id, BlockchainType.Ethereum, offline = true)
        return account
    }

    private fun accountDirectory(account: Account): File = graph.koin.get<DesktopVaultFiles>()
        .accountStoreDirectory(checkNotNull(graph.vault.openSession()?.account(account.id)).storageId)

    private fun wallet(token: Token, account: Account): Wallet =
        requireNotNull(graph.koin.get<WalletFactory>().create(token, account, null))

    private companion object {
        const val HANG_GUARD_MS = 180_000L

        // m/44'/60'/0'/0/0 of the BIP-39 "abandon ... about" phrase.
        const val BIP39_VECTOR_ETHEREUM_ADDRESS = "0x9858EfFD232B4033E47d90003D41EC34EcaEda94"

        val ETHEREUM = Token(
            coin = Coin(uid = "ethereum", name = "Ethereum", code = "ETH"),
            blockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null),
            type = TokenType.Native,
            decimals = 18,
        )
    }
}

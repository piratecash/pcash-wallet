package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.IAccountFactory
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.RestoreSettings
import cash.p.terminal.core.managers.RestoreSettingsManager
import cash.p.terminal.core.managers.WordsManager
import cash.p.terminal.core.providers.PredefinedBlockchainSettingsProvider
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.modules.createaccount.CreateMnemonicAccountUseCase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IWalletStorage
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class EmergencyDestinationPreparerTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val source = testAccount("source", level = 2)
    private val destination = testAccount("destination", level = 2)
    private val btc = testToken(BlockchainType.Bitcoin, code = "BTC")
    private val xmr = testToken(BlockchainType.Monero, code = "XMR")
    private val accountFactory = mockk<IAccountFactory> {
        every { getNextAccountName() } returns "Wallet 3"
        every { account(any(), any(), any(), any(), any()) } answers {
            Account("new", firstArg(), secondArg(), thirdArg(), level = 0, isBackedUp = arg(3), isFileBackedUp = arg(4))
        }
    }
    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val predefinedSettings = mockk<PredefinedBlockchainSettingsProvider>(relaxed = true)
    private val restoreSettingsManager = mockk<RestoreSettingsManager>(relaxed = true) {
        every { settings(any(), BlockchainType.Monero) } returns RestoreSettings()
    }
    private val walletUseCase = mockk<WalletUseCase>(relaxed = true)
    private val walletStorage = mockk<IWalletStorage> { coEvery { wallets(any()) } returns emptyList() }
    private val storageRouter = mockk<StorageRouter> {
        every { account(any()) } returns mockk { coEvery { moneroFileDao().getAssociatedRecord(any()) } returns null }
        every { levelOf(any()) } returns 0
        every { levelOf(source.id) } returns source.level
        justRun { setLevel(any(), any()) }
    }
    private val createAccountUseCase = CreateMnemonicAccountUseCase(
        accountFactory = accountFactory,
        wordsManager = WordsManager(Mnemonic()),
        accountManager = accountManager,
        predefinedBlockchainSettingsProvider = predefinedSettings,
        restoreSettingsManager = restoreSettingsManager,
    )
    private val preparer = EmergencyDestinationPreparer(
        createAccountUseCase = createAccountUseCase,
        accountFactory = accountFactory,
        walletUseCase = walletUseCase,
        walletStorage = walletStorage,
        restoreSettingsManager = restoreSettingsManager,
        predefinedBlockchainSettingsProvider = predefinedSettings,
        storageRouter = storageRouter,
        dispatcherProvider = TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)),
    )

    @Test
    fun newAccount_source_12WordsNoPassphraseSourceLevelNotBackedUp() = runTest(dispatcher) {
        val account = checkNotNull(preparer.newAccount(source))

        val type = account.type as AccountType.Mnemonic
        assertEquals(12, type.words.size)
        assertEquals("", type.passphrase)
        assertEquals(source.level, account.level)
        assertEquals(AccountOrigin.Created, account.origin)
        assertEquals(false, account.isBackedUp)
        verify(exactly = 0) { accountManager.save(any(), any()) }
    }

    @Test
    fun newAccount_sourceMovedToDuressOnlyInStorage_takesStoredLevel() = runTest(dispatcher) {
        every { storageRouter.levelOf(source.id) } returns 3

        assertEquals(3, checkNotNull(preparer.newAccount(source)).level)
    }

    @Test
    fun newAccount_sourceNotInStorage_none() = runTest(dispatcher) {
        every { storageRouter.levelOf(source.id) } returns null

        assertNull(preparer.newAccount(source))
    }

    @Test
    fun prepare_newDestination_savesInactiveWithBirthdaysAndEnablesOnlySentTokens() = runTest(dispatcher) {
        val newAccount = checkNotNull(preparer.newAccount(source))

        preparer.prepare(plan(newAccount, isNew = true, planned(btc), skipped(xmr)))

        verifyOrder {
            accountManager.save(newAccount, false)
            predefinedSettings.prepareNew(newAccount, BlockchainType.Zcash)
            predefinedSettings.prepareNew(newAccount, BlockchainType.Monero)
        }
        coVerify { walletUseCase.createWallets(newAccount, setOf(btc)) }
    }

    @Test
    fun prepare_newDestinationStoredAtRootLevel_movedToSourceLevel() = runTest(dispatcher) {
        val newAccount = checkNotNull(preparer.newAccount(source))

        preparer.prepare(plan(newAccount, isNew = true, planned(btc)))

        verifyOrder {
            accountManager.save(newAccount, false)
            storageRouter.setLevel(listOf(newAccount.id), source.level)
        }
    }

    @Test
    fun prepare_newDestinationStoredAtSourceLevel_notMoved() = runTest(dispatcher) {
        every { storageRouter.levelOf(any()) } returns source.level

        preparer.prepare(plan(checkNotNull(preparer.newAccount(source)), isNew = true, planned(btc)))

        verify(exactly = 0) { storageRouter.setLevel(any(), any()) }
    }

    @Test
    fun prepare_existingDestinationTokenAlreadyEnabled_enablesNothing() = runTest {
        coEvery { walletStorage.wallets(destination) } returns listOf(testWallet(btc, destination))

        preparer.prepare(plan(destination, isNew = false, planned(btc)))

        verify(exactly = 0) { accountManager.save(any(), any()) }
        coVerify(exactly = 0) { walletUseCase.createWallets(any(), any()) }
    }

    @Test
    fun prepare_moneroWithoutFilesOrBirthday_savesRestoreHeight() = runTest {
        preparer.prepare(plan(destination, isNew = false, planned(xmr)))

        verify { predefinedSettings.prepareNew(destination, BlockchainType.Monero) }
    }

    @Test
    fun prepare_moneroWithBirthday_keepsIt() = runTest {
        every { restoreSettingsManager.settings(destination, BlockchainType.Monero) } returns
            RestoreSettings().apply { birthdayHeight = 3_000_000 }

        preparer.prepare(plan(destination, isNew = false, planned(xmr)))

        verify(exactly = 0) { predefinedSettings.prepareNew(any(), any()) }
    }

    private fun planned(token: Token) = asset(token, AssetState.Planned(BigDecimal.ONE, BigDecimal.ZERO, token, null))

    private fun skipped(token: Token) = asset(token, AssetState.Skipped(SkipReason.BelowFee))

    private fun asset(token: Token, state: AssetState) = PlannedAsset(
        wallet = testWallet(token, source),
        destinationAddress = "to",
        destinationTokenQueryId = null,
        destinationToken = token,
        sourceAddress = "from",
        state = state,
        lockedAmount = BigDecimal.ZERO,
    )

    private fun plan(destination: Account, isNew: Boolean, vararg assets: PlannedAsset) = EmergencyTransferPlan(
        source = source,
        destination = destination,
        isNewDestination = isNew,
        feeLevel = FeeLevel.Normal,
        assets = assets.toList(),
    )
}

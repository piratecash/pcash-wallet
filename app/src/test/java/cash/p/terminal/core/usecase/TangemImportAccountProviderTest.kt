package cash.p.terminal.core.usecase

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.modules.balance.BalanceCache
import cash.p.terminal.tangem.domain.TangemConfig
import cash.p.terminal.tangem.domain.usecase.SourceWalletLoadResult
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IBalanceAdapter
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class TangemImportAccountProviderTest {

    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val walletManager = mockk<IWalletManager>(relaxed = true)
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private val balanceCache = mockk<BalanceCache>(relaxed = true)
    private val walletFactory = WalletFactory(
        mockk<HardwareWalletTokenPolicy> {
            every { isSupported(any<BlockchainType>(), any()) } returns true
        },
    )

    @Test
    fun loadSourceWallet_accountNotVisible_returnsNotVisible() = runTest {
        every { accountManager.account("missing") } returns null

        val result = provider().loadSourceWallet("missing")

        assertIs<SourceWalletLoadResult.NotVisible>(result)
    }

    @Test
    fun loadSourceWallet_unbackedUpAccount_returnsIneligible() = runTest {
        val account = mnemonicAccount(isBackedUp = false, isFileBackedUp = false)
        every { accountManager.account(account.id) } returns account

        val result = provider().loadSourceWallet(account.id)

        assertIs<SourceWalletLoadResult.Ineligible>(result)
    }

    @Test
    fun loadSourceWallet_ledgerMnemonic_returnsIneligible() = runTest {
        val account = mnemonicAccount(scheme = MnemonicScheme.Ledger)
        every { accountManager.account(account.id) } returns account

        val result = provider().loadSourceWallet(account.id)

        assertIs<SourceWalletLoadResult.Ineligible>(result)
    }

    @Test
    fun loadSourceWallet_tonW5JettonOnly_normalizesKeyQueryToNativeAndTargetToW5() = runTest {
        val account = mnemonicAccount()
        val w5Jetton = wallet(account, BlockchainType.Ton, "TON", TokenType.TonW5Jetton("EQ_JETTON"))
        every { accountManager.account(account.id) } returns account
        coEvery { walletManager.getWallets(account) } returns listOf(w5Jetton)

        val result = assertIs<SourceWalletLoadResult.Loaded>(provider().loadSourceWallet(account.id))

        assertEquals(listOf(TokenQuery(BlockchainType.Ton, TokenType.Native)), result.data.derivationQueries)
        assertEquals(listOf(TokenQuery(BlockchainType.Ton, TokenType.TonW5Native)), result.data.verificationTargets)
    }

    @Test
    fun loadSourceWallet_zeroSupportedWallets_usesTangemDefaultTokens() = runTest {
        val account = mnemonicAccount()
        val monero = wallet(account, BlockchainType.Monero, "XMR", TokenType.Native)
        every { accountManager.account(account.id) } returns account
        coEvery { walletManager.getWallets(account) } returns listOf(monero)
        every { adapterManager.getBalanceAdapterForWallet(monero) } returns null
        every { balanceCache.getCache(monero) } returns BalanceData(available = BigDecimal.ZERO)

        val result = assertIs<SourceWalletLoadResult.Loaded>(provider().loadSourceWallet(account.id))

        assertEquals(normalizeKeyQueries(TangemConfig.getDefaultTokens), result.data.derivationQueries)
        assertEquals(normalizeVerificationTargets(TangemConfig.getDefaultTokens), result.data.verificationTargets)
        assertEquals(1, result.data.unsupportedAssets.size)
        assertEquals(BigDecimal.ZERO, result.data.unsupportedAssets.single().balanceTotal)
    }

    @Test
    fun loadSourceWallet_syncedAdapterAndCacheFallback_computesAccurateTotals() = runTest {
        val account = mnemonicAccount()
        val sol = wallet(account, BlockchainType.Solana, "SOL", TokenType.Native)
        val zec = wallet(
            account,
            BlockchainType.Zcash,
            "ZEC",
            TokenType.AddressSpecTyped(TokenType.AddressSpecType.Unified),
        )
        val bchType0 = wallet(
            account,
            BlockchainType.BitcoinCash,
            "BCH",
            TokenType.AddressTyped(TokenType.AddressType.Type0),
        )
        val syncedAdapter = mockk<IBalanceAdapter> {
            every { balanceState } returns AdapterState.Synced
            every { balanceData } returns BalanceData(available = BigDecimal("1.5"))
        }
        val unsyncedAdapter = mockk<IBalanceAdapter> {
            every { balanceState } returns AdapterState.Syncing()
            every { balanceData } returns BalanceData(available = BigDecimal.ZERO)
        }
        every { accountManager.account(account.id) } returns account
        coEvery { walletManager.getWallets(account) } returns listOf(sol, zec, bchType0)
        every { adapterManager.getBalanceAdapterForWallet(sol) } returns syncedAdapter
        every { adapterManager.getAdjustedBalanceData(sol) } returns BalanceData(
            available = BigDecimal("1.2"),
            pending = BigDecimal("0.3"),
        )
        every { adapterManager.getBalanceAdapterForWallet(zec) } returns unsyncedAdapter
        every { balanceCache.getCache(zec) } returns BalanceData(
            available = BigDecimal("2.0"),
            timeLocked = BigDecimal("0.5"),
        )
        every { adapterManager.getBalanceAdapterForWallet(bchType0) } returns null
        every { balanceCache.getCache(bchType0) } returns null

        val result = assertIs<SourceWalletLoadResult.Loaded>(provider().loadSourceWallet(account.id))

        val totalsById = result.data.unsupportedAssets.associate { it.tokenQueryId to it.balanceTotal }
        assertEquals(BigDecimal("1.5"), totalsById[sol.tokenQuery.id])
        assertEquals(BigDecimal("2.5"), totalsById[zec.tokenQuery.id])
        assertNull(totalsById[bchType0.tokenQuery.id])
    }

    @Test
    fun loadStep4Snapshot_unsupportedAssets_preservesZeroAndBadge() = runTest {
        val account = mnemonicAccount()
        val bchType0 = wallet(
            account,
            BlockchainType.BitcoinCash,
            "BCH",
            TokenType.AddressTyped(TokenType.AddressType.Type0),
        )
        every { accountManager.account(account.id) } returns account
        coEvery { walletManager.getWallets(account) } returns listOf(bchType0)
        every { adapterManager.getBalanceAdapterForWallet(bchType0) } returns null
        every { balanceCache.getCache(bchType0) } returns BalanceData(available = BigDecimal.ZERO)

        val snapshot = requireNotNull(provider().loadStep4Snapshot(account.id))

        assertEquals(setOf(bchType0.tokenQuery.id), snapshot.unsupportedTokenQueryIds)
        val item = snapshot.unsupportedAssets.single()
        assertEquals(BigDecimal.ZERO, item.balanceTotal)
        assertEquals(bchType0.badge, item.badge)
    }

    @Test
    fun observeSourceAccountAvailability_accountRemoved_emitsTrueThenFalse() = runTest {
        val account = mnemonicAccount()
        val accountsFlow = MutableSharedFlow<List<Account>>()
        var visible = true
        every { accountManager.accountsFlow } returns accountsFlow
        every { accountManager.account(account.id) } answers { if (visible) account else null }

        val emitted = mutableListOf<Boolean>()
        val job = launch {
            provider().observeSourceAccountAvailability(account.id).take(2).toList(emitted)
        }
        advanceUntilIdle()
        accountsFlow.emit(listOf(account))
        advanceUntilIdle()
        visible = false
        accountsFlow.emit(emptyList())
        advanceUntilIdle()
        job.join()

        assertEquals(listOf(true, false), emitted)
    }

    @Test
    fun normalizeVerificationTargets_mixedTonVersions_keepsBothTargetsDistinct() {
        val targets = normalizeVerificationTargets(
            listOf(
                TokenQuery(BlockchainType.Ton, TokenType.Jetton("EQ_V4")),
                TokenQuery(BlockchainType.Ton, TokenType.TonW5Jetton("EQ_W5")),
                TokenQuery(BlockchainType.Stellar, TokenType.Asset("USDC", "GISSUER")),
            ),
        )

        assertEquals(
            listOf(
                TokenQuery(BlockchainType.Ton, TokenType.Native),
                TokenQuery(BlockchainType.Ton, TokenType.TonW5Native),
                TokenQuery(BlockchainType.Stellar, TokenType.Native),
            ),
            targets,
        )
    }

    @Test
    fun retireResetHardwareAccount_matchingCardId_deletesOnlyMatchingHardwareAccount() = runTest {
        val matching = Account(
            id = "hw-match",
            name = "Tangem 1",
            type = AccountType.HardwareCard("CARD-1", 1, "pk1", 0),
            origin = AccountOrigin.Restored,
            level = 0,
        )
        val other = Account(
            id = "hw-other",
            name = "Tangem 2",
            type = AccountType.HardwareCard("CARD-2", 1, "pk2", 0),
            origin = AccountOrigin.Restored,
            level = 0,
        )
        every { accountManager.accounts } returns listOf(matching, other, mnemonicAccount())

        provider().retireResetHardwareAccount("CARD-1")

        coVerify(exactly = 1) { accountManager.delete("hw-match") }
        coVerify(exactly = 0) { accountManager.delete("hw-other") }
        coVerify(exactly = 0) { accountManager.delete("src-1") }
    }

    private fun TestScope.provider(): TangemImportAccountProvider = TangemImportAccountProvider(
        accountManager = accountManager,
        walletManager = walletManager,
        adapterManager = adapterManager,
        balanceCache = balanceCache,
        dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler), backgroundScope),
    )

    private fun mnemonicAccount(
        id: String = "src-1",
        isBackedUp: Boolean = true,
        isFileBackedUp: Boolean = false,
        scheme: MnemonicScheme = MnemonicScheme.Standard,
    ): Account = Account(
        id = id,
        name = "Software",
        type = AccountType.Mnemonic(TEST_WORDS, passphrase = "", scheme = scheme),
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = isBackedUp,
        isFileBackedUp = isFileBackedUp,
    )

    private fun wallet(
        account: Account,
        blockchainType: BlockchainType,
        code: String,
        tokenType: TokenType,
    ): Wallet {
        val token = Token(
            coin = Coin(uid = code.lowercase(), name = code, code = code),
            blockchain = Blockchain(type = blockchainType, name = blockchainType.uid, eip3091url = null),
            type = tokenType,
            decimals = 8,
        )
        return requireNotNull(walletFactory.create(token, account, null))
    }

    private val Wallet.tokenQuery: TokenQuery
        get() = token.tokenQuery

    private companion object {
        val TEST_WORDS = listOf(
            "abandon", "abandon", "abandon", "abandon",
            "abandon", "abandon", "abandon", "abandon",
            "abandon", "abandon", "abandon", "about",
        )
    }
}

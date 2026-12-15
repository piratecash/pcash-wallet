package cash.p.terminal.modules.balance

import cash.p.terminal.core.managers.EvmSyncSourceManager
import cash.p.terminal.core.managers.UserDeletedWalletManager
import cash.p.terminal.core.usecase.OfflineModeUseCase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.zcashDisableTokenQueryIds
import cash.p.terminal.wallet.zcashMnemonicAccount
import cash.p.terminal.wallet.zcashTransparentWallet
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.tonkit.Address
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Observable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

class BalanceActiveWalletRepositoryTest {

    private val walletManager = mockk<IWalletManager>(relaxed = true)
    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val walletsAccountId = MutableStateFlow<String?>(null)
    private val userDeletedWalletManager = mockk<UserDeletedWalletManager>(relaxed = true)
    private val offlineModeUseCase = mockk<OfflineModeUseCase>(relaxed = true)
    private val evmSyncSourceManager = mockk<EvmSyncSourceManager>()

    private val account = zcashMnemonicAccount()

    private fun createRepository(): BalanceActiveWalletRepository {
        every { walletManager.activeWalletsFlow } returns MutableStateFlow(emptyList())
        every { walletManager.activeWalletsAccountIdFlow } returns walletsAccountId
        every { evmSyncSourceManager.syncSourceObservable } returns Observable.never()
        return BalanceActiveWalletRepository(
            walletManager,
            accountManager,
            userDeletedWalletManager,
            offlineModeUseCase,
            evmSyncSourceManager,
        )
    }

    @Test
    fun itemsObservable_walletsOfAnotherAccount_emitsNothing() {
        every { accountManager.activeAccount } returns account
        walletsAccountId.value = "previous"

        createRepository().itemsObservable.test().assertNoValues()
    }

    @Test
    fun itemsObservable_activeAccountWalletsLoaded_emitsThem() {
        val wallet = bitcoinWallet()
        every { accountManager.activeAccount } returns account
        every { walletManager.activeWallets } returns listOf(wallet)
        val items = createRepository().itemsObservable.test()

        walletsAccountId.value = account.id

        assertEquals(listOf(wallet), items.values().last())
    }

    @Test
    fun itemsObservable_activeAccountHasNoWallets_emitsEmptyList() {
        every { accountManager.activeAccount } returns account
        every { walletManager.activeWallets } returns emptyList()
        walletsAccountId.value = account.id

        val emitted = createRepository().itemsObservable.test().values()

        assertEquals(listOf(emptyList<Wallet>()), emitted.distinct())
    }

    @Test
    fun disable_regularWallet_resetsOfflineModeAfterDeletion() = runTest {
        val wallet = bitcoinWallet()

        createRepository().disable(wallet)

        coVerifyOrder {
            walletManager.deleteByWallet(wallet)
            offlineModeUseCase.resetIfBlockchainRemoved(account, BlockchainType.Bitcoin)
        }
    }

    @Test
    fun disable_zcashWallet_resetsOfflineModeAfterGroupedDeletion() = runTest {
        val wallet = zcashTransparentWallet(account)

        createRepository().disable(wallet)

        coVerifyOrder {
            walletManager.deleteByTokenQueryIds(account.id, zcashDisableTokenQueryIds)
            offlineModeUseCase.resetIfBlockchainRemoved(account, BlockchainType.Zcash)
        }
    }

    @Test
    fun disable_tonJettonEqWithAliases_marksAndDeletesSameAccountAndVersionAliasesOnly() = runTest {
        val eqWallet = tonJettonWallet(TokenType.Jetton(TON_USDT_MASTER), account)
        val uqWallet = tonJettonWallet(TokenType.Jetton(nonBounceableMaster), account)
        val rawWallet = tonJettonWallet(TokenType.Jetton(RAW_TON_USDT_MASTER), account)
        val w5Wallet = tonJettonWallet(TokenType.TonW5Jetton(TON_USDT_MASTER), account)
        every { walletManager.activeWallets } returns listOf(eqWallet, uqWallet, rawWallet, w5Wallet)

        createRepository().disable(eqWallet)

        verifyTonJettonDisabled(
            setOf(
                eqWallet.token.tokenQuery.id,
                uqWallet.token.tokenQuery.id,
                rawWallet.token.tokenQuery.id,
            )
        )
    }

    @Test
    fun disable_tonJettonUqWithOtherAccountDistinctAlias_excludesOtherAccountAndVersion() = runTest {
        val otherAccount = zcashMnemonicAccount(id = "other-account")
        val eqWallet = tonJettonWallet(TokenType.Jetton(TON_USDT_MASTER), account)
        val uqWallet = tonJettonWallet(TokenType.Jetton(nonBounceableMaster), account)
        val w5Wallet = tonJettonWallet(TokenType.TonW5Jetton(TON_USDT_MASTER), account)
        val otherAccountRawWallet = tonJettonWallet(TokenType.Jetton(RAW_TON_USDT_MASTER), otherAccount)
        every { walletManager.activeWallets } returns listOf(eqWallet, uqWallet, w5Wallet, otherAccountRawWallet)

        createRepository().disable(uqWallet)

        verifyTonJettonDisabled(
            setOf(
                eqWallet.token.tokenQuery.id,
                uqWallet.token.tokenQuery.id,
            )
        )
        coVerify(exactly = 0) { userDeletedWalletManager.markAsDeleted(otherAccount.id, any<Iterable<String>>()) }
        coVerify(exactly = 0) { walletManager.deleteByTokenQueryIds(otherAccount.id, any()) }
    }

    @Test
    fun disable_singleNonBounceableTonJetton_marksAndDeletesCanonicalEqId() = runTest {
        verifySingleLegacyTonJettonDisabled(nonBounceableMaster)
    }

    @Test
    fun disable_singleRawTonJetton_marksAndDeletesCanonicalEqId() = runTest {
        verifySingleLegacyTonJettonDisabled(RAW_TON_USDT_MASTER)
    }

    @Test
    fun disable_w5LegacyTonJetton_marksAndDeletesCanonicalW5IdWithoutTouchingV4R2() = runTest {
        val w5UqWallet = tonJettonWallet(TokenType.TonW5Jetton(nonBounceableMaster), account)
        val v4EqWallet = tonJettonWallet(TokenType.Jetton(TON_USDT_MASTER), account)
        every { walletManager.activeWallets } returns listOf(w5UqWallet, v4EqWallet)

        createRepository().disable(w5UqWallet)

        verifyTonJettonDisabled(
            setOf(
                w5UqWallet.token.tokenQuery.id,
                TokenQuery(BlockchainType.Ton, TokenType.TonW5Jetton(TON_USDT_MASTER)).id,
            )
        )
    }

    private suspend fun verifySingleLegacyTonJettonDisabled(masterAddress: String) {
        val legacyWallet = tonJettonWallet(TokenType.Jetton(masterAddress), account)
        every { walletManager.activeWallets } returns listOf(legacyWallet)

        createRepository().disable(legacyWallet)

        verifyTonJettonDisabled(
            setOf(
                legacyWallet.token.tokenQuery.id,
                TokenQuery(BlockchainType.Ton, TokenType.Jetton(TON_USDT_MASTER)).id,
            )
        )
    }

    private fun verifyTonJettonDisabled(expectedIds: Set<String>) {
        coVerifyOrder {
            userDeletedWalletManager.markAsDeleted(account.id, expectedIds)
            walletManager.deleteByTokenQueryIds(account.id, expectedIds)
            offlineModeUseCase.resetIfBlockchainRemoved(account, BlockchainType.Ton)
        }
    }

    private val nonBounceableMaster: String
        get() = Address.parse(TON_USDT_MASTER).toUserFriendly(bounceable = false)

    private fun tonJettonWallet(type: TokenType, owner: Account): Wallet = checkNotNull(
        WalletFactory(mockk(relaxed = true)).create(
            token = Token(
                coin = Coin(uid = "tether", name = "Tether USD", code = "USDT"),
                blockchain = Blockchain(type = BlockchainType.Ton, name = "TON", eip3091url = null),
                type = type,
                decimals = 6,
            ),
            account = owner,
            hardwarePublicKey = null,
        )
    )

    private fun bitcoinWallet(): Wallet = checkNotNull(
        WalletFactory(mockk(relaxed = true)).create(
            token = Token(
                coin = Coin(uid = "bitcoin", name = "Bitcoin", code = "BTC"),
                blockchain = Blockchain(type = BlockchainType.Bitcoin, name = "Bitcoin", eip3091url = null),
                type = TokenType.Derived(TokenType.Derivation.Bip84),
                decimals = 8,
            ),
            account = account,
            hardwarePublicKey = null,
        )
    )

    private companion object {
        const val TON_USDT_MASTER = "EQCxE6mUtQJKFnGfaROTKOt1lZbDiiX1kCixRv7Nw2Id_sDs"
        const val RAW_TON_USDT_MASTER = "0:b113a994b5024a16719f69139328eb759596c38a25f59028b146fecdc3621dfe"
    }
}

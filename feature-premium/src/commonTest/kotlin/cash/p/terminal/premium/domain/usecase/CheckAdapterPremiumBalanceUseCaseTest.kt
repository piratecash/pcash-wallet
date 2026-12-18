package cash.p.terminal.premium.domain.usecase

import cash.p.terminal.premium.data.config.PremiumConfig
import cash.p.terminal.premium.domain.status.PremiumChain
import cash.p.terminal.premium.domain.status.SnapshotPhase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IBalanceAdapter
import cash.p.terminal.wallet.IReceiveAdapter
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.MockKAnnotations
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import cash.p.terminal.wallet.MnemonicScheme

class CheckAdapterPremiumBalanceUseCaseTest {

    @MockK
    private lateinit var accountManager: IAccountManager

    @MockK
    private lateinit var walletManager: IWalletManager

    @MockK
    private lateinit var adapterManager: IAdapterManager

    private val premiumChain = mockk<PremiumChain> { every { snapshotPhase } returns SnapshotPhase.PROMO }

    private lateinit var useCase: CheckAdapterPremiumBalanceUseCase
    private val walletFactory = WalletFactory(object : HardwareWalletTokenPolicy {
        override fun isSupported(blockchainType: BlockchainType, tokenType: TokenType) = true
    })

    @Before
    fun setup() {
        MockKAnnotations.init(this)
        useCase =
            CheckAdapterPremiumBalanceUseCaseImpl(accountManager, walletManager, adapterManager, premiumChain)
    }

    @Test
    fun `invoke returns null when account missing`() = runTest {
        every { accountManager.activeAccount } returns null

        assertNull(useCase())
    }

    @Test
    fun `invoke returns null when account not eligible`() = runTest {
        val account = Account(
            id = "watch",
            name = "Watch",
            type = AccountType.EvmAddress("0x0"),
            origin = AccountOrigin.Restored,
            level = 0
        )
        every { accountManager.activeAccount } returns account

        assertNull(useCase())
    }

    @Test
    fun `invoke returns pirate premium when balance meets threshold`() = runTest {
        val account = mnemonicAccount()
        val wallet = pirateWallet(account)
        val balanceAdapter = balanceAdapter(
            available = PremiumConfig.MIN_PREMIUM_AMOUNT_PIRATE.toBigDecimal(),
            state = AdapterState.Synced
        )

        every { accountManager.activeAccount } returns account
        every { walletManager.activeWallets } returns listOf(wallet)
        every { adapterManager.getAdapterForWallet<IBalanceAdapter>(wallet) } returns balanceAdapter
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns receiveAdapter("0x123")

        val result = useCase()

        val premium = assertIs<CheckAdapterPremiumBalanceUseCase.Premium>(result)
        assertEquals(PremiumType.PIRATE, premium.premiumType)
        assertEquals(PremiumConfig.COIN_TYPE_PIRATE, premium.coinType)
        assertEquals("0x123", premium.address)
    }

    @Test
    fun `invoke ignores adapter state when balance sufficient`() = runTest {
        val account = mnemonicAccount()
        val wallet = pirateWallet(account)
        val balanceAdapter = balanceAdapter(
            available = PremiumConfig.MIN_PREMIUM_AMOUNT_PIRATE.toBigDecimal(),
            state = AdapterState.NotSynced(Exception("sync error"))
        )

        every { accountManager.activeAccount } returns account
        every { walletManager.activeWallets } returns listOf(wallet)
        every { adapterManager.getAdapterForWallet<IBalanceAdapter>(wallet) } returns balanceAdapter
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns receiveAdapter("0xabc")

        val result = useCase()

        val premium = assertIs<CheckAdapterPremiumBalanceUseCase.Premium>(result)
        assertEquals("0xabc", premium.address)
    }

    @Test
    fun `invoke returns null when pirate balance below threshold`() = runTest {
        val account = mnemonicAccount()
        val wallet = pirateWallet(account)
        val balanceAdapter = balanceAdapter(
            available = PremiumConfig.MIN_PREMIUM_AMOUNT_PIRATE.toBigDecimal()
                .minus(BigDecimal.ONE),
            state = AdapterState.Synced
        )

        every { accountManager.activeAccount } returns account
        every { walletManager.activeWallets } returns listOf(wallet)
        every { adapterManager.getAdapterForWallet<IBalanceAdapter>(wallet) } returns balanceAdapter
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns receiveAdapter("0x456")

        val result = useCase()

        // The adapter never reports a NONE: an unsynced or low balance is not proof.
        assertNull(result)
    }

    @Test
    fun `invoke returns cosanta premium when balance meets threshold`() = runTest {
        val account = mnemonicAccount()
        val wallet = cosantaWallet(account)
        val balanceAdapter = balanceAdapter(
            available = PremiumConfig.MIN_PREMIUM_AMOUNT_COSANTA.toBigDecimal(),
            state = AdapterState.Synced
        )

        every { accountManager.activeAccount } returns account
        every { walletManager.activeWallets } returns listOf(wallet)
        every { adapterManager.getAdapterForWallet<IBalanceAdapter>(wallet) } returns balanceAdapter
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns receiveAdapter("0x789")

        val result = useCase()

        val premium = assertIs<CheckAdapterPremiumBalanceUseCase.Premium>(result)
        assertEquals(PremiumType.COSA, premium.premiumType)
        assertEquals(PremiumConfig.COIN_TYPE_COSANTA, premium.coinType)
        assertEquals("0x789", premium.address)
    }

    @Test
    fun `invoke returns null when cosanta balance below threshold`() = runTest {
        val account = mnemonicAccount()
        val wallet = cosantaWallet(account)
        val balanceAdapter = balanceAdapter(
            available = PremiumConfig.MIN_PREMIUM_AMOUNT_COSANTA.toBigDecimal()
                .minus(BigDecimal.ONE),
            state = AdapterState.Synced
        )

        every { accountManager.activeAccount } returns account
        every { walletManager.activeWallets } returns listOf(wallet)
        every { adapterManager.getAdapterForWallet<IBalanceAdapter>(wallet) } returns balanceAdapter
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns receiveAdapter("0x987")

        val result = useCase()

        // The adapter never reports a NONE: an unsynced or low balance is not proof.
        assertNull(result)
    }

    @Test
    fun invoke_snapshotPhaseNotKnownPromo_returnsNull() = runTest {
        for (phase in listOf(SnapshotPhase.SETTLED, SnapshotPhase.UNKNOWN)) {
            val account = mnemonicAccount()
            val wallet = pirateWallet(account)
            every { premiumChain.snapshotPhase } returns phase
            every { accountManager.activeAccount } returns account
            every { walletManager.activeWallets } returns listOf(wallet)
            every { adapterManager.getAdapterForWallet<IBalanceAdapter>(wallet) } returns
                balanceAdapter(PremiumConfig.MIN_PREMIUM_AMOUNT_PIRATE.toBigDecimal(), AdapterState.Synced)
            every { adapterManager.getReceiveAdapterForWallet(wallet) } returns receiveAdapter("0x123")

            assertNull(useCase(), phase.name)
        }
    }

    @Test
    fun activeBalanceIncreases_balanceGrows_emits() = runTest {
        assertEquals(1, increasesSeen(BigDecimal.ONE, BigDecimal.TEN))
    }

    @Test
    fun activeBalanceIncreases_balanceDrops_doesNotEmit() = runTest {
        assertEquals(0, increasesSeen(BigDecimal.TEN, BigDecimal.ONE))
    }

    @Test
    fun `invoke returns null when no matching adapters`() = runTest {
        val account = mnemonicAccount()
        val wallet = otherWallet(account)
        val balanceAdapter = balanceAdapter(
            available = BigDecimal.TEN,
            state = AdapterState.Synced
        )

        every { accountManager.activeAccount } returns account
        every { walletManager.activeWallets } returns listOf(wallet)
        every { adapterManager.getAdapterForWallet<IBalanceAdapter>(wallet) } returns balanceAdapter
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns receiveAdapter("0xabc")

        assertNull(useCase())
    }

    private suspend fun TestScope.increasesSeen(vararg balances: BigDecimal): Int {
        val account = mnemonicAccount()
        val wallet = pirateWallet(account)
        val updates = MutableSharedFlow<Wallet>()
        var balance = balances.first()
        every { accountManager.activeAccount } returns account
        every { adapterManager.walletBalanceUpdatedFlow } returns updates
        every { adapterManager.getAdapterForWallet<IBalanceAdapter>(wallet) } answers {
            balanceAdapter(balance, AdapterState.Synced)
        }
        var seen = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            useCase.activeBalanceIncreases.collect { seen++ }
        }
        balances.forEach {
            balance = it
            updates.emit(wallet)
        }
        return seen
    }

    private fun mnemonicAccount(): Account = Account(
        id = "account-id",
        name = "Account",
        type = AccountType.Mnemonic(
            words = List(12) { "abandon" },
            passphrase = "",
            scheme = MnemonicScheme.Standard
        ),
        origin = AccountOrigin.Created,
        level = 1,
        isBackedUp = true
    )

    private fun pirateWallet(account: Account): Wallet =
        walletFactory.create(
            token = token(PremiumConfig.PIRATE_CONTRACT_ADDRESS),
            account = account,
            hardwarePublicKey = null
        )!!

    private fun cosantaWallet(account: Account): Wallet =
        walletFactory.create(
            token = token(PremiumConfig.COSANTA_CONTRACT_ADDRESS),
            account = account,
            hardwarePublicKey = null
        )!!

    private fun otherWallet(account: Account): Wallet =
        walletFactory.create(token = token("0x0"), account = account, hardwarePublicKey = null)!!

    private fun token(contract: String) = Token(
        coin = Coin(uid = contract, name = "Token", code = "TKN"),
        blockchain = Blockchain(BlockchainType.BinanceSmartChain, "BSC", null),
        type = TokenType.Eip20(contract),
        decimals = 18
    )

    private fun balanceAdapter(
        available: BigDecimal,
        state: AdapterState
    ): IBalanceAdapter = mockk {
        every { balanceState } returns state
        every { balanceData } returns BalanceData(available = available)
    }

    private fun receiveAdapter(address: String): IReceiveAdapter = mockk {
        every { receiveAddress } returns address
    }
}

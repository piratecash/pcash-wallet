package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.INativeBalanceProvider
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.entities.EmergencyTransfer
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.EmergencyTransferWithDetails
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IBalanceAdapter
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.tokenQueryId
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import org.jetbrains.compose.resources.StringResource
import org.junit.After
import org.junit.Before
import java.math.BigDecimal

internal abstract class EmergencyTransferEngineTestBase {

    protected val dispatcher = StandardTestDispatcher()
    protected val source = testAccount("source")
    protected val destination = testAccount("destination")
    protected val eth = testToken(BlockchainType.Ethereum, code = "ETH", decimals = 18)
    protected val usdt = testToken(BlockchainType.Ethereum, TokenType.Eip20(USDT_CONTRACT), "USDT")
    private val btc = testToken(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84), "BTC")
    protected val ethWallet = testWallet(eth, source)
    protected val usdtWallet = testWallet(usdt, source)
    protected val btcWallet = testWallet(btc, source)
    protected val sol = testToken(BlockchainType.Solana, code = "SOL", decimals = 9)
    protected val spl = testToken(BlockchainType.Solana, TokenType.Spl(SPL_MINT), "USDC", decimals = 6)
    protected val secondSpl = testToken(BlockchainType.Solana, TokenType.Spl(SECOND_SPL_MINT), "USDT", decimals = 6)
    protected val tonV4 = testToken(BlockchainType.Ton, code = "TON", decimals = 9)
    protected val tonW5 = testToken(BlockchainType.Ton, TokenType.TonW5Native, "TON", decimals = 9)
    protected val jettonW5 = testToken(BlockchainType.Ton, TokenType.TonW5Jetton(JETTON_MASTER), "USDT", decimals = 6)
    private val feeTokens = mapOf(usdt to eth, spl to sol, secondSpl to sol, jettonW5 to tonW5)

    protected val accountManager = mockk<IAccountManager>(relaxed = true) {
        every { activeAccount } returns source
        every { account(source.id) } returns source
        every { account(destination.id) } returns destination
        every { accounts } returns listOf(source, destination)
        every { accountsLoadedFlow } returns MutableStateFlow(true)
    }
    protected val adapterManager = mockk<IAdapterManager>(relaxed = true) {
        every { getAdjustedBalanceData(any()) } returns null
    }
    private val dispatcherProvider = TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher + SupervisorJob()))
    protected val sender = mockk<EmergencyAssetSender> { every { supports(any()) } returns true }
    private val offlineGate = mockk<OfflineOperationGate> { every { isBlocked(any<Wallet>()) } returns false }
    private val planner = EmergencyTransferPlanner(
        walletManager = mockk(relaxed = true),
        adapterManager = adapterManager,
        resolver = mockk(relaxed = true),
        offlineGate = offlineGate,
        senders = listOf(sender),
        marketKit = mockk { every { coinPrice(any(), any()) } returns null },
        currencyManager = mockk(relaxed = true),
        dispatcherProvider = dispatcherProvider,
    )
    protected val preparer = mockk<EmergencyDestinationPreparer>(relaxed = true)
    protected val resolver = mockk<DestinationAddressResolver>()
    protected val openedStores = MutableStateFlow(1)
    protected val storage = mockk<EmergencyTransferStorage>(relaxed = true) {
        coEvery { transfersForAccount(any()) } returns emptyList()
        coEvery { unfinishedTransfers() } returns emptyList()
        every { storesChanged } returns openedStores.map { }
    }
    protected val storageRouter = mockk<StorageRouter> { every { levelOf(any()) } returns 0 }
    protected val walletManager = mockk<IWalletManager> {
        coEvery { getWallets(source) } returns listOf(ethWallet, usdtWallet, btcWallet)
    }
    protected fun engine(
        dispatcherProvider: TestDispatcherProvider = this.dispatcherProvider,
    ) = EmergencyTransferEngine(
        accountManager = accountManager,
        walletManager = walletManager,
        adapterManager = adapterManager,
        planner = planner,
        preparer = preparer,
        resolver = resolver,
        storage = storage,
        destinationFilter = EmergencyDestinationFilter(accountManager, storageRouter, dispatcherProvider),
        dispatcherProvider = dispatcherProvider,
    )

    @Before
    fun setUp() {
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } answers { firstArg<StringResource>().key }
    }

    @After
    fun tearDown() = unmockkObject(Translator)

    protected fun withIo(io: MarkingDispatcher) =
        TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher + SupervisorJob()), io)

    protected fun nativeBalance(wallet: Wallet, available: String) {
        val adapter = mockk<IBalanceAdapter> {
            every { balanceData } returns BalanceData(BigDecimal(available))
            every { balanceUpdatedFlow } returns emptyFlow()
        }
        every { adapterManager.getBalanceAdapterForWallet(wallet) } returns adapter
    }

    protected fun nativeProvider(token: Wallet, available: String) {
        every { adapterManager.getAdapterForWallet<INativeBalanceProvider>(token) } returns mockk {
            every { nativeBalanceData } returns BalanceData(BigDecimal(available))
            every { nativeBalanceUpdatedFlow } returns emptyFlow()
        }
    }

    protected fun quote(wallet: Wallet, amount: String, fee: String) {
        coEvery { sender.quote(wallet, any(), any(), any()) } returns ready(wallet, amount, fee)
    }

    protected fun ready(wallet: Wallet, amount: String, fee: String, address: String = "to-${wallet.token.coin.code}") =
        Quote.Ready(
            wallet, address, BigDecimal(amount), BigDecimal(fee), feeToken(wallet), BigDecimal.ZERO,
            object : SendParams {},
        )

    protected fun planned(wallet: Wallet, amount: String = "1") = PlannedAsset(
        wallet = wallet,
        destinationAddress = "to-${wallet.token.coin.code}",
        destinationTokenQueryId = wallet.tokenQueryId,
        destinationToken = wallet.token,
        sourceAddress = "from-${wallet.token.coin.code}",
        state = AssetState.Planned(BigDecimal(amount), BigDecimal.ZERO, feeToken(wallet), null),
        lockedAmount = BigDecimal.ZERO,
    )

    private fun feeToken(wallet: Wallet) = feeTokens[wallet.token] ?: wallet.token

    protected fun EmergencyTransferEngine.stateOf(wallet: Wallet) = state.value.assets[wallet.tokenQueryId]

    protected fun plan(vararg assets: PlannedAsset, transferId: String? = null) = EmergencyTransferPlan(
        source = source,
        destination = destination,
        isNewDestination = false,
        feeLevel = FeeLevel.Normal,
        assets = assets.toList(),
        transferId = transferId,
    )

    protected fun stored(
        state: String,
        finished: Boolean = true,
        reason: String? = null,
    ) = EmergencyTransferWithDetails(
        transfer = EmergencyTransfer(TRANSFER_ID, destination.id, source.id, 0L, "Normal", finished, null),
        assets = listOf(
            EmergencyTransferAsset(TRANSFER_ID, btcWallet.tokenQueryId, "to-BTC", "from-BTC", null, plannedAt = 0L),
        ),
        attempts = listOf(
            EmergencyTransferAttempt(
                "a1", TRANSFER_ID, btcWallet.tokenQueryId, 1, listOf("old"), BigDecimal("0.5"), null, null, null,
                state, reason, 0L,
            ),
        ),
    )

    // Kit errors such as JsonRpc.ResponseError extend Throwable, not Exception.
    protected class KitThrowable(message: String) : Throwable(message)

    protected companion object {
        const val TRANSFER_ID = "transfer"
        const val USDT_CONTRACT = "0xdac17f958d2ee523a2206206994597c13d831ec7"
        const val SPL_MINT = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        const val SECOND_SPL_MINT = "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB"
        const val JETTON_MASTER = "0:2222222222222222222222222222222222222222222222222222222222222222"
        const val OWN_BEAM = "own-beam-address"
        const val PEEKED_BEAM = "peeked-beam-address"
    }
}

package cash.p.terminal.modules.multiswap

import androidx.lifecycle.ViewModelStore
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.ServiceStateFlow
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.core.storage.PendingMultiSwapStorage
import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.sendtransaction.ISendTransactionService
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionServiceState
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionSettings
import cash.p.terminal.modules.premium.AcceptedPremiumLoss
import cash.p.terminal.modules.pin.core.UptimeProvider
import cash.p.terminal.modules.send.mockConnectivityManager
import cash.p.terminal.modules.send.register
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import java.math.BigDecimal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

@OptIn(ExperimentalCoroutinesApi::class)
abstract class SwapConfirmViewModelTestBase {

    protected val dispatcher = UnconfinedTestDispatcher()
    protected val pendingMultiSwapStorage = mockk<PendingMultiSwapStorage>(relaxed = true)
    protected val localStorage = mockk<TransactionSettingsStorage>(relaxed = true)
    protected val swapProviderTransactionsStorage = mockk<SwapProviderTransactionsStorage>(relaxed = true)
    protected val poisonAddressManager = mockk<PoisonAddressManager>(relaxed = true)
    protected val assetFiatRateService = mockk<AssetFiatRateService>(relaxed = true)

    protected val previewWallet = WalletFactory.previewWallet()
    protected val token: Token = previewWallet.token
    protected val swapQuote = mockk<ISwapQuote>(relaxed = true) {
        every { tokenIn } returns token
        every { tokenOut } returns token
        every { amountIn } returns BigDecimal.ONE
    }

    protected val sendTransactionServiceState = SendTransactionServiceState(
        availableBalance = null,
        networkFee = null,
        cautions = emptyList(),
        sendable = true,
        loading = false,
        fields = emptyList(),
        extraFees = emptyMap(),
    )

    /** Flows of the default send service of the last [createViewModel] call. */
    protected lateinit var transactionStates: MutableSharedFlow<SendTransactionServiceState>
    protected lateinit var sendTransactionSettings: MutableStateFlow<SendTransactionSettings>

    protected val viewModelStore = ViewModelStore()
    protected val uptimeProvider = VirtualUptimeProvider(dispatcher.scheduler)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        startKoin {
            modules(module {
                single<IConnectivityManager> { mockConnectivityManager() }
                single<UptimeProvider> { mockk(relaxed = true) }
                single<TransactionSettingsStorage> { localStorage }
                single<PendingMultiSwapStorage> { pendingMultiSwapStorage }
                single<SwapProviderTransactionsStorage> { swapProviderTransactionsStorage }
                single<PoisonAddressManager> { poisonAddressManager }
                single<LocallyCreatedTransactionRepository> { mockk(relaxed = true) }
                single<MarketKitWrapper> { mockk(relaxed = true) }
                single<IBalanceHiddenManager> {
                    mockk(relaxed = true) {
                        every { balanceHiddenFlow } returns MutableStateFlow(false)
                    }
                }
                single<DispatcherProvider> { TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)) }
            })
        }
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        dispatcher.scheduler.advanceUntilIdle()
        Dispatchers.resetMain()
        stopKoin()
        unmockkAll()
    }

    protected fun createViewModel(
        provider: IMultiSwapProvider,
        transactionState: SendTransactionServiceState = sendTransactionServiceState,
        executionMode: SwapExecutionMode = SwapExecutionMode.ExactIn,
        direction: SwapAmountDirection = SwapAmountDirection.In,
        requestedAmountOut: BigDecimal? = null,
        serviceOverride: ISendTransactionService<*>? = null,
        timerService: TimerService = TimerService(uptimeProvider),
        quote: ISwapQuote = swapQuote,
        wallet: Wallet = previewWallet,
        acceptedPremiumLoss: AcceptedPremiumLoss? = null,
        multiSwapLegInfo: MultiSwapLegInfo? = null,
    ): SwapConfirmViewModel {
        transactionStates = MutableSharedFlow<SendTransactionServiceState>(
            replay = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        ).also { it.tryEmit(transactionState) }
        sendTransactionSettings = MutableStateFlow(SendTransactionSettings.Common)
        val sendTransactionService = serviceOverride ?: sendTransactionServiceMock()
        val adapterManager = mockk<IAdapterManager>(relaxed = true)
        val currencyManager = mockk<CurrencyManager> {
            every { baseCurrency } returns Currency("USD", "$", 2)
        }
        val vm = SwapConfirmViewModel(
            request = SwapConfirmRequest(
                provider = provider,
                quote = quote,
                settings = emptyMap(),
                executionMode = executionMode,
                direction = direction,
                requestedAmountOut = requestedAmountOut,
                multiSwapLegInfo = multiSwapLegInfo,
                acceptedPremiumLoss = acceptedPremiumLoss,
            ),
            currencyManager = currencyManager,
            fiatServices = SwapConfirmFiatServices(
                input = FiatService(assetFiatRateService, dispatcher),
                output = FiatService(assetFiatRateService, dispatcher),
                outputMinimum = FiatService(assetFiatRateService, dispatcher),
            ),
            sendTransactionService = sendTransactionService,
            timerService = timerService,
            priceImpactService = PriceImpactService(),
            wallet = wallet,
            adapterManager = adapterManager,
            dispatcherProvider = TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)),
            timeSource = dispatcher.scheduler.timeSource,
        )
        viewModelStore.register(vm)
        return vm
    }

    /** Wired to the flows of the next [createViewModel] call, so it can be created before it. */
    protected fun sendTransactionServiceMock(): ISendTransactionService<Nothing> =
        mockk(relaxed = true) {
            every { hasSettings() } returns false
            every { mevProtectionAvailable } returns false
            every { stateFlow } answers {
                ServiceStateFlow(this@SwapConfirmViewModelTestBase.transactionStates.asSharedFlow())
            }
            every { sendTransactionSettingsFlow } answers { this@SwapConfirmViewModelTestBase.sendTransactionSettings }
        }

    protected fun sendServiceReturning(result: suspend () -> SendTransactionResult): ISendTransactionService<Nothing> =
        sendTransactionServiceMock().also {
            coEvery { it.send(any()) } coAnswers { result() }
        }

    protected fun providerFailingWith(error: Throwable): IMultiSwapProvider =
        mockk<IMultiSwapProvider>(relaxed = true) {
            every { mevProtectionAvailable } returns false
            coEvery { fetchFinalQuote(any(), any(), any(), any(), any(), any()) } throws error
        }

    protected fun SwapConfirmViewModel.errorCautions() =
        uiState.cautions.filter { it.type == CautionViewItem.Type.Error }

    protected fun finalQuote(
        amountIn: BigDecimal = BigDecimal.ONE,
        amountOut: BigDecimal = BigDecimal.ONE,
        amountInMax: BigDecimal? = null,
        cautions: List<HSCaution> = emptyList(),
        validUntilMillis: Long? = null,
        sendTransactionData: SendTransactionData = SendTransactionData.Unsupported,
        swapProviderTransaction: SwapProviderTransaction? = null,
    ): ISwapFinalQuote = SwapFinalQuoteEvm(
        tokenIn = token,
        tokenOut = token,
        amountIn = amountIn,
        amountOut = amountOut,
        amountOutMin = amountOut,
        sendTransactionData = sendTransactionData,
        priceImpact = null,
        fields = emptyList(),
        amountInMax = amountInMax,
        cautions = cautions,
        swapProviderTransaction = swapProviderTransaction,
        validUntilMillis = validUntilMillis,
    )
}

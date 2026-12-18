package cash.p.terminal.modules.multiswap

import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import androidx.lifecycle.ViewModelStore
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.ServiceStateFlow
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.entities.Address
import cash.p.terminal.modules.multiswap.action.ActionCreate
import cash.p.terminal.modules.multiswap.action.ISwapProviderAction
import cash.p.terminal.modules.multiswap.exchange.ButtonState
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.ZcashRefundAddressReservation
import cash.p.terminal.modules.multiswap.providers.ZcashRefundAddressUnavailable
import cash.p.terminal.modules.multiswap.settings.ISwapSetting
import cash.p.terminal.modules.multiswap.settings.SwapSettingRecipient
import cash.p.terminal.modules.send.register
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.entities.Currency
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import cash.p.terminal.core.adapters.Eip20Adapter
import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.core.managers.EvmSyncSourceManager
import cash.p.terminal.modules.multiswap.providers.BaseUniswapProvider
import cash.p.terminal.modules.multiswap.providers.BaseUniswapV3Provider
import cash.p.terminal.modules.multiswap.providers.minusSlippagePercent
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionSettings
import cash.p.terminal.modules.multiswap.settings.SwapSettingSlippage
import cash.p.terminal.modules.premium.AcceptedPremiumLoss
import cash.p.terminal.modules.premium.PremiumLossOperation
import cash.p.terminal.modules.premium.PremiumLossSheetState
import cash.p.terminal.modules.premium.PremiumReserve
import cash.p.terminal.modules.premium.PremiumSpendGuard
import cash.p.terminal.premium.domain.reserve.PremiumLossKind
import cash.p.terminal.premium.domain.reserve.PremiumReserveCheck
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.rule.UNITS_PER_COIN
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.oneinch
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IAccountManager
import io.horizontalsystems.ethereumkit.models.Chain
import io.horizontalsystems.ethereumkit.models.RpcSource
import io.horizontalsystems.uniswapkit.UniswapKit
import io.horizontalsystems.uniswapkit.UniswapV3Kit
import io.horizontalsystems.uniswapkit.models.DexType
import io.horizontalsystems.uniswapkit.models.Pair
import io.horizontalsystems.uniswapkit.models.Route
import io.horizontalsystems.uniswapkit.models.SwapData
import io.horizontalsystems.uniswapkit.models.TokenAmount
import io.horizontalsystems.uniswapkit.models.Trade
import io.horizontalsystems.uniswapkit.models.TradeData
import io.horizontalsystems.uniswapkit.models.TradeOptions
import io.horizontalsystems.uniswapkit.models.TradeType
import io.horizontalsystems.uniswapkit.v3.FeeAmount
import io.horizontalsystems.uniswapkit.v3.SwapPath
import io.horizontalsystems.uniswapkit.v3.SwapPathItem
import io.horizontalsystems.uniswapkit.v3.TradeDataV3
import io.horizontalsystems.uniswapkit.v3.quoter.BestTrade
import io.mockk.mockkObject
import io.reactivex.Single
import kotlinx.coroutines.flow.flowOf
import org.koin.core.context.loadKoinModules
import java.math.BigInteger
import java.net.URI
import io.horizontalsystems.ethereumkit.models.Address as EvmAddress
import io.horizontalsystems.ethereumkit.models.TransactionData as EvmTransactionData
import io.horizontalsystems.uniswapkit.models.Token as UniswapToken
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.net.UnknownHostException

@OptIn(ExperimentalCoroutinesApi::class)
abstract class SwapViewModelTestBase {

    protected lateinit var dispatcher: TestDispatcher
    protected val currency = Currency("USD", "$", 2)
    protected val tokenOut = Token(
        coin = Coin(uid = "test-coin", name = "Test Coin", code = "TST", marketCapRank = null, image = null),
        blockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null),
        type = TokenType.Native,
        decimals = 2,
    )
    protected val rateFlow = MutableStateFlow<BigDecimal?>(BigDecimal("0.25"))
    protected val quoteStateFlow = MutableStateFlow(
        SwapQuoteService.State(
            amountIn = null,
            tokenIn = tokenOut,
            tokenOut = tokenOut,
            quoting = false,
            quotes = emptyList(),
            preferredProvider = null,
            quote = null,
            error = null,
            multiSwapRoute = null,
            direction = SwapAmountDirection.In,
            requestedAmountOut = null,
            amountInMax = null,
        )
    )
    protected val searchingOtherOptionsFlow = MutableStateFlow(false)
    protected val quoteService = mockk<SwapQuoteService>(relaxed = true) {
        every { stateFlow } returns quoteStateFlow
        every { searchingOtherOptions } returns searchingOtherOptionsFlow
        every { swapSettings } returns emptyMap()
    }
    protected val balanceStateFlow = MutableSharedFlow<TokenBalanceService.State>(replay = 1).also {
        it.tryEmit(
            TokenBalanceService.State(
                balance = null,
                displayBalance = null,
                error = null,
                fee = null,
                feeLoading = false,
                feeToken = null,
                feeCoinBalance = null,
                insufficientFeeBalance = false,
                feeBalanceRequired = null,
            )
        )
    }
    protected val balanceService = mockk<TokenBalanceService>(relaxed = true) {
        every { stateFlow } returns ServiceStateFlow(balanceStateFlow.asSharedFlow())
    }
    protected val timerStateFlow = MutableSharedFlow<TimerService.State>(replay = 1).also {
        it.tryEmit(TimerService.State(remaining = null, timeout = false))
    }
    protected val timerService = mockk<TimerService>(relaxed = true) {
        every { stateFlow } returns ServiceStateFlow(timerStateFlow.asSharedFlow())
    }
    protected val networkStateFlow = MutableSharedFlow<NetworkAvailabilityService.State>(replay = 1).also {
        it.tryEmit(NetworkAvailabilityService.State(networkAvailable = true, error = null))
    }
    protected val networkAvailabilityService = mockk<NetworkAvailabilityService>(relaxed = true) {
        every { stateFlow } returns ServiceStateFlow(networkStateFlow.asSharedFlow())
    }
    protected val tronAccountWarningStateFlow = MutableSharedFlow<Boolean>(replay = 1).also { it.tryEmit(false) }
    protected val tronAccountWarningService = mockk<SwapTronAccountWarningService>(relaxed = true) {
        every { stateFlow } returns ServiceStateFlow(tronAccountWarningStateFlow.asSharedFlow())
    }
    protected val marketKit = mockk<MarketKitWrapper>(relaxed = true)
    protected val assetFiatRateService = mockk<AssetFiatRateService> {
        every { rateFlow("swap", any(), currency) } returns rateFlow
    }
    protected val currencyManager = mockk<CurrencyManager> {
        every { baseCurrency } returns currency
    }
    protected val balanceHiddenManager = mockk<IBalanceHiddenManager>(relaxed = true) {
        every { anyWalletVisibilityChangedFlow } returns MutableSharedFlow()
    }
    protected val refundAddressReservation = mockk<ZcashRefundAddressReservation>(relaxed = true)
    protected val account = mockk<Account>()
    protected val premiumSpendGuard = mockk<PremiumSpendGuard> {
        every { reserve(any(), any()) } returns flowOf(null)
    }
    protected val viewModelStore = ViewModelStore()

    @Before
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        startKoin {
            modules(
                module {
                    single<IBalanceHiddenManager> { balanceHiddenManager }
                    single<WalletUseCase> { mockk(relaxed = true) }
                    single<ZcashRefundAddressReservation> { refundAddressReservation }
                    single<PremiumSpendGuard> { premiumSpendGuard }
                    single<IAccountManager> { mockk { every { activeAccount } returns account } }
                }
            )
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

    protected fun refundAddressProvider() = mockk<IMultiSwapProvider>(relaxed = true) {
        every { title } returns "Backend"
        every { createsOrderThroughPcashServer } returns true
    }

    protected fun quoteFrom(
        provider: IMultiSwapProvider,
        actionRequired: ISwapProviderAction? = null,
    ): SwapProviderQuote {
        val token = tokenOut
        return mockk<SwapProviderQuote>(relaxed = true) {
            every { this@mockk.provider } returns provider
            every { this@mockk.actionRequired } returns actionRequired
            every { tokenIn } returns token
            every { tokenOut } returns token
        }
    }

    protected val recipientSettings = mapOf("recipient" to Address("recipient-address"))

    protected fun recipientSetting(settings: Map<String, Any?>) = SwapSettingRecipient(settings, tokenOut)

    protected fun quoteWithSettings(vararg settings: ISwapSetting): SwapProviderQuote {
        val swapQuote = mockk<ISwapQuote>(relaxed = true) {
            every { this@mockk.settings } returns settings.toList()
        }
        return mockk<SwapProviderQuote>(relaxed = true) {
            every { this@mockk.swapQuote } returns swapQuote
        }
    }

    protected fun createViewModel(): SwapViewModel {
        return SwapViewModel(
            quoteService = quoteService,
            balanceService = balanceService,
            priceImpactService = PriceImpactService(),
            currencyManager = currencyManager,
            fiatServiceIn = FiatService(assetFiatRateService, dispatcher),
            fiatServiceOut = FiatService(assetFiatRateService, dispatcher),
            timerService = timerService,
            networkAvailabilityService = networkAvailabilityService,
            tronAccountWarningService = tronAccountWarningService,
            marketKit = marketKit,
            tokenIn = null,
            tokenOut = null,
        ).let { viewModelStore.register(it) }
    }

    protected suspend fun TestScope.setExpiredMultiSwapRoute(): MultiSwapRoute = setMultiSwapRoute(timeout = true)

    protected suspend fun TestScope.setMultiSwapRoute(timeout: Boolean): MultiSwapRoute {
        advanceUntilIdle()
        val route = multiSwapRouteFixture()
        quoteStateFlow.value = quoteStateFlow.value.copy(
            quote = route.selectedLeg1Quote,
            error = null,
            multiSwapRoute = route,
        )
        timerStateFlow.emit(TimerService.State(remaining = if (timeout) 0 else 20, timeout = timeout))
        advanceUntilIdle()
        return route
    }

    protected suspend fun TestScope.failMultiSwapRouteRefresh(viewModel: SwapViewModel) {
        setExpiredMultiSwapRoute()
        viewModel.refreshExpiredMultiSwapRoute()
        quoteStateFlow.value = quoteStateFlow.value.copy(quoting = true)
        networkStateFlow.emit(
            NetworkAvailabilityService.State(networkAvailable = false, error = UnknownHostException()),
        )
        advanceUntilIdle()
        quoteStateFlow.value = quoteStateFlow.value.copy(
            quoting = false,
            quote = null,
            error = IllegalStateException("offline"),
            multiSwapRoute = null,
        )
        timerStateFlow.emit(TimerService.State(remaining = null, timeout = false))
        advanceUntilIdle()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SwapViewModelFiatInputTest : SwapViewModelTestBase() {

    @Test
    fun onEnterFiatAmountOut_rateChanges_updatesExactOutAmount() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onEnterFiatAmountOut(BigDecimal.ONE)
        advanceUntilIdle()
        rateFlow.value = BigDecimal("0.20")
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.setAmount(BigDecimal("4"), SwapAmountDirection.Out) }
        verify(exactly = 1) { quoteService.setAmount(BigDecimal("5"), SwapAmountDirection.Out) }
    }

    @Test
    fun onEnterFiatAmount_rateChanges_updatesExactInAmount() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onEnterFiatAmount(BigDecimal.ONE)
        advanceUntilIdle()
        rateFlow.value = BigDecimal("0.20")
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.setAmount(BigDecimal("4"), SwapAmountDirection.In) }
        verify(exactly = 1) { quoteService.setAmount(BigDecimal("5"), SwapAmountDirection.In) }
    }

    @Test
    fun onEnterFiatAmountOut_afterFiatAmountIn_rateChanges_updatesOnlyExactOutAmount() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.onEnterFiatAmount(BigDecimal.ONE)
            advanceUntilIdle()
            viewModel.onEnterFiatAmountOut(BigDecimal("2"))
            advanceUntilIdle()
            clearMocks(quoteService, answers = false, recordedCalls = true)

            rateFlow.value = BigDecimal("0.50")
            advanceUntilIdle()

            verify(exactly = 0) { quoteService.setAmount(any(), SwapAmountDirection.In) }
            verify(exactly = 1) { quoteService.setAmount(BigDecimal("4"), SwapAmountDirection.Out) }
        }

    @Test
    fun onEnterAmountOut_afterFiatInput_rateChanges_doesNotUpdateExactOutAmount() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.onEnterFiatAmountOut(BigDecimal.ONE)
            advanceUntilIdle()
            viewModel.onEnterAmountOut(BigDecimal("7"))
            advanceUntilIdle()
            clearMocks(quoteService, answers = false, recordedCalls = true)

            rateFlow.value = BigDecimal("0.50")
            advanceUntilIdle()

            verify(exactly = 0) { quoteService.setAmount(any(), SwapAmountDirection.Out) }
        }

    @Test
    fun onEnterAmount_afterFiatInput_rateChanges_doesNotUpdateExactInAmount() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.onEnterFiatAmount(BigDecimal.ONE)
            advanceUntilIdle()
            viewModel.onEnterAmount(BigDecimal("7"))
            advanceUntilIdle()
            clearMocks(quoteService, answers = false, recordedCalls = true)

            rateFlow.value = BigDecimal("0.50")
            advanceUntilIdle()

            verify(exactly = 0) { quoteService.setAmount(any(), SwapAmountDirection.In) }
        }

    @Test
    fun onEnterFiatAmount_rateChanges_keepsPreferredProvider() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onEnterFiatAmount(BigDecimal.ONE)
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        rateFlow.value = BigDecimal("0.20")
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.setAmount(BigDecimal("5"), SwapAmountDirection.In) }
        verify(exactly = 0) { quoteService.clearPreferredProvider() }
    }

    @Test
    fun onEnterFiatAmount_userEntry_clearsPreferredProvider() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onEnterFiatAmount(BigDecimal.ONE)
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.clearPreferredProvider() }
    }

    @Test
    fun onEnterAmount_userEntry_clearsPreferredProvider() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onEnterAmount(BigDecimal.ONE)
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.clearPreferredProvider() }
    }

    @Test
    fun onEnterAmountPercentage_userEntry_clearsPreferredProvider() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        balanceStateFlow.emit(
            TokenBalanceService.State(
                balance = BigDecimal("10"),
                displayBalance = BigDecimal("10"),
                error = null,
                fee = null,
                feeLoading = false,
                feeToken = null,
                feeCoinBalance = null,
                insufficientFeeBalance = false,
                feeBalanceRequired = null,
            )
        )
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onEnterAmountPercentage(50)
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.clearPreferredProvider() }
        verify(exactly = 1) { quoteService.setAmount(BigDecimal("5"), SwapAmountDirection.In) }
    }

    @Test
    fun currentStep_longSearchForOtherOptions_changesOnlyTheStepAfterDelay() = runTest(dispatcher) {
        val viewModel = createViewModel()
        quoteStateFlow.value = quoteStateFlow.value.copy(quoting = true, amountIn = BigDecimal.ONE)
        advanceUntilIdle()
        clearMocks(balanceService, timerService, answers = false, recordedCalls = true)

        searchingOtherOptionsFlow.value = true
        advanceTimeBy(290)
        assertEquals(SwapStep.Quoting(searchingOtherOptions = false), viewModel.uiState.currentStep)

        advanceTimeBy(20)
        assertEquals(SwapStep.Quoting(searchingOtherOptions = true), viewModel.uiState.currentStep)
        verify(exactly = 0) {
            balanceService.setToken(any())
            timerService.start(any())
            timerService.reset()
        }
    }

    @Test
    fun currentStep_shortSearchForOtherOptions_keepsUsualQuoting() = runTest(dispatcher) {
        val viewModel = createViewModel()
        quoteStateFlow.value = quoteStateFlow.value.copy(quoting = true, amountIn = BigDecimal.ONE)
        searchingOtherOptionsFlow.value = true
        advanceTimeBy(200)

        searchingOtherOptionsFlow.value = false
        advanceTimeBy(150)

        assertEquals(SwapStep.Quoting(searchingOtherOptions = false), viewModel.uiState.currentStep)
    }

    @Test
    fun refreshExpiredMultiSwapRoute_expiredRoute_blocksAndShowsLoading() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setExpiredMultiSwapRoute()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        assertFalse(viewModel.canContinueMultiSwapRoute())
        viewModel.refreshExpiredMultiSwapRoute()

        assertEquals(ButtonState.Quoting, viewModel.multiSwapRouteInfoUiState(viewModel.uiState)?.buttonState)
        verify(exactly = 1) { quoteService.reQuote() }
    }

    @Test
    fun refreshMultiSwapRoute_failedRefresh_keepsRouteAndOffersRetry() = runTest(dispatcher) {
        val viewModel = createViewModel()
        failMultiSwapRouteRefresh(viewModel)

        val routeInfoState = viewModel.multiSwapRouteInfoUiState(viewModel.uiState)
        assertNotNull(routeInfoState)
        assertEquals(ButtonState.Refresh, routeInfoState?.buttonState)
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.refreshMultiSwapRoute()

        assertEquals(ButtonState.Quoting, viewModel.multiSwapRouteInfoUiState(viewModel.uiState)?.buttonState)
        verify(exactly = 1) { quoteService.reQuote() }
    }

    @Test
    fun networkRecovery_failedRouteRefresh_restoresFreshRoute() = runTest(dispatcher) {
        val viewModel = createViewModel()
        failMultiSwapRouteRefresh(viewModel)
        clearMocks(quoteService, answers = false, recordedCalls = true)

        networkStateFlow.emit(NetworkAvailabilityService.State(networkAvailable = true, error = null))
        advanceUntilIdle()
        quoteStateFlow.value = quoteStateFlow.value.copy(quoting = true)
        advanceUntilIdle()

        assertEquals(ButtonState.Quoting, viewModel.multiSwapRouteInfoUiState(viewModel.uiState)?.buttonState)
        verify(exactly = 1) { quoteService.reQuote() }

        val freshRoute = multiSwapRouteFixture()
        quoteStateFlow.value = quoteStateFlow.value.copy(
            quoting = false,
            quote = freshRoute.selectedLeg1Quote,
            error = null,
            multiSwapRoute = freshRoute,
        )
        timerStateFlow.emit(TimerService.State(remaining = 20, timeout = false))
        advanceUntilIdle()

        assertEquals(ButtonState.Enabled, viewModel.multiSwapRouteInfoUiState(viewModel.uiState)?.buttonState)
    }

    @Test
    fun refreshMultiSwapRoute_successfulRouteWhileOffline_enablesContinue() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setExpiredMultiSwapRoute()
        viewModel.refreshExpiredMultiSwapRoute()
        quoteStateFlow.value = quoteStateFlow.value.copy(quoting = true)
        networkStateFlow.emit(
            NetworkAvailabilityService.State(networkAvailable = false, error = UnknownHostException()),
        )
        advanceUntilIdle()

        val freshRoute = multiSwapRouteFixture()
        quoteStateFlow.value = quoteStateFlow.value.copy(
            quoting = false,
            quote = freshRoute.selectedLeg1Quote,
            error = null,
            multiSwapRoute = freshRoute,
        )
        timerStateFlow.emit(TimerService.State(remaining = 20, timeout = false))
        advanceUntilIdle()

        assertTrue(viewModel.canContinueMultiSwapRoute())
        assertEquals(ButtonState.Enabled, viewModel.multiSwapRouteInfoUiState(viewModel.uiState)?.buttonState)
    }

    @Test
    fun multiSwapRoute_networkUnavailableBeforeExpiry_allowsContinueAndProviderSelection() = runTest(dispatcher) {
        val viewModel = createViewModel()
        val route = setMultiSwapRoute(timeout = false)
        networkStateFlow.emit(
            NetworkAvailabilityService.State(networkAvailable = false, error = UnknownHostException()),
        )
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        assertTrue(viewModel.canContinueMultiSwapRoute())
        assertEquals(ButtonState.Enabled, viewModel.multiSwapRouteInfoUiState(viewModel.uiState)?.buttonState)

        viewModel.onSelectLeg2Quote(route.selectedLeg2Quote)

        verify(exactly = 1) { quoteService.selectQuote(route.selectedLeg2Quote, SwapQuoteSelectionTarget.RouteLeg2) }
    }

    @Test
    fun refreshMultiSwapRoute_directQuoteAvailable_closesRouteInfo() = runTest(dispatcher) {
        val viewModel = createViewModel()
        val route = setExpiredMultiSwapRoute()
        viewModel.refreshExpiredMultiSwapRoute()
        quoteStateFlow.value = quoteStateFlow.value.copy(quoting = true)
        networkStateFlow.emit(
            NetworkAvailabilityService.State(networkAvailable = false, error = UnknownHostException()),
        )
        advanceUntilIdle()

        quoteStateFlow.value = quoteStateFlow.value.copy(
            quoting = false,
            quote = route.selectedLeg1Quote,
            error = null,
            multiSwapRoute = null,
        )
        timerStateFlow.emit(TimerService.State(remaining = 20, timeout = false))
        advanceUntilIdle()

        assertNull(viewModel.multiSwapRouteInfoUiState(viewModel.uiState))
    }

    @Test
    fun tronAccountWarningState_flagSet_exposedInUiState() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.tronAccountControlledByOthers)

        tronAccountWarningStateFlow.emit(true)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.tronAccountControlledByOthers)
    }

    @Test
    fun quoteState_noQuoteRecipientStored_setsTargetWithoutCustomRecipient() = runTest(dispatcher) {
        every { quoteService.swapSettings } returns recipientSettings

        createViewModel()
        advanceUntilIdle()

        verify { tronAccountWarningService.setTarget(tokenOut, customRecipient = false) }
    }

    @Test
    fun quoteState_quoteUsesRecipient_setsTargetWithCustomRecipient() = runTest(dispatcher) {
        createViewModel()
        quoteStateFlow.value = quoteStateFlow.value.copy(quote = quoteWithSettings(recipientSetting(recipientSettings)))
        advanceUntilIdle()

        verify { tronAccountWarningService.setTarget(tokenOut, customRecipient = true) }
    }

    @Test
    fun quoteState_quoteHasEmptyRecipientSetting_setsTargetWithoutCustomRecipient() = runTest(dispatcher) {
        createViewModel()
        quoteStateFlow.value = quoteStateFlow.value.copy(quote = quoteWithSettings(recipientSetting(emptyMap())))
        advanceUntilIdle()

        verify(exactly = 0) { tronAccountWarningService.setTarget(any(), customRecipient = true) }
    }

    @Test
    fun quoteState_providerIgnoresStoredRecipient_setsTargetWithoutCustomRecipient() = runTest(dispatcher) {
        every { quoteService.swapSettings } returns recipientSettings

        createViewModel()
        quoteStateFlow.value = quoteStateFlow.value.copy(quote = quoteWithSettings())
        advanceUntilIdle()

        verify(exactly = 0) { tronAccountWarningService.setTarget(any(), customRecipient = true) }
    }

    @Test
    fun quoteState_routeFirstLegUsesRecipientLastLegIgnoresIt_setsTargetWithoutCustomRecipient() =
        runTest(dispatcher) {
            val leg1 = quoteWithSettings(recipientSetting(recipientSettings))
            val route = multiSwapRouteFixture().copy(selectedLeg1Quote = leg1, selectedLeg2Quote = quoteWithSettings())

            createViewModel()
            quoteStateFlow.value = quoteStateFlow.value.copy(quote = leg1, multiSwapRoute = route)
            advanceUntilIdle()

            verify(exactly = 0) { tronAccountWarningService.setTarget(any(), customRecipient = true) }
        }

    @Test
    fun init_newVisit_startsRefundAddressSession() = runTest(dispatcher) {
        createViewModel()

        verify(exactly = 1) { refundAddressReservation.startSession() }
    }

    @Test
    fun refundNotice_reservationFails_showsErrorAndBlocksProceed() = runTest(dispatcher) {
        val provider = refundAddressProvider()
        coEvery { provider.temporaryRefundAddress(any(), any()) } throws ZcashRefundAddressUnavailable()
        val viewModel = createViewModel()

        quoteStateFlow.value = quoteStateFlow.value.copy(quote = quoteFrom(provider))
        advanceUntilIdle()

        assertTrue(viewModel.uiState.refundAddressError)
        assertFalse(viewModel.uiState.canProceed)
        assertNull(viewModel.uiState.refundNotice)
    }

    @Test
    fun onRetryRefundAddress_afterFailure_showsNotice() = runTest(dispatcher) {
        val provider = refundAddressProvider()
        coEvery { provider.temporaryRefundAddress(any(), any()) } throws
            ZcashRefundAddressUnavailable() andThen "t1temp"
        val viewModel = createViewModel()
        quoteStateFlow.value = quoteStateFlow.value.copy(quote = quoteFrom(provider))
        advanceUntilIdle()

        viewModel.onRetryRefundAddress()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.refundAddressError)
        assertTrue(viewModel.uiState.canProceed)
        assertEquals(ZcashRefundNotice("t1temp", "Backend", viaPcashServer = true), viewModel.uiState.refundNotice)
    }

    @Test
    fun refundNotice_quoteRequiresWalletCreation_notFetched() = runTest(dispatcher) {
        val provider = refundAddressProvider()
        coEvery { provider.temporaryRefundAddress(any(), any()) } throws ZcashRefundAddressUnavailable()
        val viewModel = createViewModel()

        quoteStateFlow.value = quoteStateFlow.value.copy(
            quote = quoteFrom(provider, actionRequired = mockk<ActionCreate>(relaxed = true)),
        )
        advanceUntilIdle()

        coVerify(exactly = 0) { provider.temporaryRefundAddress(any(), any()) }
        assertFalse(viewModel.uiState.refundAddressError)
        assertNull(viewModel.uiState.refundNotice)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SwapViewModelPremiumTest : SwapViewModelTestBase() {

    @Test
    fun onPremiumChecked_afterShownSheet_acceptsStructuredLossUntilNextCheckFindsNoLoss() = runTest(dispatcher) {
        val amountOutMin = BigDecimal("8.5")
        val swapQuote = mockk<ISwapQuote>(relaxed = true) {
            every { tokenIn } returns pirateToken
            every { tokenOut } returns cosaToken
            every { amountIn } returns BigDecimal(3_000)
            every { amountInMax } returns null
            every { amountOut } returns BigDecimal("8.8")
            every { this@mockk.amountOutMin } returns amountOutMin
            every { settings } returns listOf(SwapSettingRecipient(recipientSettings, cosaToken))
        }
        val provider = mockk<IMultiSwapProvider>(relaxed = true)
        val quote = SwapProviderQuote(provider, swapQuote)
        val sheet = PremiumLossSheetState(
            kind = PremiumLossKind.LEGACY_GONE,
            operation = PremiumLossOperation.SWAP,
            coin = PremiumCoin.PIRATE,
            amount = BigDecimal(3_000),
            free = BigDecimal(2_000),
        )
        coEvery {
            premiumSpendGuard.swapLossSheet(
                account,
                pirateToken,
                BigDecimal(3_000),
                cosaToken,
                amountOutMin,
                "recipient-address",
            )
        } returns sheet andThen null
        val viewModel = createViewModel()
        quoteStateFlow.value = quoteStateFlow.value.copy(quote = quote)
        advanceUntilIdle()

        viewModel.premiumLossSheet()
        viewModel.onPremiumChecked()
        assertEquals(
            AcceptedPremiumLoss(
                kind = PremiumLossKind.LEGACY_GONE,
                coin = PremiumCoin.PIRATE,
                amount = BigDecimal(3_000),
                tokenOutId = cosaToken.tokenQuery.id,
                recipient = "recipient-address",
            ),
            viewModel.acceptedPremiumLoss,
        )

        viewModel.premiumLossSheet()
        viewModel.onPremiumChecked()
        assertNull(viewModel.acceptedPremiumLoss)
    }

    @Test
    fun premiumLossSheet_draftMutatedDuringCheck_returnsNullAndDoesNotAccept() = runTest(dispatcher) {
        val swapQuote = mockk<ISwapQuote>(relaxed = true) {
            every { tokenIn } returns pirateToken
            every { tokenOut } returns cosaToken
            every { amountIn } returns BigDecimal(3_000)
            every { amountInMax } returns null
            every { amountOutMin } returns BigDecimal("8.5")
            every { settings } returns emptyList()
        }
        val quote = SwapProviderQuote(mockk(relaxed = true), swapQuote)
        val viewModel = createViewModel()
        quoteStateFlow.value = quoteStateFlow.value.copy(
            tokenIn = pirateToken,
            tokenOut = cosaToken,
            amountIn = BigDecimal(3_000),
            quote = quote,
        )
        advanceUntilIdle()
        val draft = viewModel.premiumDraft()
        coEvery { premiumSpendGuard.swapLossSheet(any(), any(), any(), any(), any(), any()) } coAnswers {
            quoteStateFlow.value = quoteStateFlow.value.copy(amountIn = BigDecimal(2_000))
            PremiumLossSheetState(
                kind = PremiumLossKind.LEGACY_GONE,
                operation = PremiumLossOperation.SWAP,
                coin = PremiumCoin.PIRATE,
                amount = BigDecimal(3_000),
                free = BigDecimal(1_000),
            )
        }

        val result = viewModel.premiumLossSheet(draft)
        viewModel.onPremiumChecked()

        assertNull(result)
        assertNull(viewModel.acceptedPremiumLoss)
        assertFalse(viewModel.isCurrent(draft))
    }

    @Test
    fun onEnterFreeAmount_guardsAgainstWrongCoinAndAcceptsMatchingCoin() = runTest(dispatcher) {
        val viewModel = createViewModel()
        quoteStateFlow.value = quoteStateFlow.value.copy(tokenIn = pirateToken)
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onEnterFreeAmount(PremiumCoin.COSA, BigDecimal(50))
        verify(exactly = 0) { quoteService.setAmount(any(), any()) }

        viewModel.onEnterFreeAmount(PremiumCoin.PIRATE, BigDecimal(2_000))
        verify(exactly = 1) { quoteService.setAmount(BigDecimal(2_000), SwapAmountDirection.In) }
    }

    @Test
    fun swapConfirmReturnHandlers_twoLegBackStack_unwindThroughRouteInfoToSwapPage() = runTest(dispatcher) {
        val viewModel = createViewModel()
        quoteStateFlow.value = quoteStateFlow.value.copy(tokenIn = pirateToken)
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        val changeStack = HSNavigation(NavBackStack<HSPage>(SwapPage(), SwapRouteInfoPage(), SwapConfirmPage()))
        returnSwapConfirmToForm(changeStack)
        assertEquals(listOf(SwapPage::class), changeStack.backStack.map { it::class })

        val freeStack = HSNavigation(NavBackStack<HSPage>(SwapPage(), SwapRouteInfoPage(), SwapConfirmPage()))
        applySwapConfirmFreeAmount(viewModel, freeStack, PremiumCoin.PIRATE, BigDecimal(400))
        assertEquals(listOf(SwapPage::class), freeStack.backStack.map { it::class })
        verify(exactly = 1) { quoteService.setAmount(BigDecimal(400), SwapAmountDirection.In) }
    }

    @Test
    fun refreshMultiSwapRoute_clearsAcceptedPremiumLoss() = runTest(dispatcher) {
        val quote = quoteFrom(mockk(relaxed = true)).let { mock ->
            every { mock.tokenIn } returns pirateToken
            every { mock.tokenOut } returns cosaToken
            every { mock.amountIn } returns BigDecimal(3_000)
            every { mock.swapQuote.amountOutMin } returns BigDecimal("8.5")
            mock
        }
        val sheet = PremiumLossSheetState(
            kind = PremiumLossKind.PROMO_OFF,
            operation = PremiumLossOperation.SWAP,
            coin = PremiumCoin.PIRATE,
            amount = BigDecimal(3_000),
            free = BigDecimal(1_000),
        )
        coEvery { premiumSpendGuard.swapLossSheet(any(), any(), any(), any(), any(), any()) } returns sheet
        val viewModel = createViewModel()
        setMultiSwapRoute(timeout = false)
        quoteStateFlow.value = quoteStateFlow.value.copy(quote = quote)
        advanceUntilIdle()
        viewModel.premiumLossSheet()
        viewModel.onPremiumChecked()
        assertNotNull(viewModel.acceptedPremiumLoss)

        viewModel.refreshMultiSwapRoute()

        assertNull(viewModel.acceptedPremiumLoss)
    }

    @Test
    fun premiumHint_exactInAndExactOutAndQuotingAndRecipient_evaluatesAccurately() = runTest(dispatcher) {
        val sender = "0x00000000000000000000000000000000000000aa"
        stubPirateReserve(sender)
        val viewModel = createViewModel()
        val exactOutQuote = pirateToCosaQuote(
            amountIn = BigDecimal(380),
            amountInMax = BigDecimal(450),
            amountOut = BigDecimal(10),
            amountOutMin = BigDecimal(10),
        )

        quoteStateFlow.value = quoteStateFlow.value.copy(
            tokenIn = pirateToken,
            tokenOut = cosaToken,
            direction = SwapAmountDirection.Out,
            amountIn = BigDecimal(380),
            amountInMax = BigDecimal(450),
            quote = exactOutQuote,
            quoting = false,
        )
        advanceUntilIdle()
        assertTrue(checkNotNull(viewModel.uiState.premiumHint).amountExceedsFree)

        quoteStateFlow.value = quoteStateFlow.value.copy(quoting = true)
        advanceUntilIdle()
        assertFalse(checkNotNull(viewModel.uiState.premiumHint).amountExceedsFree)

        val selfCreditQuote = pirateToCosaQuote(
            amountIn = BigDecimal(500),
            amountInMax = null,
            amountOut = BigDecimal(100),
            amountOutMin = BigDecimal(95),
            settings = listOf(SwapSettingRecipient(mapOf("recipient" to Address(sender)), cosaToken)),
        )
        quoteStateFlow.value = quoteStateFlow.value.copy(
            direction = SwapAmountDirection.In,
            amountIn = BigDecimal(500),
            quote = selfCreditQuote,
            quoting = false,
        )
        advanceUntilIdle()
        assertFalse(checkNotNull(viewModel.uiState.premiumHint).amountExceedsFree)

        quoteStateFlow.value = quoteStateFlow.value.copy(quoting = true, amountIn = BigDecimal(520))
        advanceUntilIdle()
        assertTrue(checkNotNull(viewModel.uiState.premiumHint).amountExceedsFree)

        val externalQuote = pirateToCosaQuote(
            amountIn = BigDecimal(500),
            amountInMax = null,
            amountOut = BigDecimal(100),
            amountOutMin = BigDecimal(95),
            settings = listOf(recipientSetting(recipientSettings)),
        )
        quoteStateFlow.value = quoteStateFlow.value.copy(
            amountIn = BigDecimal(500),
            quote = externalQuote,
            quoting = false,
        )
        advanceUntilIdle()
        assertTrue(checkNotNull(viewModel.uiState.premiumHint).amountExceedsFree)
    }

    @Test
    fun premiumHint_twoLegRoute_doesNotCreditFinalTokenOutFromLeg1Amount() = runTest(dispatcher) {
        stubPirateReserve("0x00000000000000000000000000000000000000aa")
        val usdtToken = Token(
            coin = Coin(uid = "tether", name = "Tether", code = "USDT"),
            blockchain = Blockchain(BlockchainType.BinanceSmartChain, "BSC", null),
            type = TokenType.Eip20("0x55d398326f99059ff775485246999027b3197955"),
            decimals = 18,
        )
        val leg1Quote = pirateToCosaQuote(
            amountIn = BigDecimal(500),
            amountInMax = null,
            amountOut = BigDecimal(150),
            amountOutMin = BigDecimal(150),
            tokenOut = usdtToken,
        )
        val route = multiSwapRouteFixture().copy(selectedLeg1Quote = leg1Quote)
        val viewModel = createViewModel()
        quoteStateFlow.value = quoteStateFlow.value.copy(
            tokenIn = pirateToken,
            tokenOut = cosaToken,
            amountIn = BigDecimal(500),
            quote = leg1Quote,
            multiSwapRoute = route,
            quoting = false,
        )
        advanceUntilIdle()

        assertTrue(checkNotNull(viewModel.uiState.premiumHint).amountExceedsFree)
    }

    @Test
    fun minusSlippagePercent_onePercentOfOneCoin_returnsExact099() {
        assertEquals(0, BigDecimal.ONE.minusSlippagePercent(BigDecimal.ONE).compareTo(BigDecimal("0.99")))
        assertEquals(BigDecimal("0.99"), BigDecimal.ONE.minusSlippagePercent(BigDecimal.ONE))

        val oneInchQuote = SwapQuoteOneInch(
            amountOut = BigDecimal.ONE,
            priceImpact = null,
            fields = emptyList(),
            settings = listOf(SwapSettingSlippage(emptyMap(), BigDecimal.ONE)),
            tokenIn = pirateToken,
            tokenOut = cosaToken,
            amountIn = BigDecimal(100),
            actionRequired = null,
        )
        assertEquals(BigDecimal("0.99"), oneInchQuote.amountOutMin)
    }

    @Test
    fun uniswapQuotes_amountOutMin_usesKitTradeDataAndFreshFinalTrade() = runTest {
        val uIn = UniswapToken.Erc20(EvmAddress(PremiumCoin.PIRATE.contract), 8)
        val uOut = UniswapToken.Erc20(EvmAddress(PremiumCoin.COSA.contract), 8)
        val pair = Pair(TokenAmount(uIn, BigDecimal("1000000")), TokenAmount(uOut, BigDecimal("1000000")))
        val route = Route(listOf(pair), uIn, uOut)
        val options = TradeOptions(allowedSlippagePercent = BigDecimal("1"))
        val initialTrade = TradeData(
            Trade(TradeType.ExactIn, route, TokenAmount(uIn, BigDecimal("100")), TokenAmount(uOut, BigDecimal("10"))),
            options,
        )
        val freshTrade = TradeData(
            Trade(TradeType.ExactIn, route, TokenAmount(uIn, BigDecimal("100")), TokenAmount(uOut, BigDecimal("20"))),
            options,
        )
        val exactOutTrade = TradeData(
            Trade(TradeType.ExactOut, route, TokenAmount(uIn, BigDecimal("100")), TokenAmount(uOut, BigDecimal("20"))),
            options,
        )
        val uniswapQuote = SwapQuoteUniswap(
            initialTrade, emptyList(), emptyList(), pirateToken, cosaToken, BigDecimal("100"), null,
        )
        assertEquals(initialTrade.amountOutMin, uniswapQuote.amountOutMin)
        assertEquals(exactOutTrade.amountOut, exactOutTrade.exactAmountOutMin(SwapAmountDirection.Out))

        val v3Initial = v3TradeData(uIn, uOut, 10_00000000L, options)
        val v3Fresh = v3TradeData(uIn, uOut, 20_00000000L, options)
        val uniswapV3Quote = SwapQuoteUniswapV3(
            v3Initial, emptyList(), emptyList(), pirateToken, cosaToken, BigDecimal("100"), null,
        )
        assertEquals(v3Initial.tokenAmountOutMinimum.decimalAmount, uniswapV3Quote.amountOutMin)

        registerUniswapFinalQuoteMocks(uIn, uOut, freshTrade, v3Fresh)
        val sendSettings = SendTransactionSettings.Evm(
            gasPriceInfo = null,
            receiveAddress = EvmAddress("0x00000000000000000000000000000000000000aa"),
        )
        val v2Final = testV2Provider().fetchFinalQuote(
            pirateToken, cosaToken, BigDecimal("100"), emptyMap(), sendSettings, uniswapQuote,
        )
        val v3Final = testV3Provider().fetchFinalQuote(
            pirateToken, cosaToken, BigDecimal("100"), emptyMap(), sendSettings, uniswapV3Quote,
        )

        assertEquals(freshTrade.amountOutMin, v2Final.amountOutMin)
        assertEquals(v3Fresh.tokenAmountOutMinimum.decimalAmount, v3Final.amountOutMin)
    }

    private fun stubPirateReserve(sender: String) {
        val check = PremiumReserveCheck(
            loss = null,
            free = mapOf(PremiumCoin.PIRATE to units(400)),
            live = Holdings(units(10_400), units(10)),
            prices = mapOf(PremiumCoin.PIRATE to BigDecimal("0.01"), PremiumCoin.COSA to BigDecimal("1")),
            safeFree = mapOf(PremiumCoin.PIRATE to units(400)),
            senderAddress = sender,
            status = PremiumRuleStatus.LEGACY,
        )
        every { premiumSpendGuard.reserve(account, pirateToken) } returns flowOf(
            PremiumReserve(
                free = BigDecimal(400),
                reserve = BigDecimal(10_000),
                safeFree = BigDecimal(400),
                coin = PremiumCoin.PIRATE,
                check = check,
            )
        )
    }

    private fun pirateToCosaQuote(
        amountIn: BigDecimal,
        amountInMax: BigDecimal?,
        amountOut: BigDecimal,
        amountOutMin: BigDecimal?,
        tokenOut: Token = cosaToken,
        settings: List<ISwapSetting> = emptyList(),
    ) = SwapProviderQuote(
        provider = mockk(relaxed = true),
        swapQuote = mockk(relaxed = true) {
            every { tokenIn } returns pirateToken
            every { this@mockk.tokenOut } returns tokenOut
            every { this@mockk.amountIn } returns amountIn
            every { this@mockk.amountInMax } returns amountInMax
            every { this@mockk.amountOut } returns amountOut
            every { this@mockk.amountOutMin } returns amountOutMin
            every { this@mockk.settings } returns settings
        },
    )

    private fun v3TradeData(
        uIn: UniswapToken,
        uOut: UniswapToken,
        outRaw: Long,
        options: TradeOptions,
    ) = TradeDataV3(
        trade = BestTrade(
            tradeType = TradeType.ExactIn,
            swapPath = SwapPath(listOf(SwapPathItem(uIn.address, uOut.address, FeeAmount.LOWEST))),
            amountIn = 100_00000000L.toBigInteger(),
            amountOut = outRaw.toBigInteger(),
            tokenIn = uIn,
            tokenOut = uOut,
        ),
        options = options,
        priceImpact = null,
    )

    private fun registerUniswapFinalQuoteMocks(
        uIn: UniswapToken,
        uOut: UniswapToken,
        freshTrade: TradeData,
        v3Fresh: TradeDataV3,
    ) {
        val evmBlockchainManager = mockk<EvmBlockchainManager> {
            every { getChain(BlockchainType.BinanceSmartChain) } returns Chain.BinanceSmartChain
        }
        val evmSyncSourceManager = mockk<EvmSyncSourceManager> {
            every { getHttpSyncSource(BlockchainType.BinanceSmartChain) } returns mockk {
                every { rpcSource } returns RpcSource.Http(listOf(URI("https://rpc.example")), null)
            }
        }
        val adapterManager = mockk<IAdapterManager> {
            every { getAdapterForToken<Eip20Adapter>(any()) } returns null
        }
        loadKoinModules(
            module {
                single { evmBlockchainManager }
                single { evmSyncSourceManager }
                single { adapterManager }
            }
        )
        mockkObject(UniswapKit.Companion)
        mockkObject(UniswapV3Kit.Companion)
        val router = EvmAddress(PremiumCoin.COSA.contract)
        val mockV2Kit = mockk<UniswapKit> {
            every { routerAddress(Chain.BinanceSmartChain) } returns router
            every { etherToken(any()) } returns uIn
            every { token(any(), any()) } answers { if (firstArg<EvmAddress>() == uIn.address) uIn else uOut }
            every { swapData(any(), any(), any(), any()) } returns Single.just(SwapData(emptyList(), uIn, uOut))
            every { bestTradeExactIn(any(), any(), any()) } returns freshTrade
            every { transactionData(any(), any(), freshTrade) } returns
                EvmTransactionData(router, BigInteger.ZERO, byteArrayOf())
        }
        val mockV3Kit = mockk<UniswapV3Kit> {
            every { routerAddress(Chain.BinanceSmartChain) } returns router
            every { etherToken(any()) } returns uIn
            every { token(any(), any()) } answers { if (firstArg<EvmAddress>() == uIn.address) uIn else uOut }
            coEvery {
                bestTradeExactIn(any(), any(), any(), any(), any<BigDecimal>(), any())
            } returns v3Fresh
            every { transactionData(any(), any(), v3Fresh) } returns
                EvmTransactionData(router, BigInteger.ZERO, byteArrayOf())
        }
        every { UniswapKit.getInstance() } returns mockV2Kit
        every { UniswapV3Kit.getInstance(DexType.Uniswap) } returns mockV3Kit
    }

    private fun testV2Provider() = object : BaseUniswapProvider() {
        override val id = "v2"
        override val title = "V2"
        override val icon = Res.drawable.oneinch
        override suspend fun supports(token: Token) = true
    }

    private fun testV3Provider() = object : BaseUniswapV3Provider(DexType.Uniswap) {
        override val id = "v3"
        override val title = "V3"
        override val icon = Res.drawable.oneinch
        override suspend fun supports(token: Token) = true
    }

    private val pirateToken = Token(
        coin = Coin(uid = "piratecash", name = "PirateCash", code = "PIRATE"),
        blockchain = Blockchain(BlockchainType.BinanceSmartChain, "BSC", null),
        type = TokenType.Eip20(PremiumCoin.PIRATE.contract),
        decimals = 8,
    )

    private val cosaToken = Token(
        coin = Coin(uid = "cosanta", name = "Cosanta", code = "COSA"),
        blockchain = Blockchain(BlockchainType.BinanceSmartChain, "BSC", null),
        type = TokenType.Eip20(PremiumCoin.COSA.contract),
        decimals = 8,
    )

    private fun units(coins: Long): BigInteger = coins.toBigInteger() * UNITS_PER_COIN
}

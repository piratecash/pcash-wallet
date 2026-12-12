package cash.p.terminal.modules.multiswap

import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import androidx.lifecycle.ViewModelStore
import cash.p.terminal.core.ServiceStateFlow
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
import cash.p.terminal.modules.premium.PremiumSpendGuard
import cash.p.terminal.modules.premium.PremiumLossSheetState
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.net.UnknownHostException

@OptIn(ExperimentalCoroutinesApi::class)
class SwapViewModelFiatInputTest {

    private lateinit var dispatcher: TestDispatcher
    private val currency = Currency("USD", "$", 2)
    private val tokenOut = Token(
        coin = Coin(uid = "test-coin", name = "Test Coin", code = "TST", marketCapRank = null, image = null),
        blockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null),
        type = TokenType.Native,
        decimals = 2,
    )
    private val rateFlow = MutableStateFlow<BigDecimal?>(BigDecimal("0.25"))
    private val quoteStateFlow = MutableStateFlow(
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
    private val searchingOtherOptionsFlow = MutableStateFlow(false)
    private val quoteService = mockk<SwapQuoteService>(relaxed = true) {
        every { stateFlow } returns quoteStateFlow
        every { searchingOtherOptions } returns searchingOtherOptionsFlow
        every { swapSettings } returns emptyMap()
    }
    private val balanceStateFlow = MutableSharedFlow<TokenBalanceService.State>(replay = 1).also {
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
    private val balanceService = mockk<TokenBalanceService>(relaxed = true) {
        every { stateFlow } returns ServiceStateFlow(balanceStateFlow.asSharedFlow())
    }
    private val timerStateFlow = MutableSharedFlow<TimerService.State>(replay = 1).also {
        it.tryEmit(TimerService.State(remaining = null, timeout = false))
    }
    private val timerService = mockk<TimerService>(relaxed = true) {
        every { stateFlow } returns ServiceStateFlow(timerStateFlow.asSharedFlow())
    }
    private val networkStateFlow = MutableSharedFlow<NetworkAvailabilityService.State>(replay = 1).also {
        it.tryEmit(NetworkAvailabilityService.State(networkAvailable = true, error = null))
    }
    private val networkAvailabilityService = mockk<NetworkAvailabilityService>(relaxed = true) {
        every { stateFlow } returns ServiceStateFlow(networkStateFlow.asSharedFlow())
    }
    private val tronAccountWarningStateFlow = MutableSharedFlow<Boolean>(replay = 1).also { it.tryEmit(false) }
    private val tronAccountWarningService = mockk<SwapTronAccountWarningService>(relaxed = true) {
        every { stateFlow } returns ServiceStateFlow(tronAccountWarningStateFlow.asSharedFlow())
    }
    private val marketKit = mockk<MarketKitWrapper>(relaxed = true)
    private val assetFiatRateService = mockk<AssetFiatRateService> {
        every { rateFlow("swap", tokenOut, currency) } returns rateFlow
    }
    private val currencyManager = mockk<CurrencyManager> {
        every { baseCurrency } returns currency
    }
    private val balanceHiddenManager = mockk<IBalanceHiddenManager>(relaxed = true) {
        every { anyWalletVisibilityChangedFlow } returns MutableSharedFlow()
    }
    private val refundAddressReservation = mockk<ZcashRefundAddressReservation>(relaxed = true)
    private val account = mockk<Account>()
    private val premiumSpendGuard = mockk<PremiumSpendGuard>()
    private val viewModelStore = ViewModelStore()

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

    @Test
    fun onPremiumChecked_afterShownSheet_acceptsItsAmountUntilTheNextCheckFindsNoLoss() = runTest(dispatcher) {
        val amountOut = BigDecimal("8.8")
        val quote = quoteFrom(mockk(relaxed = true))
        every { quote.amountIn } returns BigDecimal(3_000)
        every { quote.amountInMax } returns null
        every { quote.amountOut } returns amountOut
        val sheet = mockk<PremiumLossSheetState> { every { this@mockk.amount } returns BigDecimal(3_000) }
        coEvery {
            premiumSpendGuard.swapLossSheet(account, tokenOut, BigDecimal(3_000), tokenOut, amountOut, null)
        } returns sheet andThen null
        val viewModel = createViewModel()
        quoteStateFlow.value = quoteStateFlow.value.copy(quote = quote)
        advanceUntilIdle()

        viewModel.premiumLossSheet()
        viewModel.onPremiumChecked()
        assertEquals(BigDecimal(3_000), viewModel.acceptedPremiumLoss)

        viewModel.premiumLossSheet()
        viewModel.onPremiumChecked()
        assertNull(viewModel.acceptedPremiumLoss)
    }

    private fun refundAddressProvider() = mockk<IMultiSwapProvider>(relaxed = true) {
        every { title } returns "Backend"
        every { createsOrderThroughPcashServer } returns true
    }

    private fun quoteFrom(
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

    private val recipientSettings = mapOf("recipient" to Address("recipient-address"))

    private fun recipientSetting(settings: Map<String, Any?>) = SwapSettingRecipient(settings, tokenOut)

    private fun quoteWithSettings(vararg settings: ISwapSetting): SwapProviderQuote {
        val swapQuote = mockk<ISwapQuote>(relaxed = true) {
            every { this@mockk.settings } returns settings.toList()
        }
        return mockk<SwapProviderQuote>(relaxed = true) {
            every { this@mockk.swapQuote } returns swapQuote
        }
    }

    private fun createViewModel(): SwapViewModel {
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

    private suspend fun TestScope.setExpiredMultiSwapRoute(): MultiSwapRoute = setMultiSwapRoute(timeout = true)

    private suspend fun TestScope.setMultiSwapRoute(timeout: Boolean): MultiSwapRoute {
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

    private suspend fun TestScope.failMultiSwapRouteRefresh(viewModel: SwapViewModel) {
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

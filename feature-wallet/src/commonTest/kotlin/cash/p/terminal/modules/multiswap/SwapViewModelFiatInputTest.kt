package cash.p.terminal.modules.multiswap

import cash.p.terminal.entities.Address
import cash.p.terminal.modules.multiswap.action.ActionCreate
import cash.p.terminal.modules.multiswap.action.ISwapProviderAction
import cash.p.terminal.modules.multiswap.exchange.ButtonState
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.ZcashRefundAddressUnavailable
import cash.p.terminal.modules.multiswap.settings.ISwapSetting
import cash.p.terminal.modules.multiswap.settings.SwapSettingRecipient
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.math.BigDecimal
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import cash.p.terminal.modules.premium.PremiumLossSheetState
import java.net.UnknownHostException

@OptIn(ExperimentalCoroutinesApi::class)
class SwapViewModelFiatInputTest : SwapViewModelTestFixture() {

    @Test
    fun onAmountTextFiatOut_rateChanges_updatesExactOutAmount() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onAmountText(SwapAmountDirection.Out, SwapInputMode.Fiat, "1")
        advanceUntilIdle()
        rateFlow.value = BigDecimal("0.20")
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.setAmount(BigDecimal("4"), SwapAmountDirection.Out) }
        verify(exactly = 1) { quoteService.setAmount(BigDecimal("5"), SwapAmountDirection.Out, followsRate = true) }
    }

    @Test
    fun onAmountTextFiatIn_rateChanges_updatesExactInAmount() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Fiat, "1")
        advanceUntilIdle()
        rateFlow.value = BigDecimal("0.20")
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.setAmount(BigDecimal("4"), SwapAmountDirection.In) }
        verify(exactly = 1) { quoteService.setAmount(BigDecimal("5"), SwapAmountDirection.In, followsRate = true) }
    }

    @Test
    fun onAmountTextFiatOut_afterFiatAmountIn_rateChanges_updatesOnlyExactOutAmount() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Fiat, "1")
            advanceUntilIdle()
            viewModel.onAmountText(SwapAmountDirection.Out, SwapInputMode.Fiat, "2")
            advanceUntilIdle()
            clearMocks(quoteService, answers = false, recordedCalls = true)

            rateFlow.value = BigDecimal("0.50")
            advanceUntilIdle()

            verify(exactly = 0) { quoteService.setAmount(any(), SwapAmountDirection.In, any()) }
            verify(exactly = 1) { quoteService.setAmount(BigDecimal("4"), SwapAmountDirection.Out, followsRate = true) }
        }

    @Test
    fun onAmountTextTokenOut_afterFiatInput_rateChanges_doesNotUpdateExactOutAmount() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.onAmountText(SwapAmountDirection.Out, SwapInputMode.Fiat, "1")
            advanceUntilIdle()
            viewModel.onAmountText(SwapAmountDirection.Out, SwapInputMode.Token, "7")
            advanceUntilIdle()
            clearMocks(quoteService, answers = false, recordedCalls = true)

            rateFlow.value = BigDecimal("0.50")
            advanceUntilIdle()

            verify(exactly = 0) { quoteService.setAmount(any(), SwapAmountDirection.Out, any()) }
        }

    @Test
    fun onAmountTextTokenIn_afterFiatInput_rateChanges_doesNotUpdateExactInAmount() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Fiat, "1")
            advanceUntilIdle()
            viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "7")
            advanceUntilIdle()
            clearMocks(quoteService, answers = false, recordedCalls = true)

            rateFlow.value = BigDecimal("0.50")
            advanceUntilIdle()

            verify(exactly = 0) { quoteService.setAmount(any(), SwapAmountDirection.In, any()) }
        }

    @Test
    fun onAmountTextFiatIn_rateChanges_keepsPreferredProvider() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Fiat, "1")
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        rateFlow.value = BigDecimal("0.20")
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.setAmount(BigDecimal("5"), SwapAmountDirection.In, followsRate = true) }
        verify(exactly = 0) { quoteService.clearPreferredProvider() }
    }

    @Test
    fun onAmountTextFiatIn_userEntry_clearsPreferredProvider() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Fiat, "1")
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.clearPreferredProvider() }
    }

    @Test
    fun onAmountTextTokenIn_userEntry_clearsPreferredProvider() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1")
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.clearPreferredProvider() }
    }

    @Test
    fun onEnterAmountPercentage_userEntry_clearsPreferredProvider() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        balanceStateFlow.emit(balanceState(BigDecimal("10")))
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

package cash.p.terminal.modules.multiswap

import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.modules.multiswap.providers.IFixedRateSwapProvider
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.OffChainSwapProvider
import cash.p.terminal.modules.multiswap.sendtransaction.ISendTransactionService
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionSettings
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.fee.NetworkFeeWarningData
import cash.p.terminal.modules.send.fee.buildNetworkFeeWarningData
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.swap_fixed_rate_unavailable_error
import cash.p.terminal.resources.swap_no_providers_for_this_amount
import cash.p.terminal.resources.swap_out_of_min_amount
import cash.p.terminal.resources.unexpected_error
import com.piratecash.monero.signer.HardwareWalletErrorCode
import com.piratecash.monero.signer.HardwareWalletOperationException
import io.horizontalsystems.core.Translator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import kotlin.time.Clock

@OptIn(ExperimentalCoroutinesApi::class)
class SwapConfirmViewModelFixedRateTest : SwapConfirmViewModelTestBase() {

    private val fixedQuote = mockk<ISwapQuote>(relaxed = true) {
        every { tokenIn } returns token
        every { tokenOut } returns token
        every { amountIn } returns BigDecimal.ONE
        every { fixedRate } returns true
    }
    private val amountOut = BigDecimal("0.9")
    private val sent = SendTransactionResult.Btc("uid", "hash")
    private var orders = 0

    /** Each request creates the next order: "order-1", "order-2"... */
    private val provider = mockk<IFixedRateSwapProvider>(relaxed = true) {
        every { mevProtectionAvailable } returns false
        coEvery { fetchFixedRateFinalQuote(any(), any(), any(), any()) } answers { order(amountIn = thirdArg()) }
    }

    @Before
    fun setUpRates() {
        every { assetFiatRateService.rateFlow(any(), any(), any()) } returns flowOf(BigDecimal(100))
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } returns "text"
    }

    @Test
    fun fetchFinalQuote_fixedExactIn_requestsFixedOrderForTheInput() = runTest(dispatcher) {
        createFixedRateViewModel()

        coVerify(exactly = 1) {
            provider.fetchFixedRateFinalQuote(token, token, BigDecimal.ONE, SwapExecutionMode.ExactIn)
        }
        coVerify(exactly = 0) { provider.fetchFinalQuote(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun fetchFinalQuote_fixedExactOut_requestsFixedOrderForTheRequestedOutput() = runTest(dispatcher) {
        val requested = BigDecimal("5")

        createViewModel(
            provider = provider,
            executionMode = SwapExecutionMode.NativeExactOut,
            direction = SwapAmountDirection.Out,
            requestedAmountOut = requested,
            quote = fixedQuote,
        )
        runCurrent()

        coVerify(exactly = 1) {
            provider.fetchFixedRateFinalQuote(token, token, requested, SwapExecutionMode.NativeExactOut)
        }
        coVerify(exactly = 0) { provider.fetchFinalQuote(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun fetchFinalQuote_providerWithoutFixedRate_failsWithoutFloatingOrder() = runTest(dispatcher) {
        val floatingOnly = mockk<OffChainSwapProvider>(relaxed = true) {
            every { mevProtectionAvailable } returns false
        }

        val viewModel = createViewModel(floatingOnly, quote = fixedQuote)
        runCurrent()

        assertEquals(SwapQuoteStatus.Failed, viewModel.uiState.quoteStatus)
        coVerify(exactly = 0) { floatingOnly.fetchFinalQuote(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun createState_fixedOrderBeforeDeadline_showsCountdown() = runTest(dispatcher) {
        val viewModel = createFixedRateViewModel()

        assertEquals(SwapQuoteStatus.Ready, viewModel.uiState.quoteStatus)
        assertNotNull(viewModel.uiState.expiresIn)
        assertTrue(viewModel.uiState.fixedRate)
    }

    @Test
    fun createState_newOrderFails_supportOfTheOldOrderDisappears() = runTest(dispatcher) {
        val viewModel = createFixedRateViewModel()
        assertEquals("order-1", viewModel.uiState.support?.exchangeId)
        coEvery { provider.fetchFixedRateFinalQuote(any(), any(), any(), any()) } throws IllegalStateException()

        viewModel.refresh()
        runCurrent()

        assertNull(viewModel.uiState.support)
    }

    @Test
    fun onSendRequested_deadlinePassed_doesNotSend() = runTest(dispatcher) {
        val service = sendServiceReturning { sent }
        val viewModel = createFixedRateViewModel(service)

        advanceTimeBy(ORDER_LIFETIME_MS + 1_000)
        assertEquals(SwapQuoteStatus.Expired, viewModel.uiState.quoteStatus)
        viewModel.onClickSendWithWarningCheck()
        viewModel.onFeeWarningConfirmed()
        runCurrent()

        coVerify(exactly = 0) { service.send(any()) }
        assertNull(viewModel.sendResult)
    }

    @Test
    fun onSendRequested_floatingOrderPastDeadline_doesNotSend() = runTest(dispatcher) {
        val service = sendServiceReturning { sent }
        val floating = mockk<OffChainSwapProvider>(relaxed = true) {
            every { mevProtectionAvailable } returns false
            coEvery { fetchFinalQuote(any(), any(), any(), any(), any(), any()) } returns
                finalQuote(validUntilMillis = 1)
        }
        val viewModel = createViewModel(floating, serviceOverride = service)
        runCurrent()

        viewModel.onFeeWarningConfirmed()
        runCurrent()

        coVerify(exactly = 0) { service.send(any()) }
    }

    @Test
    fun onSendRequested_newOrderStillRequested_doesNotSendTheOldOne() = runTest(dispatcher) {
        val service = sendServiceReturning { sent }
        val viewModel = createFixedRateViewModel(service)
        val nextOrder = CompletableDeferred<ISwapFinalQuote>()
        coEvery { provider.fetchFixedRateFinalQuote(any(), any(), any(), any()) } coAnswers { nextOrder.await() }

        viewModel.refresh()
        viewModel.onFeeWarningConfirmed()
        runCurrent()

        coVerify(exactly = 0) { service.send(any()) }
        nextOrder.complete(order())
    }

    @Test
    fun refresh_afterExpiry_requestsNewOrder() = runTest(dispatcher) {
        val viewModel = createFixedRateViewModel()
        advanceTimeBy(ORDER_LIFETIME_MS + 1_000)

        viewModel.refresh()
        runCurrent()

        assertEquals(2, orders)
        assertFalse(viewModel.uiState.expired)
        assertNotNull(viewModel.uiState.expiresIn)
    }

    @Test
    fun sendTransactionSettingsChanged_fixedRate_keepsTheOrder() = runTest(dispatcher) {
        createFixedRateViewModel()

        sendTransactionSettings.value = SendTransactionSettings.Ton("receive-address")
        runCurrent()

        assertEquals(1, orders)
    }

    @Test
    fun refresh_whileSending_keepsAndSavesThePaidOrder() = runTest(dispatcher) {
        val sending = CompletableDeferred<SendTransactionResult>()
        val viewModel = createFixedRateViewModel(sendServiceReturning { sending.await() })

        viewModel.onClickSendWithWarningCheck()
        viewModel.refresh()
        sendTransactionSettings.value = SendTransactionSettings.Ton("receive-address")
        transactionStates.emit(sendTransactionServiceState.copy(availableBalance = BigDecimal("0.1")))
        runCurrent()
        sending.complete(sent)
        runCurrent()
        viewModel.refresh()
        runCurrent()

        assertEquals(1, orders)
        verify(exactly = 1) { provider.onTransactionCompleted(match { it.transactionId == "order-1" }, sent) }
    }

    @Test
    fun createState_deadlinePassesWhileSending_keepsSwapButtonWithoutExpiry() = runTest(dispatcher) {
        val sending = CompletableDeferred<SendTransactionResult>()
        val viewModel = createFixedRateViewModel(sendServiceReturning { sending.await() })

        viewModel.onClickSendWithWarningCheck()
        advanceTimeBy(ORDER_LIFETIME_MS + 1_000)

        assertEquals(SwapQuoteStatus.Sending, viewModel.uiState.quoteStatus)
        assertFalse(viewModel.uiState.expired)
        assertNull(viewModel.uiState.expiresIn)

        sending.complete(sent)
        runCurrent()

        assertEquals(SwapQuoteStatus.Sending, viewModel.uiState.quoteStatus)
    }

    @Test
    fun createState_sendFailsAfterDeadline_offersRefresh() = runTest(dispatcher) {
        val sending = CompletableDeferred<SendTransactionResult>()
        val viewModel = createFixedRateViewModel(sendServiceReturning { sending.await() })
        viewModel.onClickSendWithWarningCheck()
        advanceTimeBy(ORDER_LIFETIME_MS + 1_000)

        sending.completeExceptionally(IllegalStateException("send failed"))
        runCurrent()

        assertTrue(viewModel.sendResult is SendResult.Failed)
        assertEquals(SwapQuoteStatus.Failed, viewModel.uiState.quoteStatus)
    }

    @Test
    fun createState_deviceCancelAfterDeadline_expiresTheRestoredOrder() = runTest(dispatcher) {
        val sending = CompletableDeferred<SendTransactionResult>()
        val viewModel = createFixedRateViewModel(sendServiceReturning { sending.await() })
        viewModel.onClickSendWithWarningCheck()
        advanceTimeBy(ORDER_LIFETIME_MS + 1_000)

        sending.completeExceptionally(HardwareWalletOperationException(HardwareWalletErrorCode.Cancelled, "cancelled"))
        runCurrent()

        assertNull(viewModel.sendResult)
        assertEquals(SwapQuoteStatus.Expired, viewModel.uiState.quoteStatus)
    }

    @Test
    fun createState_sendFailsBeforeDeadline_hidesTheCountdownAndKeepsTheSupport() = runTest(dispatcher) {
        val viewModel = createFixedRateViewModel(sendServiceReturning { throw IllegalStateException("send failed") })

        viewModel.onClickSendWithWarningCheck()
        runCurrent()

        assertNull(viewModel.uiState.expiresIn)
        assertEquals("order-1", viewModel.uiState.support?.exchangeId)
    }

    @Test
    fun executeSwap_fixedRate_withdrawsTheOrderBeforeSigning() = runTest(dispatcher) {
        val service = sendServiceReturning { sent }
        val viewModel = createFixedRateViewModel(service)

        viewModel.onClickSendWithWarningCheck()
        runCurrent()

        coVerifyOrder {
            provider.onDepositStarted(match { it.transactionId == "order-1" })
            service.send(any())
        }
    }

    @Test
    fun executeSwap_retryAfterDeviceCancel_paysTheSameOrder() = runTest(dispatcher) {
        var attempts = 0
        val service = sendServiceReturning {
            if (++attempts == 1) throw HardwareWalletOperationException(HardwareWalletErrorCode.Cancelled, "cancelled")
            sent
        }
        val viewModel = createFixedRateViewModel(service)

        viewModel.onClickSendWithWarningCheck()
        runCurrent()
        assertNull(viewModel.sendResult)
        assertEquals(SwapQuoteStatus.Ready, viewModel.uiState.quoteStatus)
        assertNotNull(viewModel.uiState.expiresIn)
        viewModel.onClickSendWithWarningCheck()
        runCurrent()

        assertEquals(1, orders)
        verify(exactly = 1) { provider.onTransactionCompleted(match { it.transactionId == "order-1" }, sent) }
    }

    @Test
    fun sendTransactionSettingsChanged_whileOnChainSwapIsSent_requotesOnlyAfterTheFailure() = runTest(dispatcher) {
        val sending = CompletableDeferred<SendTransactionResult>()
        val onChain = mockk<IMultiSwapProvider>(relaxed = true) {
            every { mevProtectionAvailable } returns false
            coEvery { fetchFinalQuote(any(), any(), any(), any(), any(), any()) } returns finalQuote()
        }
        val newSettings = SendTransactionSettings.Ton("receive-address")
        val viewModel = createViewModel(onChain, serviceOverride = sendServiceReturning { sending.await() })
        runCurrent()

        viewModel.onClickSendWithWarningCheck()
        sendTransactionSettings.value = newSettings
        runCurrent()
        coVerify(exactly = 1) { onChain.fetchFinalQuote(any(), any(), any(), any(), any(), any()) }

        sending.completeExceptionally(IllegalStateException("send failed"))
        runCurrent()
        coVerify(exactly = 1) { onChain.fetchFinalQuote(any(), any(), any(), any(), newSettings, any()) }
    }

    @Test
    fun refresh_newFixedOrderFails_clearsWhatThePreviousOrderPromised() = runTest(dispatcher) {
        val viewModel = createFixedRateViewModel()
        assertEquals(amountOut, viewModel.uiState.amountOutMin)
        coEvery { provider.fetchFixedRateFinalQuote(any(), any(), any(), any()) } throws IllegalStateException("raw")

        viewModel.refresh()
        runCurrent()

        assertEquals(SwapQuoteStatus.Failed, viewModel.uiState.quoteStatus)
        assertNull(viewModel.uiState.expiresIn)
        viewModel.assertNothingPromised()
    }

    @Test
    fun shrinkAmountIn_fixedRate_clearsTheOldOrderUntilTheNewOneArrives() = runTest(dispatcher) {
        val available = BigDecimal("0.6")
        val nextOrder = CompletableDeferred<Unit>()
        coEvery { provider.fetchFixedRateFinalQuote(any(), any(), available, any()) } coAnswers {
            nextOrder.await()
            order(amountIn = available)
        }
        val viewModel = createFixedRateViewModel()

        transactionStates.emit(sendTransactionServiceState.copy(availableBalance = available))
        runCurrent()

        assertEquals(available, viewModel.uiState.amountIn)
        assertEquals(SwapQuoteStatus.Loading, viewModel.uiState.quoteStatus)
        viewModel.assertNothingPromised()

        nextOrder.complete(Unit)
        runCurrent()

        assertEquals(available, viewModel.uiState.amountIn)
        assertEquals(amountOut, viewModel.uiState.amountOut)
    }

    @Test
    fun shrinkAmountIn_feeWarningOpen_closesItWithoutPayingTheNewOrder() = runTest(dispatcher) {
        mockkStatic(::buildNetworkFeeWarningData)
        every { buildNetworkFeeWarningData(any(), any(), any(), any(), any()) } returns
            NetworkFeeWarningData("TRON", "1 TRX", "2 TRX", "TRX")
        val service = sendServiceReturning { sent }
        val viewModel = createFixedRateViewModel(service)
        viewModel.onClickSendWithWarningCheck()
        assertNotNull(viewModel.feeWarningData)

        transactionStates.emit(sendTransactionServiceState.copy(availableBalance = BigDecimal("0.6")))
        runCurrent()

        assertEquals(BigDecimal("0.6"), viewModel.uiState.amountIn)
        assertNull(viewModel.feeWarningData)
        coVerify(exactly = 0) { service.send(any()) }
    }

    @Test
    fun createState_providerReportsNoPriceImpact_showsMarketDeviationWithoutCaution() = runTest(dispatcher) {
        coEvery { provider.fetchFixedRateFinalQuote(any(), any(), any(), any()) } returns
            order(amountOut = BigDecimal("0.5"))

        val state = createFixedRateViewModel().uiState

        assertEquals(0, BigDecimal(-50).compareTo(state.priceImpact))
        assertEquals(PriceImpactLevel.Warning, state.priceImpactLevel)
        assertTrue(state.cautions.isEmpty())
        assertTrue(state.validQuote)
    }

    @Test
    fun createState_unknownFiatRate_hidesMarketDeviation() = runTest(dispatcher) {
        every { assetFiatRateService.rateFlow(any(), any(), any()) } returns flowOf(null)

        assertNull(createFixedRateViewModel().uiState.priceImpact)
    }

    @Test
    fun createState_outputWithoutMarketPrice_hidesMarketDeviation() = runTest(dispatcher) {
        // Subscription order: input, output, guaranteed output
        every { assetFiatRateService.rateFlow(any(), any(), any()) } returnsMany
            listOf(flowOf(BigDecimal(100)), flowOf(BigDecimal.ZERO))

        val state = createFixedRateViewModel().uiState

        assertEquals(0, BigDecimal(100).compareTo(state.fiatAmountIn))
        assertNull(state.fiatAmountOut)
        assertNull(state.priceImpact)
    }

    @Test
    fun createState_providerReportsPriceImpact_showsProviderValue() = runTest(dispatcher) {
        val onChain = mockk<IMultiSwapProvider>(relaxed = true) {
            every { mevProtectionAvailable } returns false
            coEvery { fetchFinalQuote(any(), any(), any(), any(), any(), any()) } returns
                order().copy(priceImpact = BigDecimal("2"))
        }

        val viewModel = createViewModel(onChain)
        runCurrent()

        assertEquals(BigDecimal("-2"), viewModel.uiState.priceImpact)
    }

    @Test
    fun createState_limitOrRateErrors_showFormTexts() = runTest(dispatcher) {
        every { Translator.getString(Res.string.swap_out_of_min_amount, "0.5") } returns "min 0.5"
        every { Translator.getString(Res.string.swap_no_providers_for_this_amount, *anyVararg()) } returns "range"
        every { Translator.getString(Res.string.swap_fixed_rate_unavailable_error, *anyVararg()) } returns "no rate"

        assertEquals("min 0.5", criticalErrorOf(SwapDepositTooSmall(BigDecimal("0.5"))))
        assertEquals("range", criticalErrorOf(SwapAmountOutOfRange()))
        assertEquals("no rate", criticalErrorOf(SwapFixedRateUnavailable()))
    }

    @Test
    fun createState_orderDiffersFromQuote_hidesRawExceptionText() = runTest(dispatcher) {
        every { Translator.getString(Res.string.unexpected_error, *anyVararg()) } returns "generic"

        assertEquals("generic", criticalErrorOf(IllegalStateException("raw text")))
    }

    private fun criticalErrorOf(error: Throwable): String? {
        coEvery { provider.fetchFixedRateFinalQuote(any(), any(), any(), any()) } throws error
        return createFixedRateViewModel().uiState.criticalError
    }

    private fun SwapConfirmViewModel.assertNothingPromised() {
        assertNull(uiState.amountOut)
        assertNull(uiState.amountOutMin)
        assertNull(uiState.fiatAmountOut)
        assertNull(uiState.fiatAmountOutMin)
        assertNull(uiState.priceImpact)
        assertTrue(uiState.quoteFields.isEmpty())
    }

    private fun createFixedRateViewModel(
        service: ISendTransactionService<*> = sendServiceReturning { sent },
    ): SwapConfirmViewModel {
        val viewModel = createViewModel(provider, quote = fixedQuote, serviceOverride = service)
        dispatcher.scheduler.runCurrent()
        return viewModel
    }

    private fun order(
        amountIn: BigDecimal = BigDecimal.ONE,
        amountOut: BigDecimal = this.amountOut,
    ) = SwapFinalQuoteEvm(
        tokenIn = token,
        tokenOut = token,
        amountIn = amountIn,
        amountOut = amountOut,
        amountOutMin = amountOut,
        sendTransactionData = SendTransactionData.Unsupported,
        priceImpact = null,
        fields = listOf(mockk()),
        swapProviderTransaction = providerTransaction("order-${++orders}"),
        validUntilMillis = Clock.System.now().toEpochMilliseconds() + ORDER_LIFETIME_MS,
    )

    private fun providerTransaction(id: String) = SwapProviderTransaction(
        outgoingRecordUid = null,
        transactionId = id,
        status = "new",
        provider = SwapProvider.CHANGENOW,
        coinUidIn = "bitcoin",
        blockchainTypeIn = "bitcoin",
        amountIn = BigDecimal.ONE,
        addressIn = "address-in",
        coinUidOut = "ethereum",
        blockchainTypeOut = "ethereum",
        amountOut = amountOut,
        addressOut = "address-out",
        fixedRate = true,
    )

    private companion object {
        const val ORDER_LIFETIME_MS = 120_000L
    }
}

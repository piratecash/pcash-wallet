package cash.p.terminal.modules.multiswap

import cash.p.terminal.core.ZcashMaxSendable
import cash.p.terminal.core.ISendZcashAdapter
import cash.p.terminal.core.ZcashFeeEstimate
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.OffChainSwapProvider
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.services.SendTransactionServiceZCash
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.bitcoincore.storage.UtxoFilters
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module
import java.math.BigDecimal

/** The swap button follows the real Zcash service: a pending estimate must hold it on every provider kind. */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapConfirmViewModelZcashSendableTest : SwapConfirmViewModelTestBase() {

    private val balanceUpdates = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val adapter = mockk<ISendZcashAdapter>(relaxed = true) {
        every { maxSpendableBalance } returns BigDecimal("100")
        every { fee } returns MutableStateFlow(BigDecimal.ZERO)
        every { balanceUpdatedFlow } returns balanceUpdates
        every { saplingPoolClosedFlow } returns MutableStateFlow(false)
        coEvery { validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent
        coEvery { maxSendable(any(), any(), any(), any()) } returns
            ZcashMaxSendable(BigDecimal("100"), limitedBySize = false)
    }

    @Before
    fun stubZcashService() {
        loadKoinModules(
            module {
                single<PendingTransactionRegistrar> { mockk(relaxed = true) }
                single<WalletUseCase> {
                    mockk(relaxed = true) { coEvery { createWalletIfNotExists(any()) } returns previewWallet }
                }
                single<IAdapterManager> {
                    mockk(relaxed = true) {
                        coEvery { awaitAdapterForWallet<ISendZcashAdapter>(any(), any()) } returns adapter
                    }
                }
                single<MarketKitWrapper> {
                    mockk(relaxed = true) { every { coinPrice(any(), any()) } returns null }
                }
                single<IAppNumberFormatter> { mockk(relaxed = true) }
                single<CurrencyManager> {
                    mockk(relaxed = true) { every { baseCurrency } returns Currency("USD", "$", 2) }
                }
                single<OfflineOperationGate> { mockk(relaxed = true) }
            }
        )
    }

    @Test
    fun validQuote_offChainEstimatePending_isFalseUntilItArrives() = runTest(dispatcher) {
        assertHeldUntilTheEstimateArrives(mockk<OffChainSwapProvider>(relaxed = true))
    }

    @Test
    fun validQuote_onChainEstimatePending_isFalseUntilItArrives() = runTest(dispatcher) {
        assertHeldUntilTheEstimateArrives(mockk<IMultiSwapProvider>(relaxed = true))
    }

    @Test
    fun loading_offChainEstimatePending_isShownInsteadOfTheRefreshButtonWithoutANewQuote() = runTest(dispatcher) {
        assertLoadingUntilTheEstimateArrives(mockk<OffChainSwapProvider>(relaxed = true))
    }

    @Test
    fun loading_onChainEstimatePending_isShownInsteadOfTheRefreshButtonWithoutANewQuote() = runTest(dispatcher) {
        assertLoadingUntilTheEstimateArrives(mockk<IMultiSwapProvider>(relaxed = true))
    }

    @Test
    fun loading_balanceUpdateReplansTheFee_isShownUntilTheNewEstimate() = runTest(dispatcher) {
        coEvery { adapter.estimateFee(any(), any(), any()) } returns ZcashFeeEstimate.Planned(ESTIMATE)
        val provider = mockk<OffChainSwapProvider>(relaxed = true)
        val viewModel = confirmViewModel(provider)
        settle()
        assertFalse(viewModel.uiState.loading)
        val estimate = CompletableDeferred<ZcashFeeEstimate>()
        coEvery { adapter.estimateFee(any(), any(), any()) } coAnswers { estimate.await() }

        balanceUpdates.emit(Unit)
        settle()
        assertTrue(viewModel.uiState.loading)

        estimate.complete(ZcashFeeEstimate.Planned(ESTIMATE))
        settle()
        assertFalse(viewModel.uiState.loading)
        assertTrue(viewModel.uiState.validQuote)
        coVerify(exactly = 1) { provider.fetchFinalQuote(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun refresh_sameFinalQuote_finishesLoading() = runTest(dispatcher) {
        coEvery { adapter.estimateFee(any(), any(), any()) } returns ZcashFeeEstimate.Planned(ESTIMATE)
        val viewModel = confirmViewModel(mockk<OffChainSwapProvider>(relaxed = true))
        settle()

        viewModel.refresh()
        settle()

        assertFalse(viewModel.uiState.loading)
    }

    @Test
    fun validQuote_offChainEstimateUnavailable_staysOpenOnTheFallback() = runTest(dispatcher) {
        coEvery { adapter.estimateFee(any(), any(), any()) } returnsMany
            listOf(ZcashFeeEstimate.Unavailable, ZcashFeeEstimate.Planned(ESTIMATE))

        val viewModel = confirmViewModel(mockk<OffChainSwapProvider>(relaxed = true))
        settle()

        assertTrue(viewModel.uiState.validQuote)
        assertFalse(viewModel.uiState.loading)
    }

    @Test
    fun amountIn_vaultDepositAboveItsMaximum_shrinksToItAndBecomesSendable() = runTest(dispatcher) {
        val max = BigDecimal("0.9")
        coEvery { adapter.estimateFee(any(), any(), any(), any(), any()) } returns ZcashFeeEstimate.Planned(ESTIMATE)
        coEvery { adapter.maxSendable("t1vault", any(), any(), SWAP_TEXT) } returns
            ZcashMaxSendable(max, limitedBySize = false)

        val viewModel = confirmViewModel(mockk<IMultiSwapProvider>(relaxed = true), deposit = ::vaultDeposit)
        settle()

        assertEquals(max, viewModel.uiState.amountIn)
        assertTrue(viewModel.uiState.readyToSwap)
        coVerify { adapter.estimateFee(max, "t1vault", "", any(), SWAP_TEXT) }
    }

    @Test
    fun amountIn_vaultDepositOfTheWholeBalance_isKeptAndReadyToSwap() = runTest(dispatcher) {
        every { adapter.maxSpendableBalance } returns BigDecimal.ONE
        coEvery { adapter.estimateFee(any(), any(), any(), any(), any()) } returns ZcashFeeEstimate.Planned(ESTIMATE)
        coEvery { adapter.maxSendable("t1vault", any(), any(), SWAP_TEXT) } returns
            ZcashMaxSendable(BigDecimal.ONE, limitedBySize = false)

        val viewModel = confirmViewModel(mockk<IMultiSwapProvider>(relaxed = true), deposit = ::vaultDeposit)
        settle()

        assertEquals(BigDecimal.ONE, viewModel.uiState.amountIn)
        assertTrue(viewModel.uiState.readyToSwap)
    }

    @Test
    fun quoteStatus_onChainFeeKnownOnlyAfterTheQuoteIsOutdated_isExpiredUntilANewQuote() = runTest(dispatcher) {
        val viewModel = confirmViewModelWithALateFee(mockk<IMultiSwapProvider>(relaxed = true))

        assertEquals(SwapQuoteStatus.Expired, viewModel.uiState.quoteStatus)

        viewModel.refresh()
        settle()
        assertEquals(SwapQuoteStatus.Ready, viewModel.uiState.quoteStatus)
    }

    @Test
    fun quoteStatus_onChainQuoteAppliedLongAfterItsRequest_isExpired() = runTest(dispatcher) {
        coEvery { adapter.estimateFee(any(), any(), any(), any(), any()) } returns ZcashFeeEstimate.Planned(ESTIMATE)

        val viewModel = confirmViewModel(mockk<IMultiSwapProvider>(relaxed = true), deposit = { amount ->
            uptimeProvider.sleptMillis += QUOTE_PROMISE_MS
            vaultDeposit(amount)
        })
        settle()

        assertEquals(SwapQuoteStatus.Expired, viewModel.uiState.quoteStatus)
    }

    @Test
    fun quoteStatus_offChainFeeKnownLate_isReady() = runTest(dispatcher) {
        val viewModel = confirmViewModelWithALateFee(mockk<OffChainSwapProvider>(relaxed = true))

        assertEquals(SwapQuoteStatus.Ready, viewModel.uiState.quoteStatus)
    }

    @Test
    fun onFeeWarningConfirmed_onChainQuoteOutdatedMeanwhile_doesNotSend() = runTest(dispatcher) {
        confirmFeeWarningAfter(QUOTE_PROMISE_MS)

        coVerify(exactly = 0) { adapter.send(any(), any(), any(), any(), any()) }
    }

    @Test
    fun onFeeWarningConfirmed_onlyTheShortTimerPassed_sends() = runTest(dispatcher) {
        confirmFeeWarningAfter(60_000)

        coVerify(exactly = 1) { adapter.send(BigDecimal.ONE, "t1vault", "", opReturn = SWAP_TEXT) }
    }

    /** The phone sleeps through the lifetime of the quote, and only then the fee gets planned. */
    private fun TestScope.confirmViewModelWithALateFee(provider: IMultiSwapProvider): SwapConfirmViewModel {
        val estimate = CompletableDeferred<ZcashFeeEstimate>()
        coEvery { adapter.estimateFee(any(), any(), any(), any(), any()) } coAnswers { estimate.await() }
        val viewModel = confirmViewModel(provider, deposit = ::vaultDeposit)
        settle()
        assertEquals(SwapQuoteStatus.Loading, viewModel.uiState.quoteStatus)

        uptimeProvider.sleptMillis += QUOTE_PROMISE_MS
        estimate.complete(ZcashFeeEstimate.Planned(ESTIMATE))
        settle()
        return viewModel
    }

    private fun TestScope.confirmFeeWarningAfter(millis: Long) {
        coEvery { adapter.estimateFee(any(), any(), any(), any(), any()) } returns ZcashFeeEstimate.Planned(ESTIMATE)
        val viewModel = confirmViewModel(mockk<IMultiSwapProvider>(relaxed = true), deposit = ::vaultDeposit)
        settle()
        assertEquals(SwapQuoteStatus.Ready, viewModel.uiState.quoteStatus)

        uptimeProvider.sleptMillis += millis
        viewModel.onFeeWarningConfirmed()
        settle()
    }

    private fun vaultDeposit(amount: BigDecimal) = SendTransactionData.ZcashVault("t1vault", amount, SWAP_TEXT)

    private fun TestScope.assertLoadingUntilTheEstimateArrives(provider: IMultiSwapProvider) {
        val estimate = CompletableDeferred<ZcashFeeEstimate>()
        coEvery { adapter.estimateFee(any(), any(), any()) } coAnswers { estimate.await() }
        val service = SendTransactionServiceZCash(token)

        val viewModel = confirmViewModel(provider, service)
        settle()
        assertTrue(viewModel.uiState.loading)
        assertFalse(viewModel.uiState.validQuote)
        assertFalse(service.stateFlow.value.sendable)

        estimate.complete(ZcashFeeEstimate.Planned(ESTIMATE))
        settle()
        assertFalse(viewModel.uiState.loading)
        assertTrue(viewModel.uiState.validQuote)
        assertTrue(service.stateFlow.value.sendable)
        coVerify(exactly = 1) { provider.fetchFinalQuote(any(), any(), any(), any(), any(), any()) }
    }

    private fun TestScope.assertHeldUntilTheEstimateArrives(provider: IMultiSwapProvider) {
        val estimate = CompletableDeferred<ZcashFeeEstimate>()
        coEvery { adapter.estimateFee(any(), any(), any()) } coAnswers { estimate.await() }

        val viewModel = confirmViewModel(provider)
        settle()
        assertFalse(viewModel.uiState.validQuote)

        estimate.complete(ZcashFeeEstimate.Planned(ESTIMATE))
        settle()
        assertTrue(viewModel.uiState.validQuote)
    }

    private fun confirmViewModel(
        provider: IMultiSwapProvider,
        service: SendTransactionServiceZCash = SendTransactionServiceZCash(token),
        deposit: (BigDecimal) -> SendTransactionData = { DEPOSIT },
    ): SwapConfirmViewModel {
        every { provider.mevProtectionAvailable } returns false
        coEvery { provider.fetchFinalQuote(any(), any(), any(), any(), any(), any()) } coAnswers {
            SwapFinalQuoteEvm(
                tokenIn = token,
                tokenOut = token,
                amountIn = thirdArg(),
                amountOut = BigDecimal.ONE,
                amountOutMin = BigDecimal.ONE,
                sendTransactionData = deposit(thirdArg()),
                priceImpact = null,
                fields = emptyList(),
            )
        }
        return createViewModel(provider, serviceOverride = service)
    }

    private fun TestScope.settle() {
        advanceTimeBy(5_000)
        runCurrent()
    }

    private companion object {
        const val SWAP_TEXT = "=:r:thor1recipient:0/1/0"
        const val QUOTE_PROMISE_MS = 15 * 60 * 1000L
        val ESTIMATE: BigDecimal = BigDecimal("0.00015")
        val DEPOSIT = SendTransactionData.Btc(
            address = "t1deposit",
            memo = "",
            amount = BigDecimal.ONE,
            recommendedGasRate = null,
            minimumSendAmount = null,
            changeToFirstInput = false,
            utxoFilters = UtxoFilters(),
            feesMap = emptyMap(),
        )
    }
}

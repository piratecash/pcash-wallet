package cash.p.terminal.modules.evmfee.eip1559

import cash.p.terminal.modules.evmfee.FeeSettingsWarning
import cash.p.terminal.modules.evmfee.GasPriceInfo
import cash.p.terminal.ui_compose.entities.DataState
import cash.p.terminal.wallet.Warning
import io.horizontalsystems.ethereumkit.core.eip1559.Eip1559GasPriceProvider
import io.horizontalsystems.ethereumkit.core.eip1559.FeeHistory
import io.horizontalsystems.ethereumkit.models.Chain
import io.horizontalsystems.ethereumkit.models.GasPrice
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.reactivex.Flowable
import io.reactivex.Single
import io.reactivex.subjects.SingleSubject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

class Eip1559GasPriceServiceTest {

    private val gasProvider = mockk<Eip1559GasPriceProvider>()
    private val service = Eip1559GasPriceService(gasProvider, Flowable.empty(), Chain.Ethereum)
    private val collectorScope = CoroutineScope(Dispatchers.Unconfined)

    @After
    fun tearDown() {
        collectorScope.cancel()
    }

    @Test
    fun retry_customPriceLostToError_recoversToRecommended() = runBlocking {
        val pendingFetch = SingleSubject.create<FeeHistory>()
        stubFetches(pendingFetch, Single.just(feeHistory))
        service.start()
        service.setGasPrice(maxFee = 30, priorityFee = 3)
        pendingFetch.onError(IOException("timeout"))
        awaitState { it is DataState.Error }

        service.retry()

        val info = awaitState { it is DataState.Success }.dataOrNull
        assertEquals(RECOMMENDED_MAX_FEE, info?.gasPrice?.max)
        assertEquals(true, info?.default)
    }

    @Test
    fun retry_twice_lateFailureDoesNotOverwriteSuccess() = runBlocking {
        val firstRetryFetch = SingleSubject.create<FeeHistory>()
        val secondRetryFetch = SingleSubject.create<FeeHistory>()
        stubFetches(Single.error(IOException("timeout")), firstRetryFetch, secondRetryFetch)
        service.start()
        awaitState { it is DataState.Error }

        service.retry()
        service.retry()
        firstRetryFetch.onSuccess(feeHistory)
        awaitState { it is DataState.Success }
        secondRetryFetch.onError(IOException("timeout"))

        assertEquals(RECOMMENDED_MAX_FEE, service.stateFlow.value.dataOrNull?.gasPrice?.max)
        verify(exactly = 2) { gasProvider.feeHistorySingle(any(), any(), any()) }
    }

    @Test
    fun setRecommended_cancelledFetchFails_doesNotOverwriteNewerSuccess() = runBlocking {
        val cancelledFetch = SingleSubject.create<FeeHistory>()
        val newerFetch = SingleSubject.create<FeeHistory>()
        stubFetches(cancelledFetch, newerFetch)
        val states = recordStates()
        service.start()
        // Cancelling a fetch that has not started yet would never reach its error handling.
        awaitSubscribed(cancelledFetch)

        service.setRecommended()
        newerFetch.onSuccess(feeHistory)
        awaitState { it is DataState.Success }
        cancelledFetch.onError(IOException("timeout"))

        assertTrue(states.none { it is DataState.Error })
        assertEquals(RECOMMENDED_MAX_FEE, service.stateFlow.value.dataOrNull?.gasPrice?.max)
    }

    @Test
    fun start_withInitialGasPrice_keepsDappMaxFeeAndPriorityFee() {
        val dappGasPrice = GasPrice.Eip1559(maxFeePerGas = 1_500_000_000, maxPriorityFeePerGas = 1_000_000_000)
        val service = startedDappService(dappGasPrice)

        val state = service.stateFlow.value
        val gasPrice = state.dataOrNull?.gasPrice as? GasPrice.Eip1559
        assertTrue(state is DataState.Success)
        assertEquals(dappGasPrice.maxFeePerGas, gasPrice?.maxFeePerGas)
        assertEquals(dappGasPrice.maxPriorityFeePerGas, gasPrice?.maxPriorityFeePerGas)
    }

    @Test
    fun start_historyBelowMinGasPrice_recommendsMinimumWithHeadroom() = runBlocking {
        val minGasPrice = GasPrice.Eip1559(maxFeePerGas = 1_000, maxPriorityFeePerGas = 300)
        val service = Eip1559GasPriceService(gasProvider, Flowable.empty(), Chain.Ethereum, minGasPrice)
        stubFetches(Single.just(feeHistory))

        service.start()

        val gasPrice = withTimeout(TIMEOUT_MS) { service.stateFlow.first { it is DataState.Success } }
            .dataOrNull?.gasPrice as? GasPrice.Eip1559
        assertEquals(1_250L, gasPrice?.maxFeePerGas)
        assertEquals(300L, gasPrice?.maxPriorityFeePerGas)
    }

    @Test
    fun start_robinhoodPaidHistory_recommendsZeroTipWithBaseFeeHeadroom() = runBlocking {
        val gasPrice = startedService(Chain.RobinhoodChain).eip1559Price()

        assertEquals(0L, gasPrice.maxPriorityFeePerGas)
        assertEquals(ROBINHOOD_MAX_FEE, gasPrice.maxFeePerGas)
    }

    @Test
    fun setPriorityFee_robinhood_raisesMaxFeeByTipWithoutWarnings() = runBlocking {
        val service = startedService(Chain.RobinhoodChain)

        service.changeTip(200)

        assertEquals(200L, service.eip1559Price().maxPriorityFeePerGas)
        assertEquals(ROBINHOOD_MAX_FEE + 200, service.eip1559Price().maxFeePerGas)
        assertEquals(emptyList<Warning>(), service.stateFlow.value.dataOrNull?.warnings)
    }

    @Test
    fun setPriorityFee_robinhoodTipLowered_returnsMaxFeeToBase() = runBlocking {
        val service = startedService(Chain.RobinhoodChain)
        service.changeTip(200)

        service.changeTip(0)

        assertEquals(ROBINHOOD_MAX_FEE, service.eip1559Price().maxFeePerGas)
    }

    @Test
    fun setPriorityFee_robinhoodTypedMaxFee_recalculatesFromRecommended() = runBlocking {
        val service = startedService(Chain.RobinhoodChain)
        service.setGasPrice(maxFee = 10, priorityFee = 0)

        service.changeTip(60)

        assertEquals(ROBINHOOD_MAX_FEE + 60, service.eip1559Price().maxFeePerGas)
    }

    @Test
    fun setPriorityFee_negativeTip_countsAsZero() = runBlocking {
        val service = startedService(Chain.RobinhoodChain)

        service.changeTip(-40)

        assertEquals(0L, service.eip1559Price().maxPriorityFeePerGas)
        assertEquals(ROBINHOOD_MAX_FEE, service.eip1559Price().maxFeePerGas)
    }

    @Test
    fun setGasPrice_robinhoodAfterTip_keepsTypedMaxFee() = runBlocking {
        val service = startedService(Chain.RobinhoodChain)
        service.changeTip(200)

        service.setGasPrice(maxFee = 140, priorityFee = 200)

        assertEquals(140L, service.eip1559Price().maxFeePerGas)
    }

    @Test
    fun setPriorityFee_robinhoodDappPrice_raisesCapOnlyToCoverTip() {
        val service = startedDappService(GasPrice.Eip1559(maxFeePerGas = 25, maxPriorityFeePerGas = 10))

        service.changeTip(40)
        assertEquals(40L, service.eip1559Price().maxFeePerGas)

        service.changeTip(5)
        assertEquals(25L, service.eip1559Price().maxFeePerGas)
    }

    @Test
    fun setRecommended_dappPrice_publishesLoadingUntilHistoryArrives() {
        val service = startedDappService(GasPrice.Eip1559(maxFeePerGas = 25, maxPriorityFeePerGas = 10))
        stubFetches(SingleSubject.create())

        service.setRecommended()

        assertEquals(DataState.Loading, service.stateFlow.value)
    }

    @Test
    fun setPriorityFee_robinhoodTipFarAboveBaseFee_warnsOverpricing() = runBlocking {
        val service = startedService(Chain.RobinhoodChain)

        service.changeTip(ROBINHOOD_MAX_FEE * 11)

        assertEquals(listOf(FeeSettingsWarning.Overpricing), service.stateFlow.value.dataOrNull?.warnings)
    }

    @Test
    fun setPriorityFee_otherChain_keepsMaxFee() = runBlocking {
        val service = startedService(Chain.Ethereum)

        service.changeTip(25)

        assertEquals(25L, service.eip1559Price().maxPriorityFeePerGas)
        assertEquals(RECOMMENDED_MAX_FEE, service.eip1559Price().maxFeePerGas)
    }

    private suspend fun startedService(chain: Chain): Eip1559GasPriceService {
        stubFetches(Single.just(feeHistory))
        val service = Eip1559GasPriceService(gasProvider, Flowable.empty(), chain)
        service.start()
        withTimeout(TIMEOUT_MS) { service.stateFlow.first { it is DataState.Success } }
        return service
    }

    private fun startedDappService(gasPrice: GasPrice.Eip1559) =
        Eip1559GasPriceService(gasProvider, Flowable.empty(), Chain.RobinhoodChain, initialGasPrice = gasPrice)
            .apply { start() }

    private fun Eip1559GasPriceService.changeTip(tip: Long) = setPriorityFee(eip1559Price().maxFeePerGas, tip)

    private fun Eip1559GasPriceService.eip1559Price() =
        stateFlow.value.dataOrNull?.gasPrice as GasPrice.Eip1559

    private fun stubFetches(vararg fetches: Single<FeeHistory>) {
        every { gasProvider.feeHistorySingle(any(), any(), any()) } returnsMany fetches.toList()
    }

    private fun recordStates(): List<DataState<GasPriceInfo>> {
        val states = CopyOnWriteArrayList<DataState<GasPriceInfo>>()
        collectorScope.launch { service.stateFlow.collect { states += it } }
        return states
    }

    private suspend fun awaitSubscribed(fetch: SingleSubject<FeeHistory>) = withTimeout(TIMEOUT_MS) {
        while (!fetch.hasObservers()) delay(POLL_MS)
    }

    private suspend fun awaitState(predicate: (DataState<GasPriceInfo>) -> Boolean) =
        withTimeout(TIMEOUT_MS) { service.stateFlow.first(predicate) }

    private companion object {
        const val TIMEOUT_MS = 5_000L
        const val POLL_MS = 10L
        val feeHistory = FeeHistory(
            baseFeePerGas = listOf(100L),
            gasUsedRatio = listOf(0.5),
            oldestBlock = 1L,
            reward = listOf(listOf(20L))
        )
        // (base 100 + tip 20) with the 125% headroom.
        const val RECOMMENDED_MAX_FEE = 150L
        // Base 100 with the 125% headroom, no tip.
        const val ROBINHOOD_MAX_FEE = 125L
    }
}

package cash.p.terminal.modules.send.bitcoin

import cash.p.terminal.core.IFeeRateProvider
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.providers.FeeRates
import cash.p.terminal.core.providers.FeeSpeed
import cash.p.terminal.core.providers.FeeSpeedRates
import cash.p.terminal.modules.send.SendErrorFetchFeeRateFailed
import cash.p.terminal.modules.send.SendErrorLowFee
import cash.p.terminal.modules.send.SendWarningRiskOfGettingStuck
import io.horizontalsystems.bitcoincore.models.FeeRate
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class SendBitcoinFeeRateServiceTest {

    private val speeds = FeeSpeedRates(fast = FeeRate(1_500), standard = FeeRate(837), slow = FeeRate(375))
    private val feeRateProvider = mockk<IFeeRateProvider> {
        every { feeRateChangeable } returns true
        coEvery { getFeeRates() } returns
            FeeRates(recommended = FeeRate.perVByte(1), minimum = FeeRate(100), speeds = speeds)
    }

    @Test
    fun start_speedsEnabled_selectsStandard() = runTest {
        val state = startedService().stateFlow.value

        assertEquals(FeeSpeed.Standard, state.selectedSpeed)
        assertEquals(speeds.standard, state.feeRate)
        assertNull(state.feeRateCaution)
        assertTrue(state.isRecommended)
    }

    @Test
    fun start_speedsDisabled_startsAtRecommendedWithoutChoice() = runTest {
        val state = startedService(speedsEnabled = false).stateFlow.value

        assertNull(state.speeds)
        assertNull(state.selectedSpeed)
        assertEquals(FeeRate.perVByte(1), state.feeRate)
        assertTrue(state.isRecommended)
    }

    @Test
    fun start_ratesUnavailable_manualRateIsAccepted() = runTest {
        coEvery { feeRateProvider.getFeeRates() } throws IOException()
        val service = service()
        backgroundScope.launch { service.start() }
        runCurrent()

        service.setFeeRate(FeeRate(500))

        assertEquals(FeeRate(500), service.stateFlow.value.feeRate)
        assertTrue(service.stateFlow.value.canBeSend)
        assertNull(service.stateFlow.value.feeRateCaution)
    }

    @Test
    fun start_requestFails_showsErrorUntilRetrySucceeds() = runTest {
        coEvery { feeRateProvider.getFeeRates() } throws IOException() andThenThrows IOException() andThen
            FeeRates(FeeRate.perVByte(1), FeeRate(100), speeds)
        val service = service()
        backgroundScope.launch { service.start() }
        advanceTimeBy(9.seconds)

        assertNull(service.stateFlow.value.feeRate)
        assertEquals(SendErrorFetchFeeRateFailed, service.stateFlow.value.feeRateCaution)

        advanceTimeBy(2.seconds)

        assertEquals(speeds.standard, service.stateFlow.value.feeRate)
        assertNull(service.stateFlow.value.feeRateCaution)
    }

    @Test
    fun setRecommendedAndMin_whileRequestsFail_stopsThem() = runTest {
        coEvery { feeRateProvider.getFeeRates() } throws IOException()
        val service = service(speedsEnabled = false)
        val loading = backgroundScope.launch { service.start() }
        runCurrent()

        service.setRecommendedAndMin(recommended = FeeRate(2_000), minimum = FeeRate(2_000))
        advanceTimeBy(6.seconds)

        assertTrue(loading.isCompleted)
        assertEquals(FeeRate(2_000), service.stateFlow.value.feeRate)
        assertNull(service.stateFlow.value.feeRateCaution)
    }

    @Test
    fun setRecommendedAndMin_rateTypedBefore_isReplaced() = runTest {
        val service = service(speedsEnabled = false)
        service.setFeeRate(FeeRate(1_000))

        service.setRecommendedAndMin(recommended = FeeRate(5_000), minimum = FeeRate(5_000))

        assertEquals(FeeRate(5_000), service.stateFlow.value.feeRate)
        assertNull(service.stateFlow.value.feeRateCaution)
    }

    @Test
    fun reset_beforeRatesArrive_showsNoError() = runTest {
        val service = service()

        service.reset()

        assertNull(service.stateFlow.value.feeRateCaution)
    }

    @Test
    fun setFeeRate_beforeRatesArrive_isKept() = runTest {
        val rates = CompletableDeferred<FeeRates>()
        coEvery { feeRateProvider.getFeeRates() } coAnswers { rates.await() }
        val service = service()
        val loading = launch(start = CoroutineStart.UNDISPATCHED) { service.start() }

        service.setFeeRate(FeeRate(374))
        rates.complete(FeeRates(FeeRate.perVByte(1), FeeRate(100), speeds))
        loading.join()

        assertEquals(FeeRate(374), service.stateFlow.value.feeRate)
        assertNull(service.stateFlow.value.selectedSpeed)
        assertEquals(SendWarningRiskOfGettingStuck, service.stateFlow.value.feeRateCaution)
    }

    @Test
    fun setFeeRate_afterSpeed_dropsSelectionUntilReset() = runTest {
        val service = startedService()

        service.setSpeed(FeeSpeed.Fast)
        assertEquals(speeds.fast, service.stateFlow.value.feeRate)
        service.setFeeRate(speeds.fast)
        assertNull(service.stateFlow.value.selectedSpeed)
        service.reset()

        assertEquals(FeeSpeed.Standard, service.stateFlow.value.selectedSpeed)
        assertEquals(speeds.standard, service.stateFlow.value.feeRate)
    }

    @Test
    fun setFeeRate_belowSlowThenMinimum_warnsOfStuckThenOfLowFee() = runTest {
        val service = startedService()

        service.setFeeRate(speeds.slow)
        assertNull(service.stateFlow.value.feeRateCaution)
        service.setFeeRate(FeeRate(374))
        assertEquals(SendWarningRiskOfGettingStuck, service.stateFlow.value.feeRateCaution)
        service.setFeeRate(FeeRate(99))
        assertEquals(SendErrorLowFee, service.stateFlow.value.feeRateCaution)
    }

    private suspend fun startedService(speedsEnabled: Boolean = true) =
        service(speedsEnabled).also { it.start() }

    private fun service(speedsEnabled: Boolean = true) = SendBitcoinFeeRateService(
        feeRateProvider,
        UnconfinedTestDispatcher().let { TestDispatcherProvider(it, TestScope(it)) },
        speedsEnabled,
    )
}

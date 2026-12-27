package cash.p.terminal.modules.multiswap

import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
class SwapViewModelFixedRateTest : SwapViewModelTestFixture() {

    private val available = FixedRateOffer.Available(BigDecimal("1.8"))

    @Test
    fun fixedRateRow_noOffer_shownWithSwitchDisabled() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(FixedRateRowState(checked = false, FixedRateOffer.None), viewModel.uiState.fixedRateRow)
        assertFalse(viewModel.uiState.fixedRateRow.switchEnabled)
    }

    @Test
    fun fixedRateRow_offerUnavailable_shownWithSwitchDisabled() = runTest(dispatcher) {
        val viewModel = createViewModel()

        offer(FixedRateOffer.NotForPair)

        assertEquals(FixedRateRowState(checked = false, FixedRateOffer.NotForPair), viewModel.uiState.fixedRateRow)
        assertFalse(viewModel.uiState.fixedRateRow.switchEnabled)
    }

    @Test
    fun fixedRateRow_enabledWithoutOffer_shownCheckedAndSwitchable() = runTest(dispatcher) {
        val viewModel = createViewModel()

        quoteStateFlow.value = quoteStateFlow.value.copy(fixedRateEnabled = true)
        advanceUntilIdle()

        val row = viewModel.uiState.fixedRateRow
        assertTrue(row.checked)
        assertTrue(row.switchEnabled)
    }

    @Test
    fun onSwitch_on_opensSheetWithoutEnabling() = runTest(dispatcher) {
        val viewModel = createViewModel()
        quoteShown()

        viewModel.fixedRate.onSwitch(true)
        advanceUntilIdle()

        assertEquals(FixedRateSheetState("ChangeNow", BigDecimal("1.8")), viewModel.uiState.fixedRateSheet)
        verify(exactly = 0) { quoteService.setFixedRateEnabled(any()) }
    }

    @Test
    fun onAccepted_sheetOpen_enablesAndCloses() = runTest(dispatcher) {
        val viewModel = createViewModel()
        quoteShown()
        viewModel.fixedRate.onSwitch(true)

        viewModel.fixedRate.onAccepted()
        advanceUntilIdle()

        assertNull(viewModel.uiState.fixedRateSheet)
        verify(exactly = 1) { quoteService.setFixedRateEnabled(true) }
    }

    @Test
    fun onAccepted_sheetNotOpen_doesNotEnable() = runTest(dispatcher) {
        val viewModel = createViewModel()
        quoteShown()

        viewModel.fixedRate.onAccepted()

        verify(exactly = 0) { quoteService.setFixedRateEnabled(any()) }
    }

    @Test
    fun onSwitch_off_disablesAtOnce() = runTest(dispatcher) {
        val viewModel = createViewModel()

        viewModel.fixedRate.onSwitch(false)

        verify(exactly = 1) { quoteService.setFixedRateEnabled(false) }
    }

    @Test
    fun fixedRateSheet_offerDisappears_closesAndStaysClosed() = runTest(dispatcher) {
        val viewModel = createViewModel()
        quoteShown()
        viewModel.fixedRate.onSwitch(true)

        offer(FixedRateOffer.Checking)
        assertNull(viewModel.uiState.fixedRateSheet)

        offer(available)
        assertNull(viewModel.uiState.fixedRateSheet)
    }

    @Test
    fun roundedRateDifference_variousValues_keepsTwoSignificantDecimals() {
        assertEquals(BigDecimal("1.8"), roundedRateDifference(BigDecimal("1.83754")))
        assertEquals(BigDecimal("0.06"), roundedRateDifference(BigDecimal("0.0612")))
        assertNull(roundedRateDifference(BigDecimal("0.004")))
        assertNull(roundedRateDifference(BigDecimal("-0.5")))
    }

    private fun TestScope.offer(offer: FixedRateOffer) {
        fixedRateOfferFlow.value = offer
        advanceUntilIdle()
    }

    private fun TestScope.quoteShown() {
        val provider = mockk<IMultiSwapProvider>(relaxed = true) { every { title } returns "ChangeNow" }
        quoteStateFlow.value = quoteStateFlow.value.copy(quote = quoteFrom(provider))
        advanceUntilIdle()
        offer(available)
    }
}

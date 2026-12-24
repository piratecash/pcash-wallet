package cash.p.terminal.featureStacking.ui.staking

import cash.p.terminal.wallet.StackingType
import org.junit.Assert.assertEquals
import org.junit.Test

class StackingViewModelTest {

    @Test
    fun init_cosantaRequested_firstStateSelectsCosanta() {
        assertEquals(StackingType.COSANTA, StackingViewModel(StackingType.COSANTA).selectedType())
    }

    @Test
    fun init_wdashRequested_firstStateSelectsWdash() {
        assertEquals(StackingType.WDASH, StackingViewModel(StackingType.WDASH).selectedType())
    }

    @Test
    fun init_noTypeRequested_firstStateSelectsPirateCash() {
        assertEquals(StackingType.PCASH, StackingViewModel(null).selectedType())
    }

    private fun StackingViewModel.selectedType() = uiState.value.tabs.single { it.selected }.item
}

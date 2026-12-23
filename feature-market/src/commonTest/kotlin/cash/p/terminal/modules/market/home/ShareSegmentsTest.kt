package cash.p.terminal.modules.market.home

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareSegmentsTest {

    @Test
    fun shareSegments_hiddenFirstRow_keepsRowNumbersAndLeavesItsPartEmpty() {
        assertEquals(
            listOf(ShareSegment(1, 30f), ShareSegment(2, 10f), ShareSegment(null, 60f)),
            shareSegments(listOf(null, 30f, 10f)),
        )
    }

    @Test
    fun shareSegments_zeroShare_takesNoPlaceButKeepsItsNumber() {
        assertEquals(listOf(ShareSegment(1, 100f)), shareSegments(listOf(0f, 100f)))
    }

    @Test
    fun shareSegments_roundedWhole_hasNoEmptyPart() {
        assertEquals(listOf(ShareSegment(0, 66.6f), ShareSegment(1, 33.3f)), shareSegments(listOf(66.6f, 33.3f)))
    }

    @Test
    fun shareSegments_everythingHidden_isAnEmptyBar() {
        assertEquals(listOf(ShareSegment(null, 100f)), shareSegments(listOf(null, null)))
    }
}

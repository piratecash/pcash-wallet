package cash.p.terminal.modules.emergencytransfer.ui

import cash.p.terminal.modules.emergencytransfer.SkipReason
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

class EmergencyTransferComponentsTest {
    @Test
    fun reasonTexts_everySkipReason_hasText() {
        assertEquals(SkipReason.entries.toSet(), REASON_TEXTS.keys)
    }

    @Test
    fun wholeMinutesUp_partOfAMinuteLeft_roundsUp() {
        assertEquals(listOf(1L, 2L, 3L), listOf(1, 120, 121).map { it.seconds.wholeMinutesUp() })
    }
}

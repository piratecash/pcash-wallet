package cash.p.terminal.core.crash

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CrashReportersTest {

    @Test
    fun report_oneServiceFails_othersStillReceiveTheError() {
        val healthy = RecordingReporter()
        val error: Throwable = IllegalStateException("boom")

        CrashReporters(listOf(FailingReporter, healthy)).report(error, "while syncing")

        assertEquals(listOf(error to "while syncing"), healthy.reports)
    }

    @Test
    fun setEnabled_oneServiceFails_othersFollowTheChoice() {
        val healthy = RecordingReporter()

        CrashReporters(listOf(FailingReporter, healthy)).setEnabled(true)

        assertEquals(listOf(true), healthy.states)
    }

    @Test
    fun isAvailable_noServices_isFalse() {
        assertFalse(CrashReporters(emptyList()).isAvailable)
        assertTrue(CrashReporters(listOf(RecordingReporter())).isAvailable)
    }

    private object FailingReporter : CrashReporter {
        override fun setEnabled(enabled: Boolean) = throw UnsatisfiedLinkError("no native part")
        override fun report(error: Throwable, message: String) = error("not started")
    }
}

internal class RecordingReporter : CrashReporter {
    val states = mutableListOf<Boolean>()
    val reports = mutableListOf<Pair<Throwable, String>>()

    override fun setEnabled(enabled: Boolean) {
        states += enabled
    }

    override fun report(error: Throwable, message: String) {
        reports += error to message
    }
}

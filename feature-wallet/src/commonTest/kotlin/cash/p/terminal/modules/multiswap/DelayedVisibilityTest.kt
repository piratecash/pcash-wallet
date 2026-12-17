package cash.p.terminal.modules.multiswap

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DelayedVisibilityTest {
    private val active = MutableStateFlow(false)

    @Test
    fun delayedVisibility_shortActivity_neverShown() = runTest {
        val shown = record()

        active.value = true
        advanceTimeBy(499)
        active.value = false
        advanceUntilIdle()

        assertEquals(emptyList<Boolean>(), shown)
    }

    @Test
    fun delayedVisibility_longActivity_shownAfterDelayAndKeptForMinimum() = runTest {
        val shown = record()

        active.value = true
        advanceTimeBy(499)
        assertEquals(emptyList<Boolean>(), shown)
        advanceTimeBy(2)
        assertEquals(listOf(true), shown)

        active.value = false
        advanceTimeBy(498)
        assertEquals(listOf(true), shown)
        advanceTimeBy(2)
        assertEquals(listOf(true, false), shown)
    }

    @Test
    fun delayedVisibility_endsLongAfterShown_hidesAtOnce() = runTest {
        val shown = record()

        active.value = true
        advanceTimeBy(2_000)
        active.value = false
        advanceTimeBy(1)

        assertEquals(listOf(true, false), shown)
    }

    @Test
    fun delayedVisibility_restartsWhileKept_staysShown() = runTest {
        val shown = record()
        active.value = true
        advanceTimeBy(501)

        active.value = false
        advanceTimeBy(100)
        active.value = true
        advanceTimeBy(2_000)

        assertEquals(listOf(true), shown)
    }

    private fun TestScope.record(): List<Boolean> {
        val values = mutableListOf<Boolean>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            active.delayedVisibility(showAfterMs = 500, minVisibleMs = 500).toList(values)
        }
        return values
    }
}

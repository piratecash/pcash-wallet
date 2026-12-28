package cash.p.terminal.detekt

import io.gitlab.arturbosch.detekt.test.lint
import org.junit.Assert.assertEquals
import org.junit.Test

class RealTimeWaitInTestTest {
    private val rule = RealTimeWaitInTest()

    @Test
    fun lint_threadSleep_reported() {
        val code = """
            fun f() {
                Thread.sleep(100)
                while (!done()) Thread.sleep(10)
            }
        """.trimIndent()
        assertEquals(2, rule.lint(code).size)
    }

    @Test
    fun lint_delayPollingCondition_reported() {
        val code = """
            suspend fun f() {
                withTimeout(5_000) { while (hash !in node.calls) delay(10) }
                do { delay(10) } while (!done())
            }
        """.trimIndent()
        assertEquals(2, rule.lint(code).size)
    }

    @Test
    fun lint_mockkTimeout_reported() {
        val code = """
            fun f() {
                verify(timeout = 5_000) { kit.stop() }
                coVerify(timeout = 5_000, exactly = 1) { kit.start() }
            }
        """.trimIndent()
        assertEquals(2, rule.lint(code).size)
    }

    @Test
    fun lint_virtualTimeAndProducers_notReported() {
        val code = """
            fun f() = runTest {
                delay(1_000)
                launch { while (true) { emit(1); delay(100) } }
                repeat(3) { delay(10) }
                withTimeout(5_000) { ready.await() }
                verify(exactly = 1) { kit.stop() }
                clock.sleep(10)
                advanceUntilIdle()
            }
        """.trimIndent()
        assertEquals(0, rule.lint(code).size)
    }
}

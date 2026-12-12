package cash.p.terminal.detekt

import io.gitlab.arturbosch.detekt.test.lint
import org.junit.Assert.assertEquals
import org.junit.Test

class ExceptionClassNameShownTest {
    private val rule = ExceptionClassNameShown()

    @Test
    fun lint_catchParameterClassName_reported() {
        val code = """
            fun f() {
                try { risky() } catch (t: Throwable) { hud.showError(t.javaClass.simpleName) }
                try { risky() } catch (e: SwapDepositTooSmall) { hud.showError(e.javaClass.simpleName) }
            }
        """.trimIndent()
        assertEquals(2, rule.lint(code).size)
    }

    @Test
    fun lint_throwableFunctionParameterClassName_reported() {
        val code = """
            fun caution(error: Throwable) = PlainString(error.javaClass.simpleName)
            fun other(e: IllegalStateException) = e::class.java.simpleName
        """.trimIndent()
        assertEquals(2, rule.lint(code).size)
    }

    @Test
    fun lint_classNameBehindMessage_reported() {
        val code = """
            fun f(x: Any) {
                show(x.message ?: x::class.simpleName.orEmpty())
                show(x.message?.takeIf { it.isNotBlank() } ?: x.javaClass.simpleName)
            }
            val g: (Throwable) -> String = { e -> e.message ?: e::class.java.simpleName }
        """.trimIndent()
        assertEquals(3, rule.lint(code).size)
    }

    @Test
    fun lint_classNameInLogTemplate_notReported() {
        val code = """
            fun f(error: Throwable) {
                logger.w { "failed: ${'$'}{error.javaClass.simpleName} ${'$'}{error.message ?: error::class.simpleName}" }
            }
        """.trimIndent()
        assertEquals(0, rule.lint(code).size)
    }

    @Test
    fun lint_nonExceptionClassName_notReported() {
        val code = """
            fun f(page: Page, warning: Warning) = page.javaClass.simpleName + warning::class.simpleName
            val tag = Foo::class.java.simpleName
        """.trimIndent()
        assertEquals(0, rule.lint(code).size)
    }
}

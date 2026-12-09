package cash.p.terminal.detekt

import io.gitlab.arturbosch.detekt.test.lint
import org.junit.Assert.assertEquals
import org.junit.Test

class DirectModalBottomSheetTest {
    private val rule = DirectModalBottomSheet()

    @Test
    fun lint_directSheetCalls_reported() {
        val code = """
            @Composable
            fun F() {
                ModalBottomSheet(onDismissRequest = {}) {}
                androidx.compose.material.ModalBottomSheetLayout(sheetContent = {}) {}
            }
        """.trimIndent()
        assertEquals(2, rule.lint(code).size)
    }

    @Test
    fun lint_adaptersAndState_notReported() {
        val code = """
            @Composable
            fun F() {
                val state = rememberModalBottomSheetState()
                TransparentModalBottomSheet(onDismissRequest = {}, sheetState = state) {}
                AppModalBottomSheetLayout(sheetState = state, sheetContent = {}) {}
            }
        """.trimIndent()
        assertEquals(0, rule.lint(code).size)
    }
}

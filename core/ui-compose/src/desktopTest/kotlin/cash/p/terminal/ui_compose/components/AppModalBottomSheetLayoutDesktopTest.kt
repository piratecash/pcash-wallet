package cash.p.terminal.ui_compose.components

import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.ModalBottomSheetState
import androidx.compose.material.ModalBottomSheetValue
import androidx.compose.material.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import kotlinx.coroutines.launch
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class AppModalBottomSheetLayoutDesktopTest {

    @OptIn(ExperimentalMaterialApi::class)
    @Composable
    private fun M2Sheet(state: ModalBottomSheetState) {
        AppModalBottomSheetLayout(sheetState = state, sheetContent = { Text("M2 body") }) { Text("M2 page") }
    }

    @OptIn(ExperimentalMaterialApi::class)
    @Test
    fun m2Adapter_showEscShow_followsTheState() = runComposeUiTest {
        val host = WindowHost()
        lateinit var state: ModalBottomSheetState
        lateinit var show: () -> Unit
        setWindowContent(host) {
            state = rememberModalBottomSheetState(ModalBottomSheetValue.Hidden)
            val scope = rememberCoroutineScope()
            show = { scope.launch { state.show() } }
            M2Sheet(state)
        }
        onNodeWithText("M2 body").assertDoesNotExist()

        runOnIdle { show() }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("M2 body").fetchSemanticsNodes().isNotEmpty() }

        esc(host)
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("M2 body").fetchSemanticsNodes().isEmpty() }

        runOnIdle { show() }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("M2 body").fetchSemanticsNodes().isNotEmpty() }
    }

    @OptIn(ExperimentalMaterialApi::class)
    @Test
    fun m2Adapter_restoredVisibleStateShownAgain_staysShown() = runComposeUiTest {
        val host = WindowHost()
        lateinit var show: () -> Unit
        setWindowContent(host) {
            val state = rememberModalBottomSheetState(ModalBottomSheetValue.Expanded)
            val scope = rememberCoroutineScope()
            show = { scope.launch { state.show() } }
            M2Sheet(state)
        }
        onNodeWithText("M2 body").assertExists()

        runOnIdle { show() }
        waitForIdle()
        onNodeWithText("M2 body").assertExists()
    }

    @OptIn(ExperimentalMaterialApi::class)
    @Test
    fun m2Adapter_outsideClickThenHide_eachClosesIt() = runComposeUiTest {
        lateinit var show: () -> Unit
        lateinit var hide: () -> Unit
        setWindowContent(WindowHost()) {
            val state = rememberModalBottomSheetState(ModalBottomSheetValue.Hidden)
            val scope = rememberCoroutineScope()
            show = { scope.launch { state.show() } }
            hide = { scope.launch { state.hide() } }
            M2Sheet(state)
        }

        runOnIdle { show() }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("M2 body").fetchSemanticsNodes().isNotEmpty() }
        clickOutside()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("M2 body").fetchSemanticsNodes().isEmpty() }

        runOnIdle { show() }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("M2 body").fetchSemanticsNodes().isNotEmpty() }
        runOnIdle { hide() }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("M2 body").fetchSemanticsNodes().isEmpty() }
    }
}

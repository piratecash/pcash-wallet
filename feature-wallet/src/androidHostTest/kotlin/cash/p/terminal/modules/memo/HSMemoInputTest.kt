package cash.p.terminal.modules.memo
import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import cash.p.terminal.modules.address.MemoPrefill
import cash.p.terminal.modules.address.MemoUnique
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HSMemoInputTest {
    @get:Rule val composeTestRule = createComposeRule()
    @Test fun externalMemo_eventsApplyAcknowledgeAndDoNotReplay() {
        val values = mutableListOf<String>(); val handledIds = mutableListOf<Long>()
        val stateRestorationTester = StateRestorationTester(composeTestRule)
        var event by mutableStateOf<MemoUnique?>(null); var memo by mutableStateOf("")
        stateRestorationTester.setContent {
            ComposeAppTheme {
                var navigationEvent by remember { mutableStateOf<MemoUnique?>(MemoUnique("memo", 1, true)) }
                HSMemoInput(
                    maxLength = 4,
                    initial = memo,
                    memoPrefill = MemoPrefill(event ?: navigationEvent) { id ->
                        handledIds += id
                        if (event?.id == id) event = null else navigationEvent = null
                    },
                    onValueChange = { memo = it; values += it },
                )
            }
        }
        composeTestRule.onNode(hasSetTextAction()).assertTextEquals("memo")
        assertEquals(listOf("memo"), values); assertEquals(listOf(1L), handledIds)
        composeTestRule.runOnIdle { event = MemoUnique("too long", 2) }
        composeTestRule.onNode(hasSetTextAction()).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(""))
        )
        assertEquals(listOf("memo", ""), values)
        assertEquals(listOf(1L, 2L), handledIds)
        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("user")
        composeTestRule.runOnIdle { memo = "" }; stateRestorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.onNode(hasSetTextAction()).assertTextEquals("user"); assertEquals("user", memo)
        assertEquals(listOf("memo", "", "user", "user"), values)
    }
    @Test fun navigationMemo_explicitlyInitializedEmpty_doesNotReplay() {
        val values = mutableListOf<String>(); val handledIds = mutableListOf<Long>()
        var visible by mutableStateOf(true)
        val stateRestorationTester = StateRestorationTester(composeTestRule)
        stateRestorationTester.setContent {
            ComposeAppTheme {
                var event by remember { mutableStateOf<MemoUnique?>(MemoUnique("stale", 1, true)) }
                HSMemoInput(
                    maxLength = 20,
                    memoPrefill = MemoPrefill(event) { handledIds += it; event = null },
                    onValueChange = values::add,
                    visible = visible,
                )
            }
        }
        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("")
        composeTestRule.runOnIdle { visible = false }; stateRestorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.runOnIdle { visible = true }
        composeTestRule.onNode(hasSetTextAction()).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(""))
        )
        assertEquals(listOf("stale", "", ""), values); assertEquals(listOf(1L, 1L), handledIds)
    }
    @Test fun externalMemo_overByteLimit_keepsPrefillReadOnlyWithError() {
        val values = mutableListOf<String>()
        var event by mutableStateOf<MemoUnique?>(MemoUnique("long memo", 1))
        setMemoInput(maxBytes = 4, memoPrefill = { MemoPrefill(event) { event = null } }, onValueChange = values::add)

        composeTestRule.onNodeWithText("long memo").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Memo is too long: 9 of 4 bytes").assertExists()
        assertEquals(listOf("long memo"), values)
    }
    @Test fun externalMemo_multiByteOverByteLimit_keepsPrefillWithError() {
        val values = mutableListOf<String>()
        var event by mutableStateOf<MemoUnique?>(MemoUnique("🙂🙂🙂", 1))
        setMemoInput(maxBytes = 9, memoPrefill = { MemoPrefill(event) { event = null } }, onValueChange = values::add)

        composeTestRule.onNodeWithText("🙂🙂🙂").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Memo is too long: 12 of 9 bytes").assertExists()
        assertEquals(listOf("🙂🙂🙂"), values)
    }
    @Test fun externalMemo_blankOverByteLimit_showsNoError() {
        var event by mutableStateOf<MemoUnique?>(MemoUnique(" ".repeat(5), 1))
        setMemoInput(maxBytes = 4, memoPrefill = { MemoPrefill(event) { event = null } }, onValueChange = {})

        composeTestRule.onNode(hasSetTextAction()).assertIsEnabled()
        composeTestRule.onNodeWithText("Memo is too long", substring = true).assertDoesNotExist()
    }
    @Test fun typing_multiByteOverByteLimit_isRejectedWhileSameLengthAsciiIsAccepted() {
        val values = mutableListOf<String>()
        setMemoInput(maxBytes = 5, memoPrefill = { MemoPrefill(null) {} }, onValueChange = values::add)
        val input = composeTestRule.onNode(hasSetTextAction())

        input.performTextReplacement("жжж")
        input.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        input.performTextReplacement("🙂🙂")
        input.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        input.performTextReplacement("abcd")

        input.assertTextEquals("abcd")
        assertEquals(listOf("abcd"), values)
    }
    @Test fun externalMemo_hiddenFieldThatReports_isReportedAndAcknowledged() {
        val values = mutableListOf<String>()
        var event by mutableStateOf<MemoUnique?>(MemoUnique("memo", 1))
        composeTestRule.setContent {
            HSMemoInput(
                maxLength = 20,
                memoPrefill = MemoPrefill(event) { event = null },
                onValueChange = values::add,
                visible = false,
                reportWhenHidden = true,
            )
        }

        composeTestRule.runOnIdle {
            assertEquals(listOf("memo"), values)
            assertEquals(null, event)
        }
    }
    @Test fun typedMemo_hiddenFieldThatReportsRestored_isReportedAgain() {
        val values = mutableListOf<String>()
        var visible by mutableStateOf(true)
        val stateRestorationTester = StateRestorationTester(composeTestRule)
        stateRestorationTester.setContent {
            ComposeAppTheme {
                HSMemoInput(
                    maxLength = 20,
                    memoPrefill = MemoPrefill(null) {},
                    onValueChange = values::add,
                    visible = visible,
                    reportWhenHidden = true,
                )
            }
        }
        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("typed")
        composeTestRule.runOnIdle { visible = false }
        composeTestRule.runOnIdle { values.clear() }

        stateRestorationTester.emulateSavedInstanceStateRestore()

        composeTestRule.runOnIdle { assertEquals(listOf("typed"), values) }
    }
    @Test fun memo_rejectedWithAnError_showsItAndCanBeRemoved() {
        val values = mutableListOf<String>()
        composeTestRule.setContent {
            ComposeAppTheme {
                HSMemoInput(
                    maxLength = 20,
                    memoPrefill = MemoPrefill(null) {},
                    initial = "memo",
                    onValueChange = values::add,
                    error = "No memo here",
                )
            }
        }

        composeTestRule.onNodeWithText("No memo here").assertExists()
        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("")

        assertEquals("", values.last())
    }
    private fun setMemoInput(
        maxBytes: Int,
        memoPrefill: @Composable () -> MemoPrefill,
        onValueChange: (String) -> Unit,
    ) {
        composeTestRule.setContent {
            ComposeAppTheme {
                HSMemoInput(
                    maxLength = maxBytes,
                    memoPrefill = memoPrefill(),
                    onValueChange = onValueChange,
                    maxBytes = maxBytes,
                )
            }
        }
    }
}

package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextRange
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class SearchFieldDesktopTest {

    @Test
    fun searchField_typedThenCleared_reportsBothAndShowsThePlaceholderOnlyWhileEmpty() = runComposeUiTest {
        val reported = mutableListOf<String>()
        setContent { ComposeAppTheme { SearchField(query = "", onQueryChange = { reported += it }) } }
        onNodeWithText("Search").assertExists()

        onNode(hasSetTextAction()).performTextInput("btc")
        onNodeWithText("Search").assertDoesNotExist()
        onNodeWithContentDescription("Clear search").performClick()
        waitForIdle()

        assertEquals(listOf("btc", ""), reported)
        onNodeWithContentDescription("Clear search").assertDoesNotExist()
        onNodeWithText("Search").assertExists()
    }

    @Test
    fun searchField_withOnClose_clearsTextFirstThenCloses() = runComposeUiTest {
        val reported = mutableListOf<String>()
        var closed = 0
        setContent {
            ComposeAppTheme { SearchField(query = "", onQueryChange = { reported += it }, onClose = { closed++ }) }
        }
        onNode(hasSetTextAction()).performTextInput("btc")

        onNodeWithContentDescription("Clear search").performClick()
        waitForIdle()
        assertEquals(listOf("btc", ""), reported)
        assertEquals(0, closed)

        onNodeWithContentDescription("Close").performClick()
        assertEquals(1, closed)
    }

    @Test
    fun searchField_empty_editableNodeCarriesTheHint() = runComposeUiTest {
        setContent { ComposeAppTheme { SearchField(query = "", onQueryChange = {}) } }

        onNode(hasSetTextAction() and hasText("Search")).assertExists()
    }

    @Test
    fun searchField_lateQueryEcho_keepsTheTypedText() = runComposeUiTest {
        var query by mutableStateOf("")
        setContent { ComposeAppTheme { SearchField(query = query, onQueryChange = {}) } }

        onNode(hasSetTextAction()).performTextInput("pira")
        query = "p"
        waitForIdle()

        onNode(hasSetTextAction()).assertTextEquals("pira")
    }

    @Test
    fun searchField_ownerQueryLagsWhileTypingLetterByLetter_keepsAndReportsTheWholeText() = runComposeUiTest {
        var query by mutableStateOf("")
        val reported = mutableListOf<String>()
        setContent { ComposeAppTheme { SearchField(query = query, onQueryChange = { reported += it }) } }

        "pirate".forEach { letter ->
            onNode(hasSetTextAction()).performTextInput(letter.toString())
            query = reported.firstOrNull().orEmpty()
        }
        waitForIdle()

        onNode(hasSetTextAction()).assertTextEquals("pirate")
        assertEquals("pirate", reported.last())
    }

    @Test
    fun searchField_newResetKey_takesTheQuery() = runComposeUiTest {
        var query by mutableStateOf("")
        var resetKey by mutableIntStateOf(0)
        setContent { ComposeAppTheme { SearchField(query = query, onQueryChange = {}, resetKey = resetKey) } }
        onNode(hasSetTextAction()).performTextInput("pira")

        query = "eth"
        resetKey = 1
        waitForIdle()

        onNode(hasSetTextAction()).assertTextEquals("eth")
    }

    @Test
    fun searchField_caretMoved_reportsNothing() = runComposeUiTest {
        val reported = mutableListOf<String>()
        setContent { ComposeAppTheme { SearchField(query = "", onQueryChange = { reported += it }) } }
        onNode(hasSetTextAction()).performTextInput("0x77")

        onNode(hasSetTextAction()).performTextInputSelection(TextRange(0))
        waitForIdle()

        assertEquals(listOf("0x77"), reported)
    }

    @Test
    fun searchField_pageReturnsAfterTheOwnerClearedTheQuery_showsTheOwnerQuery() = runComposeUiTest {
        var query by mutableStateOf("")
        var isPageShown by mutableStateOf(true)
        setContent {
            ComposeAppTheme {
                val pages = rememberSaveableStateHolder()
                if (isPageShown) pages.SaveableStateProvider("page") { SearchField(query, { query = it }) }
            }
        }
        onNode(hasSetTextAction()).performTextInput("0x77")
        waitForIdle()

        isPageShown = false
        waitForIdle()
        query = ""
        isPageShown = true
        waitForIdle()

        onNode(hasSetTextAction()).assertTextEquals("Search", "")
    }

    @Test
    fun searchField_reenteredWhileTheOwnerQueryLagsBehindTyping_keepsTheTypedText() = runComposeUiTest {
        var isFieldShown by mutableStateOf(true)
        setContent {
            ComposeAppTheme {
                val slots = rememberSaveableStateHolder()
                if (isFieldShown) slots.SaveableStateProvider("header") { SearchField(query = "b", onQueryChange = {}) }
            }
        }
        onNode(hasSetTextAction()).performTextInput("n")

        isFieldShown = false
        waitForIdle()
        isFieldShown = true
        waitForIdle()

        onNode(hasSetTextAction()).assertTextEquals("bn")
    }

    @Test
    fun searchBarRow_overScrolledContent_coversItWithTheScreenBackground() = runComposeUiTest {
        var background = Color.Unspecified
        setContent {
            ComposeAppTheme {
                background = ComposeAppTheme.colors.backgroundBase
                Box(Modifier.background(ComposeAppTheme.colors.statusWarning)) {
                    SearchBarRow(query = "", onQueryChange = {}, onBack = {}, windowInsets = WindowInsets(0))
                }
            }
        }

        assertEquals(background, onRoot().captureToImage().toPixelMap()[0, 0])
    }
}

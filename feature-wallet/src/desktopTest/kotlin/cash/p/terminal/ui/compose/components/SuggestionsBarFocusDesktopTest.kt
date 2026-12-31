package cash.p.terminal.ui.compose.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import cash.p.terminal.modules.multiswap.SwapSuggestionsBar
import cash.p.terminal.modules.restoreaccount.restoremnemonic.RestoreMnemonicModule
import cash.p.terminal.modules.restoreaccount.restoremnemonic.SuggestionsBar
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SuggestionsBarFocusDesktopTest {

    @Test
    fun swapSuggestionsBar_mouseClickOnPercent_selectsPercentAndKeepsFieldFocus() = runDesktopComposeUiTest {
        var selected: Int? = null
        setFocusGatedContent {
            SwapSuggestionsBar(
                percentagesEnabled = true,
                hasBalance = true,
                deleteEnabled = false,
                onSelect = { selected = it },
                onDelete = {},
            )
        }

        onNodeWithText("50%").performMouseInput { click() }

        assertEquals(50, selected)
        onNodeWithTag(FIELD).assertIsFocused()
    }

    @Test
    fun swapSuggestionsBar_mouseClickOnDelete_deletesAndKeepsFieldFocus() = runDesktopComposeUiTest {
        var deleted = false
        setFocusGatedContent {
            SwapSuggestionsBar(
                percentagesEnabled = false,
                hasBalance = true,
                deleteEnabled = true,
                onSelect = {},
                onDelete = { deleted = true },
            )
        }

        onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).performMouseInput { click() }

        assertTrue(deleted)
        onNodeWithTag(FIELD).assertIsFocused()
    }

    @Test
    fun swapSuggestionsBar_mouseClickBetweenButtons_doesNotReachContentBehind() = runDesktopComposeUiTest {
        var clickedBehind = false
        setContent {
            ComposeAppTheme {
                Box {
                    Box(Modifier.matchParentSize().clickable { clickedBehind = true })
                    Box(Modifier.testTag(BAR)) {
                        SwapSuggestionsBar(
                            percentagesEnabled = true,
                            hasBalance = true,
                            deleteEnabled = true,
                            onSelect = {},
                            onDelete = {},
                        )
                    }
                }
            }
        }

        val gapStart = onNodeWithText("25%").fetchSemanticsNode().boundsInRoot.right
        val gapEnd = onNodeWithText("50%").fetchSemanticsNode().boundsInRoot.left
        onNodeWithTag(BAR).performMouseInput { click(Offset((gapStart + gapEnd) / 2, centerY)) }

        assertFalse(clickedBehind)
    }

    @Test
    fun wordSuggestionsBar_mouseClickOnWord_selectsWordAndKeepsFieldFocus() = runDesktopComposeUiTest {
        var picked: String? = null
        val wordItem = RestoreMnemonicModule.WordItem("oce", 0..2)
        setFocusGatedContent {
            SuggestionsBar(
                wordSuggestions = RestoreMnemonicModule.WordSuggestions(wordItem, listOf("ocean")),
                onClick = { _, suggestion -> picked = suggestion },
            )
        }

        onNodeWithText("ocean").performMouseInput { click() }

        assertEquals("ocean", picked)
        onNodeWithTag(FIELD).assertIsFocused()
    }

    /** The bar is composed only while the field is focused, as on the swap and restore screens. */
    private fun ComposeUiTest.setFocusGatedContent(bar: @Composable () -> Unit) {
        setContent {
            ComposeAppTheme {
                var focused by remember { mutableStateOf(false) }
                Column {
                    BasicTextField(
                        value = "",
                        onValueChange = {},
                        modifier = Modifier.testTag(FIELD).onFocusChanged { focused = it.isFocused },
                    )
                    if (focused) bar()
                }
            }
        }
        onNodeWithTag(FIELD).requestFocus()
        waitForIdle()
    }

    private companion object {
        const val FIELD = "field"
        const val BAR = "bar"
    }
}

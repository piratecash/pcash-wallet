package cash.p.terminal.shared.desktop.lock

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import cash.p.terminal.shared.TestWindowHost
import cash.p.terminal.ui_compose.components.LocalInWindow
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class ConfirmPasswordContentDesktopTest {

    private val systemLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun tearDown() = Locale.setDefault(systemLocale)

    private fun ComposeUiTest.setWindowContent(onConfirmClick: () -> Unit = {}, onBack: () -> Unit = {}) = setContent {
        TestWindowHost {
            ComposeAppTheme {
                CompositionLocalProvider(LocalInWindow provides true) {
                    ConfirmPasswordContent(
                        uiState = PasswordCheckUiState(password = "secret"),
                        onPasswordChange = {},
                        onConfirmClick = onConfirmClick,
                        onBack = onBack,
                    )
                }
            }
        }
    }

    @Test
    fun confirmPasswordContent_cancelInAWindow_goesBackOnce() = runDesktopComposeUiTest {
        var backs = 0
        setWindowContent(onBack = { backs++ })

        onNodeWithText("Cancel").performClick()

        assertEquals(1, backs)
    }

    @Test
    fun confirmPasswordContent_enterInTheFocusedFieldInAWindow_confirms() = runDesktopComposeUiTest {
        var confirms = 0
        setWindowContent(onConfirmClick = { confirms++ })
        val field = onNode(hasSetTextAction())
        field.assertIsFocused()

        field.performKeyInput { pressKey(Key.Enter) }

        assertEquals(1, confirms)
    }
}

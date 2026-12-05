package cash.p.terminal.modules.calculator.lockscreen

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.coordinatorlayout.widget.CoordinatorLayout
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "en-w411dp-h891dp")
class CalculatorLockScreenHapticTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val events = mutableListOf<String>()

    private val recordingHaptic = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            events += if (hapticFeedbackType == HapticFeedbackType.VirtualKey) "haptic" else "other haptic"
        }
    }

    private val actions = CalculatorLockScreenActions(
        onDigit = { events += "digit:$it" },
        onOperator = { events += "op:$it" },
        onDecimal = {},
        onParen = {},
        onToggleSign = {},
        onDelete = {},
        onClear = {},
        onEquals = {},
    )

    // Same host as MainActivity: a CoordinatorLayout parent makes Compose delay the press state.
    @Before
    fun setUp() {
        composeTestRule.activityRule.scenario.onActivity { activity ->
            val composeView = ComposeView(activity).apply {
                setContent {
                    CompositionLocalProvider(LocalHapticFeedback provides recordingHaptic) {
                        ComposeAppTheme {
                            CalculatorLockScreen(
                                uiState = CalculatorLockScreenUiState(
                                    expression = "",
                                    displayedResult = "0",
                                    decimalSeparator = '.',
                                    unlocked = false,
                                ),
                                actions = actions,
                            )
                        }
                    }
                }
            }
            activity.setContentView(CoordinatorLayout(activity).apply { addView(composeView) })
        }
    }

    @Test
    fun keyPress_touchDownInCoordinatorHost_performsHapticBeforeInput() {
        val key = composeTestRule.onNodeWithText("7")

        key.performTouchInput { down(center) }
        composeTestRule.runOnIdle { assertEquals(listOf("haptic"), events) }

        key.performTouchInput { up() }
        composeTestRule.runOnIdle { assertEquals(listOf("haptic", "digit:7"), events) }
    }

    @Test
    fun keyPress_tapInCellCornerOutsideCircle_noHapticAndNoInput() {
        composeTestRule.onNodeWithText("7").performTouchInput {
            down(percentOffset(0.03f, 0.03f))
            up()
        }

        composeTestRule.runOnIdle { assertEquals(emptyList<String>(), events) }
    }
}

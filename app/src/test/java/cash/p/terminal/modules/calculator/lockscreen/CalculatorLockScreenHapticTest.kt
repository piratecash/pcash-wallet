package cash.p.terminal.modules.calculator.lockscreen

import android.app.Application
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.test.core.app.ApplicationProvider
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "en-w411dp-h891dp")
class CalculatorLockScreenHapticTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val events = mutableListOf<String>()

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
            activity.setContentView(CoordinatorLayout(activity).apply { addView(composeView) })
        }
    }

    @Test
    fun keyPress_touchDownInCoordinatorHost_performsHapticBeforeInput() {
        val key = composeTestRule.onNodeWithText("7")

        key.performTouchInput { down(center) }
        composeTestRule.runOnIdle {
            // Robolectric's vibrator has no click primitive, so the key plays the fallback pulse.
            assertEquals(50L, vibrator.milliseconds)
            assertEquals(emptyList<String>(), events)
        }

        key.performTouchInput { up() }
        composeTestRule.runOnIdle { assertEquals(listOf("digit:7"), events) }
    }

    @Test
    fun keyPress_tapInCellCornerOutsideCircle_noHapticAndNoInput() {
        composeTestRule.onNodeWithText("7").performTouchInput {
            down(percentOffset(0.03f, 0.03f))
            up()
        }

        composeTestRule.runOnIdle {
            assertEquals(0L, vibrator.milliseconds)
            assertEquals(emptyList<String>(), events)
        }
    }

    private val vibrator
        get() = shadowOf(
            ApplicationProvider.getApplicationContext<Application>()
                .getSystemService(VibratorManager::class.java).defaultVibrator
        )
}

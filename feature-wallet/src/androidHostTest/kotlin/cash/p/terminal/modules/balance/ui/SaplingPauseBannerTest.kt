package cash.p.terminal.modules.balance.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import cash.p.terminal.core.managers.SaplingPauseWarning
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "en")
class SaplingPauseBannerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun saplingPauseBanner_appLocksWithDetailsOpen_hidesTheDetails() {
        var isLocked by mutableStateOf(false)
        val warning = SaplingPauseWarning("account", Instant.parse("2027-01-12T00:00:00Z"), keyOnly = true)
        composeTestRule.setContent {
            ComposeAppTheme { SaplingPauseBanner(warning, isLocked = isLocked) }
        }
        composeTestRule.onNodeWithText("Sapling", substring = true).performClick()
        composeTestRule.onNodeWithText("January 12", substring = true).assertIsDisplayed()

        isLocked = true

        composeTestRule.onNodeWithText("January 12", substring = true).assertDoesNotExist()
    }
}

package cash.p.terminal.modules.transactionInfo

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TransactionInfoSectionRescanTest {
    @get:Rule val composeTestRule = createComposeRule()

    private var clicks = 0

    @Test
    fun rescanRow_available_callsOnRescanClick() {
        setSection(TransactionRescanState.Available)

        composeTestRule.onNodeWithText("Rescan transaction").performClick()

        assertEquals(1, clicks)
    }

    @Test
    fun rescanRow_running_ignoresClick() = assertNotClickable(
        TransactionRescanState.Running, "Rescanning…", "Loading data from the blockchain"
    )

    @Test
    fun rescanRow_awaitingConfirmation_ignoresClickAndExplains() = assertNotClickable(
        TransactionRescanState.AwaitingConfirmation, "Rescan transaction", "Available once confirmed on the blockchain"
    )

    @Test
    fun rescanRow_offline_ignoresClickAndExplains() = assertNotClickable(
        TransactionRescanState.Offline, "Rescan transaction", "Not available in offline mode"
    )

    private fun assertNotClickable(state: TransactionRescanState, title: String, subtitle: String) {
        setSection(state)

        composeTestRule.onNodeWithText(subtitle, substring = true).assertExists()
        composeTestRule.onNodeWithText(title, substring = true).performClick()

        assertEquals(0, clicks)
    }

    private fun setSection(state: TransactionRescanState) = composeTestRule.setContent {
        ComposeAppTheme {
            TransactionInfoSection(
                section = listOf(TransactionInfoViewItem.Rescan(state)),
                navigation = HSNavigation(NavBackStack()),
                onSensitiveValueClick = {},
                getRawTransaction = { null },
                hideSensitiveInfo = false,
                onRescanClick = { clicks++ },
            )
        }
    }
}

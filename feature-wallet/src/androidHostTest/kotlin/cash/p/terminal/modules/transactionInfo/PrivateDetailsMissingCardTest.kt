package cash.p.terminal.modules.transactionInfo

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import cash.p.terminal.modules.offline.OperationAvailability
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.zcash.MissingDetails
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PrivateDetailsMissingCardTest {
    @get:Rule val composeTestRule = createComposeRule()

    private var loads = 0

    @Test
    fun loadButton_idle_asks() {
        setCard(MissingDetails.RECIPIENT_PUBLIC_ONLY, loading = false)

        composeTestRule.onNodeWithText("Load openly").performClick()

        composeTestRule.onNodeWithText("The recipient of this transaction", substring = true).assertExists()
        assertEquals(1, loads)
    }

    @Test
    fun loadButton_loading_ignoresClick() {
        setCard(MissingDetails.FAILED, loading = true)

        composeTestRule.onNodeWithText("Load openly").performClick()

        composeTestRule.onNodeWithText("Could not load the details privately yet", substring = true).assertExists()
        assertEquals(0, loads)
    }

    private fun setCard(missing: MissingDetails, loading: Boolean) = composeTestRule.setContent {
        ComposeAppTheme {
            PrivateDetailsMissingCard(
                item = TransactionInfoViewItem.PrivateDetailsMissing(
                    missing,
                    OperationAvailability.Available,
                    wallet = null,
                ),
                loading = loading,
                onLoad = { loads++ },
            )
        }
    }
}

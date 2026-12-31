package cash.p.terminal.modules.balance.ui

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.displayoptions.DisplayPricePeriod
import cash.p.terminal.ui_compose.Select
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.BalanceSortType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "en-w411dp-h600dp")
class BalanceFiltersTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val listState = LazyListState(firstVisibleItemIndex = COIN_UNDER_HEADER)
    private var openedCoin: Int? = null
    private var settingsClicks = 0

    @Before
    fun setUp() {
        composeTestRule.setContent {
            ComposeAppTheme {
                LazyColumn(Modifier.fillMaxSize(), listState) {
                    stickyHeader {
                        Box(Modifier.testTag(HEADER)) { Header() }
                    }
                    items(COIN_COUNT) { coin ->
                        Box(Modifier.fillMaxWidth().height(72.dp).clickable { openedCoin = coin })
                    }
                }
            }
        }
    }

    @Test
    fun emptyAreaTap_coinScrolledUnderHeader_doesNotOpenCoin() {
        composeTestRule.onNodeWithTag(HEADER).performTouchInput { click() }

        assertNull(openedCoin)
    }

    @Test
    fun settingsTap_coinScrolledUnderHeader_opensOnlySettings() {
        composeTestRule.onNodeWithContentDescription("Coin Manager").performClick()

        assertEquals(1, settingsClicks)
        assertNull(openedCoin)
    }

    @Test
    fun emptyAreaDrag_coinScrolledUnderHeader_scrollsList() {
        composeTestRule.onNodeWithTag(HEADER).performTouchInput { swipeUp() }

        composeTestRule.runOnIdle {
            assertTrue(
                listState.firstVisibleItemIndex > COIN_UNDER_HEADER || listState.firstVisibleItemScrollOffset > 0
            )
        }
    }

    @Composable
    private fun Header() = BalanceFilters(
        sortMenu = BalanceSortMenu(
            Select(BalanceSortType.Value, listOf(BalanceSortType.Value, BalanceSortType.Name)),
            manualAvailable = false,
        ),
        displayDiffOptionType = DisplayDiffOptionType.NONE,
        displayPricePeriod = DisplayPricePeriod.ONE_DAY,
        isWatchAccount = false,
        onSelectSortType = {},
        onDisplayPricePeriod = {},
        onSettingsClick = { settingsClicks++ },
    )

    private companion object {
        const val HEADER = "header"
        const val COIN_COUNT = 30
        const val COIN_UNDER_HEADER = 5
    }
}

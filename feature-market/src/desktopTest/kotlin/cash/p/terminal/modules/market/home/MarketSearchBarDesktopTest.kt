package cash.p.terminal.modules.market.home

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlin.concurrent.thread
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class MarketSearchBarDesktopTest {

    private var query by mutableStateOf("")
    private var resets by mutableIntStateOf(0)

    // Like the projected state of the screen, the query is answered on another thread a little later.
    private fun ComposeUiTest.showBar() = setContent {
        ComposeAppTheme {
            MarketSearchBar(query, resets, Tab.Coins, { typed -> thread { Thread.sleep(30); query = typed } }, {})
        }
    }

    private fun ComposeUiTest.type(text: String) {
        text.forEach { letter ->
            onNode(hasSetTextAction()).performTextInput(letter.toString())
            Thread.sleep(10)
        }
        Thread.sleep(100)
    }

    @Test
    fun marketSearchBar_queryComesBackLate_keepsEveryTypedLetter() = runComposeUiTest {
        showBar()

        type("pirate")

        onNode(hasSetTextAction()).assertTextEquals("pirate")
    }

    @Test
    fun marketSearchBar_queryClearedFromOutside_startsTheNextTextAnew() = runComposeUiTest {
        showBar()
        type("xyz")

        runOnIdle {
            query = ""
            resets++
        }
        type("a")

        onNode(hasSetTextAction()).assertTextEquals("a")
    }

    @Test
    fun marketSearchBar_tabClickedWhileSearching_keepsTheFieldFocused() = runComposeUiTest {
        var tab by mutableStateOf(Tab.Coins)
        setContent {
            ComposeAppTheme {
                Column {
                    MarketSearchBar(query, resets, tab, { query = it }, {})
                    MarketTabs(tab, { tab = it })
                }
            }
        }
        type("bt")

        onAllNodesWithTag("tab")[1].performMouseInput { click() }
        waitForIdle()

        onNode(hasSetTextAction()).assertIsFocused()
        onNode(hasSetTextAction()).assertTextEquals("bt")
    }
}

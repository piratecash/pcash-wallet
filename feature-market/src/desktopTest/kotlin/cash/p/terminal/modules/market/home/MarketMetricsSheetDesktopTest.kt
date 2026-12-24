package cash.p.terminal.modules.market.home

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.NavigationHost
import cash.p.terminal.RootPage
import cash.p.terminal.modules.market.favorites.MarketFavoritesMenuService
import cash.p.terminal.modules.market.settings.MarketHomeSettings
import cash.p.terminal.modules.market.settings.MarketMetricsViewModel
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import io.mockk.mockk
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class MarketMetricsSheetDesktopTest {

    private val store = FakeMarketSettingsStore()
    private val settings = MarketHomeSettings(store, MarketFavoritesMenuService(store, mockk(relaxed = true)))
    private val koin = koinApplication { modules(module { viewModel { MarketMetricsViewModel(settings) } }) }

    @Test
    fun close_editedDraft_isNotApplied() = runComposeUiTest {
        val before = settings.values.value
        val navigation = HSNavigation(NavBackStack<HSPage>(RootPage()))
        setContent { NavigationHost(koin, navigation) }
        fun open() {
            runOnIdle { navigation.slideFromBottom(MarketMetricsSheet()) }
            waitForIdle()
        }
        open()
        val metrics = before.metrics.size

        onAllNodesWithTag("del").onFirst().performClick()
        onAllNodesWithTag("entry").assertCountEquals(metrics - 1)
        onNodeWithTag("close").performClick()
        waitForIdle()

        assertTrue(navigation.backStack.single() is RootPage)
        assertEquals(before, settings.values.value)
        open()
        onAllNodesWithTag("entry").assertCountEquals(metrics)
    }
}

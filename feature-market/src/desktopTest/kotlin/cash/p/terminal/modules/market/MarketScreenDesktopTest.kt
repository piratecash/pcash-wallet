package cash.p.terminal.modules.market

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.PageHost
import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.modules.market.data.MarketHolding
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.home.HIDDEN_BALANCE
import cash.p.terminal.modules.market.home.MarketHomeViewModel
import cash.p.terminal.modules.market.home.MarketHomeViewModelFixture
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.ui.compose.BalanceHideOnFlipHandler
import cash.p.terminal.ui_compose.components.HudMessenger
import cash.p.terminal.ui_compose.components.LocalHudMessenger
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class MarketScreenDesktopTest : MarketHomeViewModelFixture() {

    private val flipHandler = FakeFlipHandler()
    private var flipAllowed by mutableStateOf(true)
    private val hud = mockk<HudMessenger>(relaxed = true)
    private val balanceHiddenManager = mockk<IBalanceHiddenManager>()
    private val withBitcoin = MarketHoldings(
        accountId = "account", currencyCode = "USD", isTotalHidden = false,
        items = listOf(
            MarketHolding(
                coinUid = "btc", symbol = "BTC", name = "Bitcoin", imageUrl = null, isCustom = false,
                amount = BigDecimal.ONE, price = BigDecimal("250"), value = BigDecimal("250"),
                countedValue = BigDecimal("250"), isPartlyExcluded = false, isHidden = false,
            )
        ),
    )

    @Test
    fun marketScreen_totalTapped_revealsAndHidesTheBalance() {
        holdings.value = withBitcoin.copy(isTotalHidden = true)
        every { balanceHiddenManager.toggleBalanceHidden() } answers {
            holdings.update { it.copy(isTotalHidden = !it.isTotalHidden) }
        }
        val viewModel = createViewModel()
        runComposeUiTest {
            showMarket(viewModel)
            viewModel.onSelectTab(Tab.Wallet)
            settleScreen()
            onNodeWithTag("total").assertTextContains(HIDDEN_BALANCE)

            onNodeWithTag("total").performClick()
            settleScreen()
            onNodeWithTag("total").assertTextContains("$250")

            onNodeWithTag("total").performClick()
            settleScreen()
            onNodeWithTag("total").assertTextContains(HIDDEN_BALANCE)
        }
        verify(exactly = 2) { hud.vibrate() }
    }

    @Test
    fun marketScreen_flip_isAllowedOnlyWhileTheTotalIsOnTheScreen() {
        holdings.value = withBitcoin.copy(isTotalHidden = true)
        val viewModel = createViewModel()
        runComposeUiTest {
            showMarket(viewModel)
            assertFlipAllowed(false)

            viewModel.onSelectTab(Tab.Wallet)
            assertFlipAllowed(true)
            holdings.value = withBitcoin
            assertFlipAllowed(true)

            viewModel.onSelectTab(Tab.Coins)
            assertFlipAllowed(false)

            viewModel.onSelectTab(Tab.Wallet)
            assertFlipAllowed(true)
            holdings.value = withBitcoin.copy(items = emptyList())
            assertFlipAllowed(false)
        }
    }

    @Test
    fun marketScreen_flipForbiddenByTheHost_isOffUntilAllowedAgain() {
        holdings.value = withBitcoin
        val viewModel = createViewModel()
        runComposeUiTest {
            showMarket(viewModel)
            viewModel.onSelectTab(Tab.Wallet)
            assertFlipAllowed(true)

            flipAllowed = false
            assertFlipAllowed(false)

            flipAllowed = true
            assertFlipAllowed(true)
        }
    }

    private fun ComposeUiTest.assertFlipAllowed(expected: Boolean) {
        settleScreen()
        assertEquals(expected, flipHandler.isAllowed)
    }

    private fun ComposeUiTest.showMarket(market: MarketHomeViewModel) {
        val koin = koinApplication {
            modules(
                module {
                    viewModel { market }
                    single<BalanceHideOnFlipHandler> { flipHandler }
                    single { balanceHiddenManager }
                }
            )
        }
        setContent {
            PageHost(koin) {
                CompositionLocalProvider(LocalHudMessenger provides hud) {
                    MarketScreen(HSNavigation(NavBackStack<HSPage>()), PaddingValues(), flipAllowed)
                }
            }
        }
        settleScreen()
    }

    /** The render loop shares the scheduler, so advancing it until idle would never end. */
    private fun ComposeUiTest.settleScreen() {
        scheduler.runCurrent()
        waitForIdle()
    }

    private class FakeFlipHandler : BalanceHideOnFlipHandler {
        private val owners = mutableSetOf<Any>()
        val isAllowed get() = owners.isNotEmpty()
        override val pendingInfo = MutableStateFlow(false)

        override fun setHandlingAllowed(owner: Any, allowed: Boolean) {
            if (allowed) owners += owner else owners -= owner
        }

        override fun consumeInfo() = Unit
        override fun suppressInfo() = Unit
    }
}

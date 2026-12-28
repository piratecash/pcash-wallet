package cash.p.terminal.modules.market.finance

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.PageHost
import cash.p.terminal.RootPage
import cash.p.terminal.modules.market.MarketPages
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.data.MarketWalletHoldings
import cash.p.terminal.modules.market.favorites.MarketFavoritesMenuService
import cash.p.terminal.modules.market.home.FakeFormatter
import cash.p.terminal.modules.market.home.FakeMarketSettingsStore
import cash.p.terminal.modules.market.home.FakePlaces
import cash.p.terminal.modules.market.settings.MarketHomeSettings
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.network.pirate.domain.enity.CalculatorData
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.StackingType
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class FinancePageDesktopTest {

    private val stakingPages = StackingType.entries.associate { it.coinUid to RootPage() }
    private val cardLock = MutableStateFlow(HardwareCardLockState.UNLOCKED)
    private val koin = koinApplication {
        modules(
            module {
                viewModel { params -> newViewModel(params.get()) }
                single<MarketPages> {
                    mockk { every { staking(any()) } answers { stakingPages[firstArg()] } }
                }
                single<HardwareCardVerificationManager> {
                    mockk { every { activeAccountLockStateFlow } returns cardLock }
                }
            }
        )
    }

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun stakingTab_stakingButton_opensTheSelectedCoin() {
        val opened = StackingType.entries.map { coin ->
            var openedCoin: StackingType? = null
            val state = FinanceSamples.stakingTab.let { it.copy(staking = it.staking.copy(coin = coin)) }
            runComposeUiTest {
                setContent {
                    ComposeAppTheme { FinanceScreen(state, FinanceActions(onOpenStaking = { openedCoin = it })) }
                }
                onNodeWithTag("ostaking").performScrollTo().performClick()
                waitForIdle()
            }
            openedCoin
        }

        assertEquals<List<StackingType?>>(StackingType.entries, opened)
    }

    /** One click only: the forward navigation has a process-wide cooldown in real time. */
    @Test
    fun getContent_stakingButton_opensTheStakingPageOfTheSelectedCoin() = runComposeUiTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val stack = showStaking()

        onNodeWithText(StackingType.WDASH.ticker).performClick()
        waitForIdle()
        onNodeWithTag("ostaking").performScrollTo().performClick()
        waitForIdle()

        assertSame(stakingPages.getValue(StackingType.WDASH.coinUid), stack.last())
    }

    /** The staking page shows balances, which stay hidden until the card is scanned. */
    @Test
    fun getContent_hardwareCardLocked_showsTheStakingButtonOnlyAfterTheScan() = runComposeUiTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        cardLock.value = HardwareCardLockState.LOCKED
        showStaking()

        onNodeWithTag("ostaking").assertDoesNotExist()

        cardLock.value = HardwareCardLockState.UNLOCKED
        waitForIdle()
        onNodeWithTag("ostaking").assertExists()
    }

    private fun ComposeUiTest.showStaking(): NavBackStack<HSPage> {
        val page = FinancePage(FinanceTab.Staking, onShowWallet = {})
        val stack = NavBackStack<HSPage>(RootPage(), page)
        setContent { PageHost(koin) { page.GetContent(HSNavigation(stack)) } }
        waitForIdle()
        return stack
    }

    private fun newViewModel(tab: FinanceTab): FinanceViewModel {
        val usd = Currency("USD", "$", 2)
        val store = FakeMarketSettingsStore()
        return FinanceViewModel(
            initialTab = tab,
            places = FakePlaces(),
            walletHoldings = object : MarketWalletHoldings {
                override fun observe() = flowOf(MarketHoldings("account", "USD", false, emptyList()))
            },
            settings = MarketHomeSettings(store, MarketFavoritesMenuService(store, mockk(relaxed = true))),
            currencyManager = mockk<CurrencyManager> {
                every { baseCurrency } returns usd
                every { currencies } returns listOf(usd)
                every { baseCurrencyUpdatedFlow } returns MutableSharedFlow()
            },
            piratePlaces = mockk<PiratePlaceRepository> {
                coEvery { getStakingRoi() } returns emptyMap()
                coEvery { getCalculatorData(any(), any()) } returns CalculatorData(emptyList())
            },
            formatter = FakeFormatter(),
        )
    }
}

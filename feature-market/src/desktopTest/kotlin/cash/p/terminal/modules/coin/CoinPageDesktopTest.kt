package cash.p.terminal.modules.coin

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.PageHost
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.modules.coin.page.CoinPageTest
import cash.p.terminal.modules.coin.page.CoinPageUi
import cash.p.terminal.modules.coin.page.CoinPageViewModel
import cash.p.terminal.modules.coin.page.ConfirmNetworkSheet
import cash.p.terminal.modules.coin.page.NetworkWalletState
import cash.p.terminal.modules.market.MarketPages
import cash.p.terminal.modules.market.data.HoldingWallet
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.home.FakeMarketSettingsStore
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.network.pirate.domain.market.PlaceNotFoundException
import cash.p.terminal.ui_compose.CoinFragmentInput
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.navigation.WalletPages
import io.horizontalsystems.core.MarketSettingsStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class CoinPageDesktopTest : CoinPageTest() {

    private val viewModels = mutableListOf<CoinPageViewModel>()
    private val settings = FakeMarketSettingsStore()
    private val marketPages = FakeMarketPages()
    private val koin = koinApplication {
        modules(
            module {
                factory<TokenWalletActions> { FakeWalletActions() }
                viewModel { params -> newViewModel(params.get(), get()).also(viewModels::add) }
                single { mockk<IClipboardManager>(relaxed = true) }
                single { mockk<WalletPages>(relaxed = true) }
                single<MarketSettingsStore> { settings }
                single<MarketPages> { marketPages }
            }
        )
    }

    /** Enabling a token works only through the instance whose dialogs are on the screen. */
    @Test
    fun getContent_walletDialogs_areOfTheInstanceTheViewModelUses() = runComposeUiTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))
        places.cardHandler = { throw PlaceNotFoundException(it) }
        places.byIdsHandler = { emptyList() }
        val page = CoinPage(CoinFragmentInput("a"))

        setContent { PageHost(koin) { page.GetContent(HSNavigation(NavBackStack<HSPage>(page))) } }
        waitForIdle()

        assertEquals(listOf(true), viewModels.map { (it.walletActions as FakeWalletActions).hasDialogs })
    }

    @Test
    fun getContent_marketsTabSwitchedOff_hasNoFavouriteStar() = runComposeUiTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))
        settings.marketsTabEnabled = false
        val page = CoinPage(CoinFragmentInput("a"))

        setContent { PageHost(koin) { page.GetContent(HSNavigation(NavBackStack<HSPage>(page))) } }
        waitForIdle()

        onNodeWithTag("share", useUnmergedTree = true).assertExists()
        onNodeWithTag("fav", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun getContent_coinNotFound_offersNoStarUnlessItIsAlreadyAFavourite() {
        fun starShown(isFavorite: Boolean): Boolean {
            every { favorites.favoriteCoinUids } returns MutableStateFlow(if (isFavorite) setOf("a") else emptySet())
            var shown = false
            runComposeUiTest {
                Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))
                places.cardHandler = { throw PlaceNotFoundException(it) }
                places.byIdsHandler = { emptyList() }
                val page = CoinPage(CoinFragmentInput("a"))
                setContent { PageHost(koin) { page.GetContent(HSNavigation(NavBackStack<HSPage>(page))) } }
                waitForIdle()
                shown = onAllNodesWithTag("fav", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            return shown
        }

        assertEquals(listOf(false, true), listOf(starShown(isFavorite = false), starShown(isFavorite = true)))
    }

    @Test
    fun confirmNetworkSheet_openedToAddAndTheNetworkTurnsHideable_confirmDoesNotHideIt() {
        val viewModel = createViewModel()
        val row = viewModel.uiState.value.networks.single()
        assertEquals(NetworkWalletState.NotAdded, row.walletState)
        val sheet = ConfirmNetworkSheet(viewModel, CoinPageUi(), row.id, isHide = false) {}
        runComposeUiTest {
            Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))
            setContent { PageHost(koin) { sheet.GetContent(HSNavigation(NavBackStack<HSPage>(sheet))) } }

            val emptyWallet = HoldingWallet(
                nativeWallet, isSynced = true, isEmpty = true, amount = BigDecimal.ZERO, isHidden = false,
            )
            holdings.value = MarketHoldings("account", "USD", false, listOf(holding(wallets = listOf(emptyWallet))))
            waitForIdle()
            assertEquals(NetworkWalletState.CanHide, viewModel.uiState.value.networks.single().walletState)
            onNodeWithTag("apply").performClick()
            waitForIdle()
        }

        verify(exactly = 0) { walletActions.disable(any()) }
    }

    @Test
    fun getContent_stakeableCoin_stakingButtonOpensTheStakingPageOfTheCoin() {
        listOf("cosanta", "wdash").forEach { coinUid ->
            runComposeUiTest {
                Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))
                val page = showCoin(coinUid)

                onNodeWithTag("ostake").performScrollTo().performClick()
                waitForIdle()

                assertEquals(coinUid, assertIs<StakingStub>(page.last()).coinUid)
            }
        }
    }

    @Test
    fun getContent_coinNotStakeableOrPlatformWithoutStaking_hasNoStakingButton() {
        fun shown(coinUid: String, hasStaking: Boolean): List<Boolean> {
            marketPages.hasStaking = hasStaking
            var shown = emptyList<Boolean>()
            runComposeUiTest {
                Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))
                showCoin(coinUid)
                shown = listOf("owalletPanel", "ostake").map { tag ->
                    onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
                }
            }
            return shown
        }

        assertEquals(List(2) { listOf(true, false) }, listOf(shown("a", true), shown("cosanta", false)))
    }

    private fun ComposeUiTest.showCoin(coinUid: String): NavBackStack<HSPage> {
        prices[coinUid] = prices.getValue("a")
        holdings.value = MarketHoldings("account", "USD", false, listOf(holding().copy(coinUid = coinUid)))
        val page = CoinPage(CoinFragmentInput(coinUid))
        val stack = NavBackStack<HSPage>(page)
        setContent { PageHost(koin) { page.GetContent(HSNavigation(stack)) } }
        waitForIdle()
        return stack
    }

    private class StakingStub(val coinUid: String) : HSPage() {
        @Composable
        override fun GetContent(navigation: HSNavigation) = Unit
    }

    private class FakeMarketPages : MarketPages {
        var hasStaking = true

        override fun markdown(url: String): HSPage? = null
        override fun staking(coinUid: String): HSPage? = StakingStub(coinUid).takeIf { hasStaking }
    }

    private class FakeWalletActions : TokenWalletActions {
        var hasDialogs = false

        override fun supports(token: Token, accountType: AccountType) = false
        override fun addable(tokens: List<Token>): Token? = null
        override fun canChangeWallets() = true
        override fun needsScan(token: Token) = false
        override fun enable(token: Token) = Unit
        override fun disable(token: Token) = Unit

        @Composable
        override fun Dialogs(navigation: HSNavigation) {
            hasDialogs = true
        }
    }
}

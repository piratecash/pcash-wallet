package cash.p.terminal.modules.multiswap.exchanges

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import cash.p.terminal.core.ServiceStateFlow
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.modules.multiswap.MultiSwapLegInfo
import cash.p.terminal.modules.multiswap.SwapConfirmViewModel
import cash.p.terminal.modules.multiswap.SwapConfirmViewModelTestBase
import cash.p.terminal.modules.multiswap.SwapProviderQuote
import cash.p.terminal.modules.multiswap.TokenBalanceService
import cash.p.terminal.modules.multiswap.exchange.MultiSwapExchangeViewModel
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.rememberSharedViewModelStoreNavEntryDecorator
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_change_now
import cash.p.terminal.resources.send_maybe_sent_title
import cash.p.terminal.ui_compose.components.HudHelper
import cash.p.terminal.ui_compose.components.SnackbarDuration
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import cash.p.terminal.wallet.testCoinAmountFormatter
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.loadKoinModules
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MultiSwapLeg2ConfirmPageTest : SwapConfirmViewModelTestBase() {

    @get:Rule
    val composeRule = createComposeRule()

    private val routeDeleted = mutableStateOf(false)
    private val provider = mockk<IMultiSwapProvider>(relaxed = true) {
        every { mevProtectionAvailable } returns false
        every { icon } returns Res.drawable.ic_change_now
        every { iconUrl } returns null
        coEvery { fetchFinalQuote(any(), any(), any(), any(), any(), any()) } returns finalQuote()
    }
    private val exchangeViewModel = mockk<MultiSwapExchangeViewModel>(relaxed = true) {
        every { closeScreen } answers { routeDeleted.value }
        every { selectedLeg2Quote } returns SwapProviderQuote(provider, swapQuote)
        every { leg2BalanceStateFlow } returns
            ServiceStateFlow(MutableStateFlow(mockk<TokenBalanceService.State>(relaxed = true)))
    }
    private val root = StubPage()
    private val detail = DetailPage()
    private val confirm = MultiSwapLeg2ConfirmPage(ROUTE_ID, DetailPage::class)
    private val backStack = NavBackStack<HSPage>(root, detail, confirm)
    private val navigation = HSNavigation(backStack)

    @Before
    fun setUpPage() {
        loadKoinModules(module {
            viewModel<MultiSwapExchangeViewModel> { exchangeViewModel }
            single<IAppNumberFormatter> { mockk(relaxed = true) }
            single<CoinAmountFormatter> { testCoinAmountFormatter(get()) }
        })
        coEvery { pendingMultiSwapStorage.delete(ROUTE_ID) } answers { routeDeleted.value = true }
        mockkObject(HudHelper, SwapConfirmViewModel)
        every { HudHelper.showWarningMessage(any(), any<String>(), any(), any()) } returns null
        every { HudHelper.showSuccessMessage(any(), any<String>(), any<SnackbarDuration>(), any()) } returns null
    }

    @Test
    fun leg2Confirm_maybeSent_staysWithTheWarningUntilBack() {
        openAndPay { throw TransactionMaybeSentException("hash", nodeAnswer = null, cause = null) }

        coVerify(exactly = 1) { pendingMultiSwapStorage.delete(ROUTE_ID) }
        assertEquals(listOf(root, detail, confirm), backStack.toList())
        composeRule.onNodeWithText(Translator.getString(Res.string.send_maybe_sent_title)).assertExists()

        composeRule.runOnIdle { navigation.navigateUp() }
        composeRule.waitForIdle()

        assertEquals(listOf(root, detail), backStack.toList())
    }

    @Test
    fun leg2Confirm_sent_closesTogetherWithTheDetail() {
        openAndPay { SendTransactionResult.Btc("uid", "hash") }

        assertEquals(listOf<HSPage>(root), backStack.toList())
    }

    private fun openAndPay(send: suspend () -> SendTransactionResult) {
        val confirmViewModel = createViewModel(
            provider,
            serviceOverride = sendServiceReturning(send),
            multiSwapLegInfo = MultiSwapLegInfo.Leg2(ROUTE_ID),
        )
        every {
            SwapConfirmViewModel.provideFactory(any(), any(), any(), any(), any(), any(), any(), any())
        } returns viewModelFactory { initializer { confirmViewModel } }
        composeRule.setContent { ComposeAppTheme { Pages() } }
        composeRule.runOnIdle { confirmViewModel.onClickSendWithWarningCheck() }
        composeRule.waitForIdle()
    }

    @Composable
    private fun Pages() = NavDisplay(
        backStack = backStack,
        onBack = { navigation.navigateUp() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberSharedViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = { key -> NavEntry(key, key.contentKey(), key.metadata()) { key.Content(navigation) } },
    )

    private open class StubPage : HSPage() {
        @Composable
        override fun GetContent(navigation: HSNavigation) = Unit
    }

    private class DetailPage : StubPage()

    private companion object {
        const val ROUTE_ID = "multi-swap"
    }
}

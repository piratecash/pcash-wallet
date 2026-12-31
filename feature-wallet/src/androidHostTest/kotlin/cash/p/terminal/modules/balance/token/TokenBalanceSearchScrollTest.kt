package cash.p.terminal.modules.balance.token

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.navigation3.runtime.NavBackStack
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import cash.p.terminal.modules.balance.BalanceViewItem
import cash.p.terminal.modules.balance.SyncingProgress
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.offline.OperationAvailability
import cash.p.terminal.modules.transactions.TransactionViewItem
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_arrow_down_left_24
import cash.p.terminal.ui.compose.BalanceHideOnFlipHandler
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.balance.DeemedValue
import io.horizontalsystems.core.ApplicationHolder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TokenBalanceSearchScrollTest {
    @get:Rule val composeTestRule = createComposeRule()

    private var openedTransaction: String? = null

    @Before
    fun setUp() {
        val flipHandler = mockk<BalanceHideOnFlipHandler>(relaxed = true) {
            every { pendingInfo } returns MutableStateFlow(false)
        }
        startKoin { modules(module { single { flipHandler } }) }
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun searchClick_listScrolledFarDown_keepsScrollPosition() {
        setContent()
        composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(DEEP_TRANSACTION))
        composeTestRule.onNodeWithText(DEEP_TRANSACTION).assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription("Search").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNode(hasSetTextAction()).assertIsFocused()
        composeTestRule.onNodeWithText(DEEP_TRANSACTION).assertIsDisplayed()
        composeTestRule.onNodeWithText(FIRST_TRANSACTION).assertDoesNotExist()
    }

    @Test
    fun searchClick_listAtTop_scrollsSearchHeaderToTop() {
        setContent()
        composeTestRule.onNodeWithText(BALANCE).assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription("Search").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNode(hasSetTextAction()).assertIsFocused().assertIsDisplayed()
        composeTestRule.onNodeWithText(BALANCE).assertDoesNotExist()
    }

    @Test
    fun searchClick_appBarAbove_noSecondBackButtonAndEmptyFieldClosesWithX() {
        setContent()
        composeTestRule.onNodeWithContentDescription("Search").performClick()
        composeTestRule.onAllNodesWithContentDescription("Back").assertCountEquals(1)

        composeTestRule.onNodeWithContentDescription("Close").performClick()

        composeTestRule.onNode(hasSetTextAction()).assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Search").assertIsDisplayed()
    }

    @Test
    fun systemBack_searchActive_closesSearch() {
        setContent()
        composeTestRule.onNodeWithContentDescription("Search").performClick()
        composeTestRule.waitForIdle()

        Espresso.pressBack()
        composeTestRule.waitForIdle()

        composeTestRule.onNode(hasSetTextAction()).assertDoesNotExist()
    }

    @Test
    fun searchQueryInput_listScrolledFarDown_firstResultStartsBelowSearchField() {
        setContent()
        composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(DEEP_TRANSACTION))
        composeTestRule.onNodeWithContentDescription("Search").performClick()

        composeTestRule.onNode(hasSetTextAction()).performTextInput(QUERY)
        composeTestRule.waitForIdle()

        val fieldBottom = composeTestRule.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot.bottom
        val firstResultTop = composeTestRule.onNode(hasText(FIRST_RESULT) and !hasSetTextAction()).fetchSemanticsNode().boundsInRoot.top
        assertTrue("first result top $firstResultTop is under the search field $fieldBottom", firstResultTop >= fieldBottom)
    }

    @Test
    fun searchResults_screenRestored_keepsScrollPosition() {
        val restorationTester = StateRestorationTester(composeTestRule)
        restorationTester.setContent { ScreenContent() }
        composeTestRule.onNodeWithContentDescription("Search").performClick()
        composeTestRule.onNode(hasSetTextAction()).performTextInput(BROAD_QUERY)
        composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(DEEP_TRANSACTION))

        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(DEEP_TRANSACTION).assertIsDisplayed()
    }

    @Test
    fun pinnedDateTap_transactionScrolledUnder_doesNotOpenTransaction() {
        setContent()
        composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(DEEP_TRANSACTION))

        pinnedDate().performTouchInput { click() }

        assertNull(openedTransaction)
    }

    @Test
    fun pinnedPanelTap_betweenButtons_doesNotOpenTransaction() {
        setContent()
        composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(DEEP_TRANSACTION))
        val buttonsY = composeTestRule.onNodeWithContentDescription("Search").fetchSemanticsNode().boundsInRoot.center.y

        composeTestRule.onRoot().performTouchInput { click(Offset(centerX, buttonsY)) }

        assertNull(openedTransaction)
    }

    // The panel unpins on the way down and takes the date with it, the finger must keep the list.
    @Test
    fun pinnedDateDragDown_dateDisappearsOnTheWay_scrollsToTheTop() {
        setContent()
        val balanceAtTheTop = composeTestRule.onNodeWithText(BALANCE).fetchSemanticsNode().positionInRoot
        composeTestRule.onNodeWithContentDescription("Search").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(BALANCE).assertDoesNotExist()

        pinnedDate().performTouchInput { swipeDown(endY = bottom + 1_000f, durationMillis = 1_000) }

        assertEquals(balanceAtTheTop, composeTestRule.onNodeWithText(BALANCE).fetchSemanticsNode().positionInRoot)
    }

    // The card pushes the search button below the default Robolectric screen.
    @Test
    @Config(qualifiers = "h900dp")
    fun searchClick_rescanCardShown_scrollsSearchHeaderToTop() {
        setContent { it.copy(historyRescan = runningRescan) }
        composeTestRule.onNodeWithText(RESCAN_CARD).assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription("Search").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNode(hasSetTextAction()).assertIsFocused().assertIsDisplayed()
        composeTestRule.onNodeWithText(RESCAN_CARD).assertDoesNotExist()
        composeTestRule.onNodeWithText(FIRST_TRANSACTION).assertIsDisplayed()
    }

    @Test
    fun rescanCard_notSyncedCardShown_isHidden() {
        setContent { it.copy(historyRescan = runningRescan, transactionsLoadFailed = true) }

        composeTestRule.onNodeWithText("Data is not synchronized.").assertExists()
        composeTestRule.onNodeWithText(RESCAN_CARD).assertDoesNotExist()
    }

    @Test
    fun rescanCard_offlineCardShown_isHidden() {
        ApplicationHolder.application = ApplicationProvider.getApplicationContext()
        setContent { it.copy(historyRescan = runningRescan, offlineSince = 0L) }

        composeTestRule.onNodeWithText("Go online").assertExists()
        composeTestRule.onNodeWithText(RESCAN_CARD).assertDoesNotExist()
    }

    // Drawn after the list, so it follows the inline date headers.
    private fun pinnedDate() = composeTestRule.onAllNodesWithText("Day", substring = true).onLast()

    private val runningRescan = TokenBalanceModule.HistoryRescanUiState(
        row = TokenBalanceModule.HistoryRescanRowState.Running,
        card = TokenBalanceModule.HistoryRescanCardState.Running,
        completed = false,
    )

    private fun setContent(
        adjust: (TokenBalanceModule.TokenBalanceUiState) -> TokenBalanceModule.TokenBalanceUiState = { it },
    ) {
        composeTestRule.setContent { ScreenContent(adjust) }
    }

    // Saveable like the ViewModel state, which outlives the screen's composition
    @Composable
    private fun ScreenContent(
        adjust: (TokenBalanceModule.TokenBalanceUiState) -> TokenBalanceModule.TokenBalanceUiState = { it },
    ) {
        var searchActive by rememberSaveable { mutableStateOf(false) }
        var query by rememberSaveable { mutableStateOf("") }
        ComposeAppTheme {
            TokenBalanceScreenContent(
                uiState = adjust(uiState(searchActive, query)),
                secondaryValue = DeemedValue("$1,234.56"),
                sendResult = null,
                navigation = HSNavigation(NavBackStack()),
                refreshing = false,
                actions = TokenBalanceActions(
                    onSearchClick = { searchActive = true },
                    onSearchClose = {
                        searchActive = false
                        query = ""
                    },
                    onSearchQueryChange = { query = it },
                    onTransactionClick = { openedTransaction = it.uid },
                ),
            )
        }
    }

    private fun uiState(searchActive: Boolean, query: String) = TokenBalanceModule.TokenBalanceUiState(
        title = "Preview Coin",
        coinCode = "PCN",
        balanceViewItem = balanceViewItem(),
        transactions = (0 until TRANSACTION_COUNT).map(::transaction)
            .filter { it.title.contains(query) }
            .groupBy { "Day ${it.uid.removePrefix("uid-").toInt() / GROUP_SIZE}" },
        hasHiddenTransactions = false,
        syncing = false,
        searchActive = searchActive,
        searchQuery = query,
    )

    private fun transaction(index: Int) = TransactionViewItem(
        uid = "uid-$index",
        progress = null,
        title = "Tx $index",
        subtitle = "",
        primaryValue = null,
        secondaryValue = null,
        date = Date(0),
        formattedTime = "",
        icon = TransactionViewItem.Icon.ImageResource(Res.drawable.ic_arrow_down_left_24),
    )

    private fun balanceViewItem() = BalanceViewItem(
        wallet = WalletFactory.previewWallet(),
        primaryValue = DeemedValue(BALANCE),
        exchangeValue = DeemedValue("$1,000.00", visible = false),
        secondaryValue = DeemedValue("$1,234.56"),
        lockedValues = emptyList(),
        sendAvailability = OperationAvailability.Available,
        syncingProgress = SyncingProgress(null, null),
        syncingTextValue = null,
        syncedUntilTextValue = null,
        failedIconVisible = false,
        coinIconVisible = true,
        badge = null,
        swapVisible = true,
        swapAvailability = OperationAvailability.Available,
        errorMessage = null,
        isWatchAccount = false,
        warning = null,
        displayDiffOptionType = DisplayDiffOptionType.NONE,
    )

    private companion object {
        const val TRANSACTION_COUNT = 60
        const val GROUP_SIZE = 20
        const val BALANCE = "1.2345 PCN"
        const val FIRST_TRANSACTION = "Tx 0"
        const val DEEP_TRANSACTION = "Tx 45"
        const val QUERY = "Tx 5"
        const val BROAD_QUERY = "Tx"
        const val FIRST_RESULT = "Tx 5"
        const val RESCAN_CARD = "Rescanning history…"
    }
}

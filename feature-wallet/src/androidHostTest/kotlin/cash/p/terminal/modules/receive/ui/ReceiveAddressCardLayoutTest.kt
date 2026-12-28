package cash.p.terminal.modules.receive.ui

import cash.p.terminal.core.IClipboardManager
import io.mockk.mockk
import org.koin.dsl.module
import org.koin.core.context.stopKoin
import org.koin.core.context.startKoin
import org.junit.After
import org.junit.Before
import cash.p.terminal.feature.wallet.R
import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import cash.p.terminal.modules.receive.ReceiveModule
import cash.p.terminal.modules.receive.viewmodels.ReceiveMoneroUiState
import cash.p.terminal.ui_compose.entities.ViewState
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.amount.AmountUnit
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Switching the BEAM receiver type used to replace the whole card with a full-screen spinner, so
 * the screen collapsed to roughly half its height and then jumped back. These cases pin the part
 * of that promise the layout can actually keep: the QR panel reserves the height the selected
 * type will settle to. The address block below it still moves when the token arrives — deliberate,
 * because its height depends on how a proportional font wraps a token nobody has seen yet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ReceiveAddressCardLayoutTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun startKoinWithClipboard() {
        startKoin { modules(module { single<IClipboardManager> { mockk(relaxed = true) } }) }
    }

    @After
    fun stopKoinAfterTest() = stopKoin()

    private val watchAlertText
        get() = ApplicationProvider.getApplicationContext<Application>()
            .getString(R.string.Balance_Receive_WatchAddressAlert)

    @Test
    fun beamPublicOffline_loadingReservesTheSettledQrHeight() {
        val (settled, loading) = panelHeights(
            beamState(ViewState.Success, ReceiveModule.BeamReceiveType.PublicOffline, SHORT_TOKEN),
            beamState(ViewState.Loading, ReceiveModule.BeamReceiveType.PublicOffline, ""),
        )

        assertEquals(settled, loading)
    }

    @Test
    fun beamOffline_loadingReservesTheSettledMessageHeight() {
        // An Offline token is past QR byte-mode capacity, so this type settles to a message panel
        // of a different height than the other two. The loading state must reserve that one.
        val (settled, loading) = panelHeights(
            beamState(ViewState.Success, ReceiveModule.BeamReceiveType.Offline, LONG_TOKEN),
            beamState(ViewState.Loading, ReceiveModule.BeamReceiveType.Offline, ""),
        )

        assertEquals(settled, loading)
    }

    @Test
    fun beamOffline_andPublicOffline_doNotShareAPanelHeight() {
        // Guards the premise of the two cases above: if both types settled to the same height, a
        // single hard-coded height would pass them and the reservation would prove nothing.
        val (offline, publicOffline) = panelHeights(
            beamState(ViewState.Success, ReceiveModule.BeamReceiveType.Offline, LONG_TOKEN),
            beamState(ViewState.Success, ReceiveModule.BeamReceiveType.PublicOffline, SHORT_TOKEN),
        )

        assert(offline != publicOffline) { "Both BEAM types settled to $offline px" }
    }

    @Test
    fun beamTypeSwitch_keepsOneCardWithTheSpinnerInItsQrPanel() {
        // A cross-fade would recompose the outgoing card with the emptied uri, drawing a QR of
        // nothing beside the spinner for the length of the animation.
        val state = beamScreen(beamState(ViewState.Success, ReceiveModule.BeamReceiveType.PublicOffline, SHORT_TOKEN))

        midTransitionTo(state, beamState(ViewState.Loading, ReceiveModule.BeamReceiveType.MaxPrivacy, ""))

        qrPanels().assertCountEquals(1)
        qrPanels().assertAll(hasAnyDescendant(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)))
    }

    @Test
    fun beamRequestFailed_fadingCardDrawsNoQrOfTheClearedToken() {
        val state = beamScreen(beamState(ViewState.Loading, ReceiveModule.BeamReceiveType.MaxPrivacy, ""))

        midTransitionTo(
            state,
            beamState(ViewState.Error(IllegalStateException()), ReceiveModule.BeamReceiveType.MaxPrivacy, ""),
        )

        qrPanels().assertCountEquals(1)
        qrPanels().assertAll(hasAnyDescendant(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)))
    }

    private fun beamScreen(initial: ReceiveModule.AbstractUiState): MutableState<ReceiveModule.AbstractUiState> {
        val state = mutableStateOf(initial)
        composeTestRule.setContent {
            ComposeAppTheme {
                ReceiveAddressScreen(
                    title = "Receive BEAM",
                    uiState = state.value,
                    amountUnit = AmountUnit("BEAM", 8),
                    setAmount = {},
                    onBackPress = {},
                    closeModule = {},
                    allowSetAmount = false,
                )
            }
        }
        return state
    }

    /** Stops the clock about a third into the cross-fade, where both sides of a key change are composed. */
    private fun midTransitionTo(
        state: MutableState<ReceiveModule.AbstractUiState>,
        next: ReceiveModule.AbstractUiState,
    ) {
        composeTestRule.mainClock.autoAdvance = false
        state.value = next
        Snapshot.sendApplyNotifications()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(100)
    }

    private fun qrPanels() = composeTestRule.onAllNodesWithTag(QrPanelTestTag, useUnmergedTree = true)

    @Test
    fun nonBeamState_loading_keepsThePlainSpinner() {
        // R13: the card layout is BEAM-only. A chain without a receiver type has no target height
        // to reserve, so it must keep today's full-screen spinner and draw no QR panel at all.
        setContent(beamState(ViewState.Loading, beamReceiveType = null, uri = ""))

        composeTestRule.onNodeWithTag(QrPanelTestTag, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun nonBeamState_reloadingAfterSuccess_keepsThePlainSpinner() {
        // The history-dependent case: setData() republishes ViewState.Loading after a Success on
        // every adaptersReadyObservable emission, for any chain. Scoping on "a card was already
        // shown" would have given this one the BEAM layout with no target type to reserve.
        val state = mutableStateOf<ReceiveModule.AbstractUiState>(
            beamState(ViewState.Success, beamReceiveType = null, uri = SHORT_TOKEN)
        )
        composeTestRule.setContent {
            ComposeAppTheme {
                ReceiveAddressScreen(
                    title = "Receive BTC",
                    uiState = state.value,
                    amountUnit = AmountUnit("BEAM", 8),
                    setAmount = {},
                    onBackPress = {},
                    closeModule = {},
                    allowSetAmount = false,
                )
            }
        }
        composeTestRule.onNodeWithTag(QrPanelTestTag, useUnmergedTree = true).assertExists()

        composeTestRule.runOnUiThread {
            state.value = beamState(ViewState.Loading, beamReceiveType = null, uri = "")
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(QrPanelTestTag, useUnmergedTree = true).assertDoesNotExist()
        // Not merely "no card": the plain full-screen indicator is what must be there instead.
        composeTestRule.onNode(
            hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate),
            useUnmergedTree = true,
        ).assertExists()
    }

    @Test
    fun beamRegularState_rendersTheRegularAlertText() {
        val state = beamState(ViewState.Success, ReceiveModule.BeamReceiveType.PublicOffline, SHORT_TOKEN)
            .copy(alertText = ReceiveModule.AlertText.Normal("keep the app open"))
        beamScreen(state)

        composeTestRule.onNodeWithText("keep the app open").assertExists()
    }

    @Test
    fun watchAccountState_rendersTheWatchAlertExactlyOnce() {
        val state = beamState(ViewState.Success, beamReceiveType = null, uri = SHORT_TOKEN)
            .copy(watchAccount = true, alertText = null)
        beamScreen(state)

        composeTestRule.onAllNodesWithText(watchAlertText).assertCountEquals(1)
    }

    @Test
    fun watchAccountState_withRegularAlert_rendersBothWarnings() {
        val state = beamState(ViewState.Success, beamReceiveType = null, uri = SHORT_TOKEN)
            .copy(watchAccount = true, alertText = ReceiveModule.AlertText.Normal("keep the app open"))
        beamScreen(state)

        composeTestRule.onAllNodesWithText(watchAlertText).assertCountEquals(1)
        composeTestRule.onNodeWithText("keep the app open").assertExists()
    }

    @Test
    fun moneroState_loading_keepsThePlainSpinner() {
        // The same composable is shared with Monero and Stellar, which use a different state type
        // entirely; scoping on "a card was already shown" would have caught them.
        setContent(ReceiveMoneroUiState(viewState = ViewState.Loading))

        composeTestRule.onNodeWithTag(QrPanelTestTag, useUnmergedTree = true).assertDoesNotExist()
    }

    /** One composition, two states: the rule allows a single setContent per test. */
    private fun panelHeights(
        first: ReceiveModule.AbstractUiState,
        second: ReceiveModule.AbstractUiState,
    ): Pair<Int, Int> {
        val state = mutableStateOf(first)
        composeTestRule.setContent {
            ComposeAppTheme {
                ReceiveAddressScreen(
                    title = "Receive BEAM",
                    uiState = state.value,
                    amountUnit = AmountUnit("BEAM", 8),
                    setAmount = {},
                    onBackPress = {},
                    closeModule = {},
                    allowSetAmount = false,
                )
            }
        }
        val firstHeight = qrPanelHeight()
        composeTestRule.runOnUiThread { state.value = second }
        composeTestRule.waitForIdle()
        return firstHeight to qrPanelHeight()
    }

    private fun qrPanelHeight(): Int =
        composeTestRule.onNodeWithTag(QrPanelTestTag, useUnmergedTree = true)
            .fetchSemanticsNode()
            .size
            .height

    private fun setContent(uiState: ReceiveModule.AbstractUiState) {
        composeTestRule.setContent {
            ComposeAppTheme {
                ReceiveAddressScreen(
                    title = "Receive BEAM",
                    uiState = uiState,
                    amountUnit = AmountUnit("BEAM", 8),
                    setAmount = {},
                    onBackPress = {},
                    closeModule = {},
                    allowSetAmount = false,
                )
            }
        }
    }

    private fun beamState(
        viewState: ViewState,
        beamReceiveType: ReceiveModule.BeamReceiveType?,
        uri: String,
    ) = ReceiveModule.UiState(
        viewState = viewState,
        address = uri,
        mainNet = true,
        usedAddresses = emptyList(),
        usedChangeAddresses = emptyList(),
        isAddressHistorySupported = false,
        showTronAlert = false,
        beamReceiveType = beamReceiveType,
        uri = uri,
        blockchainName = "Beam",
        addressFormat = null,
        watchAccount = false,
        additionalItems = emptyList(),
        amount = null,
        alertText = null,
    )

    private companion object {
        const val SHORT_TOKEN = "3TxYRLMoZUyRNRNHBHqB1EsvwCXoZZ9gYVFBoK1Dz3aDZk2uqD"

        /** Past QR byte-mode capacity, the size of a real BEAM Offline token. */
        val LONG_TOKEN = "a".repeat(3_200)
    }
}

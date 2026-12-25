package cash.p.terminal.modules.walletconnect.request

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.modules.walletconnect.request.sendtransaction.WCSendEthRequestScreen
import cash.p.terminal.modules.walletconnect.request.sendtransaction.WCSendEthereumTransactionRequestUiState
import cash.p.terminal.modules.walletconnect.request.sendtransaction.WCSendEthereumTransactionRequestViewModel
import cash.p.terminal.modules.walletconnect.request.sendtransaction.WCSendStage
import cash.p.terminal.modules.walletconnect.request.signtransaction.WCSignEthereumTransactionRequestScreen
import cash.p.terminal.modules.walletconnect.request.signtransaction.WCSignEthereumTransactionRequestUiState
import cash.p.terminal.modules.walletconnect.request.signtransaction.WCSignEthereumTransactionRequestViewModel
import cash.p.terminal.modules.walletconnect.wcRequest
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.ui_compose.components.HudHelper
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class WCTransactionRejectTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() = unmockkAll()

    private class TestPage : HSPage() {
        @Composable
        override fun GetContent(navigation: HSNavigation) = Unit
    }

    private val root = TestPage()
    private val page = TestPage()
    private val navigation = HSNavigation(NavBackStack(root, page))
    private val request = SessionRequestUI.Content(PeerUI.Empty, wcRequest(), "", null, null, RequestStatus.Pending)

    @Test
    fun reject_sendRequestWhileClickGateRefuses_closesThePage() {
        val viewModel = sendViewModel(WCSendStage.Ready)

        rejectWhileClickGateRefuses { SendScreen(viewModel) }

        verify(exactly = 1) { viewModel.reject() }
        assertEquals(listOf<HSPage>(root), navigation.backStack.toList())
    }

    @Test
    fun sendRequest_transactionMayBeSent_offersNoRejectConfirmOrSettings() {
        var stage by mutableStateOf(WCSendStage.StatusUnknown)
        val viewModel = sendViewModel { stage }
        composeTestRule.setContent { ComposeAppTheme { SendScreen(viewModel) } }

        stage = WCSendStage.Ready
        composeTestRule.waitForIdle()
        button("Confirm").assertIsEnabled()
        composeTestRule.onNodeWithContentDescription("Settings").assertExists()

        listOf(WCSendStage.StatusUnknown, WCSendStage.AnswerNotDelivered).forEach {
            stage = it
            composeTestRule.waitForIdle()
            button("Retry").assertIsEnabled()
            composeTestRule.onNodeWithText("Reject").assertDoesNotExist()
            assertNoConfirmButton()
            composeTestRule.onNodeWithContentDescription("Settings").assertDoesNotExist()
        }
    }

    @Test
    fun sendRequest_fromPreviousVersion_canOnlyBeRejectedOrClosed() {
        composeTestRule.setContent { ComposeAppTheme { SendScreen(sendViewModel(WCSendStage.Outdated)) } }

        composeTestRule.onNodeWithText("Reject").assertIsEnabled()
        button("Close").assertIsEnabled()
        assertNoConfirmButton()
        composeTestRule.onNodeWithText("Retry").assertDoesNotExist()
    }

    @Test
    fun sendRequest_completedWhileAnotherPageCoveredIt_confirmStaysDisabledAndThePageCloses() {
        var covered by mutableStateOf(false)
        val viewModel = sendViewModel(WCSendStage.Completed)
        mockkObject(HudHelper)
        every { HudHelper.showSuccessMessage(any(), any<String>(), any(), any()) } returns null
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent { ComposeAppTheme { if (!covered) SendScreen(viewModel) } }
        composeTestRule.mainClock.advanceTimeBy(600)

        listOf(true, false).forEach {
            covered = it
            // The stopped clock does not deliver state changes by itself.
            Snapshot.sendApplyNotifications()
            composeTestRule.mainClock.advanceTimeBy(600)
        }

        button("Confirm").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Reject").assertDoesNotExist()
        composeTestRule.mainClock.advanceTimeBy(1_200)
        composeTestRule.waitForIdle()
        assertEquals(listOf<HSPage>(root), navigation.backStack.toList())
    }

    // "Confirm" is also the title of the page.
    private fun assertNoConfirmButton() = composeTestRule.onAllNodesWithText("Confirm").assertCountEquals(1)

    private fun button(text: String) = composeTestRule.onNode(hasText(text) and hasClickAction())

    @Composable
    private fun SendScreen(viewModel: WCSendEthereumTransactionRequestViewModel) = WCSendEthRequestScreen(
        navigation, mockk(relaxed = true), mockk(), mockk(), request, page, viewModel,
    )

    private fun sendViewModel(stage: WCSendStage) = sendViewModel { stage }

    private fun sendViewModel(stage: () -> WCSendStage) =
        mockk<WCSendEthereumTransactionRequestViewModel>(relaxed = true) {
            every { uiState } answers {
                WCSendEthereumTransactionRequestUiState(
                    networkFee = null,
                    cautions = emptyList(),
                    sendEnabled = true,
                    transactionFields = emptyList(),
                    sectionViewItems = emptyList(),
                    retryAvailable = false,
                    stage = stage(),
                )
            }
        }

    @Test
    fun reject_signRequestWhileClickGateRefuses_closesThePage() {
        val viewModel = mockk<WCSignEthereumTransactionRequestViewModel>(relaxed = true) {
            every { uiState } returns
                WCSignEthereumTransactionRequestUiState(null, emptyList(), emptyList(), emptyList())
        }

        rejectWhileClickGateRefuses {
            WCSignEthereumTransactionRequestScreen(
                navigation, mockk(relaxed = true), mockk(), mockk(), request, ::finish, viewModel
            )
        }

        verify(exactly = 1) { viewModel.reject() }
        assertEquals(listOf<HSPage>(root), navigation.backStack.toList())
    }

    private fun finish() {
        navigation.navigateUpFrom(page)
    }

    // No page is marked as resumed here, so the click gate refuses, as it does right after another back tap.
    private fun rejectWhileClickGateRefuses(screen: @Composable () -> Unit) {
        composeTestRule.setContent { ComposeAppTheme { screen() } }
        assertFalse(navigation.navigateUpSafely())

        composeTestRule.onNodeWithText("Reject").performClick()
        composeTestRule.waitForIdle()
    }
}

package cash.p.terminal.modules.walletconnect.session

import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCVerifyAlert
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import io.mockk.every
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WCSessionViewModelTest : WCSessionViewModelTestBase() {

    @Test
    fun rejectProposal_proposalMissingOtherPresent_closesWithoutCrash() {
        every { WalletKit.getSessionProposals() } returns listOf(otherProposal())
        val viewModel = createViewModel()

        viewModel.rejectProposal()

        assertTrue(viewModel.uiState.closed)
        verify(exactly = 0) { WalletKit.rejectSession(any(), any(), any()) }
    }

    @Test
    fun rejectProposal_proposalListEmpty_closes() {
        every { WalletKit.getSessionProposals() } returns emptyList()
        val viewModel = createViewModel()

        viewModel.rejectProposal()

        assertTrue(viewModel.uiState.closed)
    }

    @Test
    fun uiState_connectionChangesAfterSessionIsKilled_staysClosed() {
        val connection = MutableStateFlow<Boolean?>(true)
        every { WCDelegate.connectionAvailableEvent } returns connection
        every { WalletKit.getSessionProposals() } returns emptyList()
        val viewModel = createViewModel()

        viewModel.rejectProposal()
        connection.value = false

        assertTrue(viewModel.uiState.closed)
    }

    @Test
    fun connect_approvedProposal_isOwnedByThePagesAccount() {
        val approval = approveSucceeds()

        createViewModel().connect()

        assertEquals(OWNER, approval.captured.ownerAccountId)
    }

    @Test
    fun rejectProposal_rejectSessionError_closes() {
        every { WalletKit.getSessionProposals() } returns listOf(proposal)
        val onError = slot<(Wallet.Model.Error) -> Unit>()
        every { WalletKit.rejectSession(any(), any(), capture(onError)) } answers {
            onError.captured(Wallet.Model.Error(IllegalStateException("relay down")))
        }
        val viewModel = createViewModel()

        viewModel.rejectProposal()

        assertTrue(viewModel.uiState.closed)
    }

    @Test
    fun rejectProposal_proposalPresent_callsRejectSessionAndCloses() {
        every { WalletKit.getSessionProposals() } returns listOf(proposal)
        val onSuccess = slot<(Wallet.Params.SessionReject) -> Unit>()
        every { WalletKit.rejectSession(any(), capture(onSuccess), any()) } answers {
            onSuccess.captured(firstArg())
        }
        val viewModel = createViewModel()

        viewModel.rejectProposal()

        verify { WalletKit.rejectSession(match { it.proposerPublicKey == KEY }, any(), any()) }
        assertTrue(viewModel.uiState.closed)
    }

    @Test
    fun connect_proposalMissing_invalidatesAndHidesConnect() {
        every { WalletKit.getSessionProposals() } returns emptyList()
        val viewModel = createViewModel()

        viewModel.connect()

        val state = viewModel.uiState
        assertEquals(WCButtonState.Hidden, state.buttonStates?.connect)
        assertEquals(WCButtonState.Enabled, state.buttonStates?.cancel)
        assertEquals(TRANSLATED, state.showError)
        assertTrue(shownErrors.isEmpty())
    }

    @Test
    fun connect_approveSessionError_postsErrorAndKeepsConnect() {
        every { WalletKit.getSessionProposals() } returns listOf(proposal)
        every { WalletKit.generateApprovedNamespaces(any(), any()) } returns emptyMap()
        val onError = slot<(Wallet.Model.Error) -> Unit>()
        every { WalletKit.approveSession(any(), any(), capture(onError)) } answers {
            onError.captured(Wallet.Model.Error(IllegalStateException("relay down")))
        }
        val viewModel = createViewModel()

        viewModel.connect()

        assertEquals(listOf<String?>("relay down"), shownErrors)
        assertEquals(WCButtonState.Enabled, viewModel.uiState.buttonStates?.connect)
        assertNull(viewModel.uiState.showError)
    }

    @Test
    fun loadSessionProposal_invalidOrigin_showsImpersonation() {
        every { WCDelegate.sessionProposalEvent } returns (proposal to verifyContext(Wallet.Model.Validation.INVALID))

        val viewModel = createViewModel()

        assertEquals(WCVerifyAlert.Impersonation(ORIGIN), viewModel.uiState.verifyAlert)
    }

    @Test
    fun loadSessionProposal_unknownOrigin_showsUnverified() {
        every { WCDelegate.sessionProposalEvent } returns (proposal to verifyContext(Wallet.Model.Validation.UNKNOWN))

        val viewModel = createViewModel()

        assertEquals(WCVerifyAlert.Unverified, viewModel.uiState.verifyAlert)
    }

    @Test
    fun loadSessionProposal_existingSession_noAlert() {
        every { WCDelegate.sessionProposalEvent } returns (proposal to verifyContext(Wallet.Model.Validation.INVALID))
        showExistingSession()

        val viewModel = createViewModel(topic = SESSION_TOPIC)

        assertNull(viewModel.uiState.verifyAlert)
    }
}

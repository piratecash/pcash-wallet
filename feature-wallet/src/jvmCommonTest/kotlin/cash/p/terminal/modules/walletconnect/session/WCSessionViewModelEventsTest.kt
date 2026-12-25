package cash.p.terminal.modules.walletconnect.session

import cash.p.terminal.wallet.ActiveAccountState
import com.reown.walletkit.client.Wallet
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WCSessionViewModelEventsTest : WCSessionViewModelTestBase() {

    @Test
    fun walletEvents_settlementOfOwnProposal_showsSession() = runTest {
        val viewModel = createViewModel()

        walletEvents.emit(settled(PAIRING_TOPIC, OWNER))

        assertEquals(WCButtonState.Enabled, viewModel.uiState.buttonStates?.disconnect)
    }

    @Test
    fun walletEvents_settlementOfAnotherPairingOrAccount_isIgnored() = runTest {
        val viewModel = createViewModel()

        walletEvents.emit(settled("other-pairing", OWNER))
        walletEvents.emit(settled(PAIRING_TOPIC, "other-account"))
        walletEvents.emit(settled(PAIRING_TOPIC, null))

        assertEquals(WCButtonState.Enabled, viewModel.uiState.buttonStates?.connect)
        assertEquals(WCButtonState.Hidden, viewModel.uiState.buttonStates?.disconnect)
    }

    @Test
    fun walletEvents_settlementError_concernsOnlyThePageThatApproved() = runTest {
        approveSucceeds()
        val viewModel = createViewModel()

        walletEvents.emit(Wallet.Model.SettledSessionResponse.Error("failed"))
        assertEquals(WCButtonState.Enabled, viewModel.uiState.buttonStates?.connect)

        viewModel.connect()
        walletEvents.emit(Wallet.Model.SettledSessionResponse.Error("failed"))
        assertEquals(WCButtonState.Hidden, viewModel.uiState.buttonStates?.connect)
    }

    @Test
    fun walletEvents_sessionDeleted_closesOnlyItsOwnPage() = runTest {
        showExistingSession()
        val viewModel = createViewModel(topic = SESSION_TOPIC)

        walletEvents.emit(Wallet.Model.SessionDelete.Success("other-topic", "bye"))
        walletEvents.emit(Wallet.Model.SessionDelete.Error(IllegalStateException("other session")))
        assertFalse(viewModel.uiState.closed)

        walletEvents.emit(Wallet.Model.SessionDelete.Success(SESSION_TOPIC, "bye"))
        assertTrue(viewModel.uiState.closed)
    }

    @Test
    fun activeAccount_sameAccountAfterLock_keepsPageOpen() = runTest {
        showExistingSession()
        val viewModel = createViewModel(topic = SESSION_TOPIC)

        activeAccountState.value = ActiveAccountState.NotLoaded
        activeAccountState.value = ActiveAccountState.ActiveAccount(account)

        assertFalse(viewModel.uiState.closed)
    }

    @Test
    fun activeAccount_removedByReset_closesSessionPage() = runTest {
        showExistingSession()
        val viewModel = createViewModel(topic = SESSION_TOPIC)

        activeAccountState.value = ActiveAccountState.ActiveAccount(null)

        assertTrue(viewModel.uiState.closed)
    }

    @Test
    fun activeAccount_changedWhileAwaitingSettlement_closesPage() = runTest {
        approveSucceeds()
        val viewModel = createViewModel()
        viewModel.connect()

        activeAccountState.value = ActiveAccountState.ActiveAccount(mockk { every { id } returns "other-account" })

        assertTrue(viewModel.uiState.closed)
    }

    @Test
    fun walletEvents_proposalExpired_closesOnlyItsOwnPage() = runTest {
        val viewModel = createViewModel()

        walletEvents.emit(Wallet.Model.ExpiredProposal(PAIRING_TOPIC, "other-key"))
        assertFalse(viewModel.uiState.closed)

        walletEvents.emit(Wallet.Model.ExpiredProposal(PAIRING_TOPIC, KEY))
        assertTrue(viewModel.uiState.closed)
    }
}

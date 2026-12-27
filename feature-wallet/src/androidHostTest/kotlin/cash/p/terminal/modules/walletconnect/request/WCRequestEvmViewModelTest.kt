package cash.p.terminal.modules.walletconnect.request

import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WCVerifyAlert
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WCRequestEvmViewModelTest : WCRequestEvmViewModelTestBase() {

    @Test
    fun init_kitCreationFails_sessionRequestUiIsInitial() {
        val viewModel = viewModelWithKitManager(
            accountManagerWithActiveAccount(),
            failingKitManager(IllegalStateException("key locked")),
        )

        assertEquals(SessionRequestUI.Initial, viewModel.sessionRequestUi)
    }

    @Test
    fun init_kitCreationCancelled_isNotTreatedAsFailure() {
        val viewModel = viewModelWithKitManager(
            accountManagerWithActiveAccount(),
            failingKitManager(CancellationException("cancelled")),
        )

        assertEquals(SessionRequestUI.Loading, viewModel.sessionRequestUi)
    }

    @Test(timeout = TEST_TIMEOUT_MS)
    fun init_kitCreationSuspended_returnsInLoadingState() {
        val viewModel = viewModelWithKitManager(
            accountManagerWithActiveAccount(),
            suspendedKitManager(CompletableDeferred()),
        )

        assertEquals(SessionRequestUI.Loading, viewModel.sessionRequestUi)
    }

    @Test(timeout = TEST_TIMEOUT_MS)
    fun init_kitResolvedAsynchronously_sessionRequestUiIsContent() {
        val kit = CompletableDeferred<EvmKitWrapper>()
        val viewModel = viewModelWithKitManager(accountManagerWithActiveAccount(), suspendedKitManager(kit))

        kit.complete(mockk(relaxed = true))

        assertTrue(viewModel.sessionRequestUi is SessionRequestUI.Content)
    }

    @Test(timeout = TEST_TIMEOUT_MS)
    fun init_verifyAlertResolved_contentCarriesAlert() {
        val alert = WCVerifyAlert.Impersonation("https://evil.example")
        val viewModel = viewModelWithKitManager(accountManagerWithActiveAccount(), readyKitManager(), { alert })

        assertEquals(alert, (viewModel.sessionRequestUi as SessionRequestUI.Content).verifyAlert)
    }

    @Test(timeout = TEST_TIMEOUT_MS)
    fun init_noVerifyAlert_contentPendingWithoutAlert() {
        val viewModel = viewModelWithKitManager(accountManagerWithActiveAccount(), readyKitManager())

        val content = viewModel.sessionRequestUi as SessionRequestUI.Content
        assertEquals(null, content.verifyAlert)
        assertEquals(RequestStatus.Pending, content.status)
    }

    @Test(timeout = TEST_TIMEOUT_MS)
    fun reject_storageCannotBeRead_canBeDecidedAgain() {
        val sessionManager = mockk<WCSessionManager>(relaxed = true) {
            every { startHandling(any()) } throws IllegalStateException("closed")
        }
        val viewModel = viewModelWithKitManager(
            accountManagerWithActiveAccount(), readyKitManager(), sessionManager = sessionManager
        )

        assertThrows(IllegalStateException::class.java) { runBlocking { viewModel.reject() } }

        assertEquals(RequestStatus.Pending, viewModel.status)
    }

    @Test
    fun init_anotherAccountActive_acquiresNoKit() {
        val kitManager = readyKitManager()

        val viewModel = viewModelWithKitManager(accountManagerWithActiveAccount(id = "other"), kitManager)

        assertEquals(SessionRequestUI.Initial, viewModel.sessionRequestUi)
        coVerify(exactly = 0) { kitManager.getEvmKitWrapper(any(), any()) }
    }

    @Test
    fun onCleared_kitAcquired_releasesItOnce() {
        val wrapper = mockk<EvmKitWrapper>(relaxed = true)
        val kitManager = suspendedKitManager(CompletableDeferred(wrapper))
        viewModelWithKitManager(accountManagerWithActiveAccount(), kitManager)
        coVerify(exactly = 0) { kitManager.unlink(any()) }

        clearEvmViewModels()

        coVerify(exactly = 1) { kitManager.unlink(wrapper) }
    }

    @Test
    fun onCleared_verifyAlertStillLoading_releasesKit() {
        val wrapper = mockk<EvmKitWrapper>(relaxed = true)
        val kitManager = suspendedKitManager(CompletableDeferred(wrapper))
        val alert = CompletableDeferred<WCVerifyAlert?>()
        viewModelWithKitManager(accountManagerWithActiveAccount(), kitManager, loadAlert = { alert.await() })

        clearEvmViewModels()

        coVerify(exactly = 1) { kitManager.unlink(wrapper) }
    }
}

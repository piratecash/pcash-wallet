package cash.p.terminal.shared.desktop.lock

import cash.p.terminal.shared.desktop.vault.ChangePasswordOutcome
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.wallet.PassphraseValidator
import io.horizontalsystems.core.ICurrentDateProvider
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.util.Date
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import io.mockk.every
import kotlinx.coroutines.flow.MutableStateFlow

@OptIn(ExperimentalCoroutinesApi::class)
class ChangePasswordViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val currentDateProvider = object : ICurrentDateProvider {
        override val currentDate: Date get() = Date(START + dispatcher.scheduler.currentTime)
    }
    private val passwordEmpty = MutableStateFlow(false)
    private val vault = mockk<DesktopVault> {
        every { passwordEmpty } returns this@ChangePasswordViewModelTest.passwordEmpty
    }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { vault.lockedOutUntil() } returns null
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun init_persistedLockout_showsTheTimeAndDisablesTheFormUntilItEnds() = runTest(dispatcher) {
        val until = Date(START + LOCKOUT_MS)
        coEvery { vault.lockedOutUntil() } returns until
        val viewModel = filledViewModel()
        runCurrent()
        assertEquals(until, viewModel.uiState.lockedOutUntil)
        assertFalse(viewModel.uiState.canSubmit)

        advanceTimeBy(LOCKOUT_MS + PAST_DEADLINE_MS)
        runCurrent()

        assertNull(viewModel.uiState.lockedOutUntil)
        assertTrue(viewModel.uiState.canSubmit)
    }

    @Test
    fun onChangeClick_attemptLocksOut_showsTheTimeEvenAfterEditingAField() = runTest(dispatcher) {
        val until = Date(START + LOCKOUT_MS)
        val viewModel = filledViewModel()
        runCurrent()
        coEvery { vault.changePassword(any(), any()) } returns ChangePasswordOutcome.LOCKED_OUT
        coEvery { vault.lockedOutUntil() } returns until

        viewModel.onChangeClick()
        runCurrent()
        viewModel.onCurrentPasswordChange(OLD_PASSWORD + "x")

        assertEquals(until, viewModel.uiState.lockedOutUntil)
        assertFalse(viewModel.uiState.canSubmit)
    }

    @Test
    fun canSubmit_changeWithEmptyCurrentPassword_isFalse() = runTest(dispatcher) {
        val viewModel = filledViewModel().apply { onCurrentPasswordChange("") }

        assertFalse(viewModel.uiState.canSubmit)
    }

    @Test
    fun canSubmit_changeWithEmptyNewPassword_isFalse() = runTest(dispatcher) {
        val viewModel = filledViewModel().apply {
            onNewPasswordChange("")
            onConfirmationChange("")
        }

        assertFalse(viewModel.uiState.canSubmit)
    }

    @Test
    fun canSubmit_settingFirstWithEmptyNewPassword_isFalse() = runTest(dispatcher) {
        passwordEmpty.value = true
        val viewModel = ChangePasswordViewModel(vault, PassphraseValidator(), currentDateProvider)

        assertTrue(viewModel.uiState.settingFirst)
        assertFalse(viewModel.uiState.canSubmit)
    }

    @Test
    fun onChangeClick_settingFirst_changesFromTheEmptyPassword() = runTest(dispatcher) {
        passwordEmpty.value = true
        coEvery { vault.changePassword(any(), any()) } returns ChangePasswordOutcome.SUCCESS
        val viewModel = ChangePasswordViewModel(vault, PassphraseValidator(), currentDateProvider).apply {
            onNewPasswordChange(NEW_PASSWORD)
            onConfirmationChange(NEW_PASSWORD)
        }

        viewModel.onChangeClick()
        runCurrent()

        coVerify { vault.changePassword(match { it.isEmpty() }, match { it.concatToString() == NEW_PASSWORD }) }
        assertEquals(ChangePasswordOutcome.SUCCESS, viewModel.uiState.outcome)
    }

    @Test
    fun onChangeClick_weakNewPassword_changesOnlyAfterTheWarningIsAccepted() = runTest(dispatcher) {
        coEvery { vault.changePassword(any(), any()) } returns ChangePasswordOutcome.SUCCESS
        val viewModel = filledViewModel().apply {
            onNewPasswordChange(WEAK_PASSWORD)
            onConfirmationChange(WEAK_PASSWORD)
        }

        viewModel.onChangeClick()
        runCurrent()
        assertEquals(PasswordRisk.WEAK, viewModel.riskConsent.warning?.risk)
        coVerify(exactly = 0) { vault.changePassword(any(), any()) }

        viewModel.riskConsent.onAcceptedChange(true)
        viewModel.onChangeClick()
        runCurrent()

        assertNull(viewModel.riskConsent.warning)
        coVerify { vault.changePassword(any(), match { it.concatToString() == WEAK_PASSWORD }) }
    }

    @Test
    fun onChangeClick_mismatchedFields_neitherWarnsNorChanges() = runTest(dispatcher) {
        val viewModel = filledViewModel().apply {
            onNewPasswordChange(WEAK_PASSWORD)
            onConfirmationChange(WEAK_PASSWORD + "x")
        }

        viewModel.onChangeClick()
        runCurrent()

        assertNull(viewModel.riskConsent.warning)
        coVerify(exactly = 0) { vault.changePassword(any(), any()) }
    }

    private fun filledViewModel() = ChangePasswordViewModel(vault, PassphraseValidator(), currentDateProvider).apply {
        onCurrentPasswordChange(OLD_PASSWORD)
        onNewPasswordChange(NEW_PASSWORD)
        onConfirmationChange(NEW_PASSWORD)
    }

    private companion object {
        const val START = 1_000_000L
        const val LOCKOUT_MS = 60_000L
        const val PAST_DEADLINE_MS = 1_001L
        const val OLD_PASSWORD = "Correct-horse1"
        const val NEW_PASSWORD = "Another-horse2"
        const val WEAK_PASSWORD = "horse"
    }
}

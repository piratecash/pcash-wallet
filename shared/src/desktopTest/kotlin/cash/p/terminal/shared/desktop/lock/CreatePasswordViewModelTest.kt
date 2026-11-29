package cash.p.terminal.shared.desktop.lock

import cash.p.terminal.shared.desktop.vault.CreateOutcome
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.wallet.PassphraseValidator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CreatePasswordViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val vault = mockk<DesktopVault>()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { vault.create(any()) } returns CreateOutcome.SUCCESS
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun onCreateClick_strongPassword_createsWithoutWarning() = runTest(dispatcher) {
        val viewModel = filledViewModel(STRONG_PASSWORD)

        viewModel.onCreateClick()
        runCurrent()

        assertNull(viewModel.riskConsent.warning)
        coVerify { vault.create(match { it.concatToString() == STRONG_PASSWORD }) }
    }

    @Test
    fun onCreateClick_weakPassword_warnsInsteadOfCreating() = runTest(dispatcher) {
        val viewModel = filledViewModel(WEAK_PASSWORD)

        viewModel.onCreateClick()
        runCurrent()

        assertEquals(PasswordRiskWarning(PasswordRisk.WEAK), viewModel.riskConsent.warning)
        coVerify(exactly = 0) { vault.create(any()) }
    }

    @Test
    fun onCreateClick_bothFieldsEmpty_warnsAboutNoPassword() = runTest(dispatcher) {
        val viewModel = filledViewModel("")
        assertTrue(viewModel.uiState.canSubmit)

        viewModel.onCreateClick()
        runCurrent()

        assertEquals(PasswordRiskWarning(PasswordRisk.EMPTY), viewModel.riskConsent.warning)
        coVerify(exactly = 0) { vault.create(any()) }
    }

    @Test
    fun onCreateClick_warningNotAccepted_stillDoesNotCreate() = runTest(dispatcher) {
        val viewModel = filledViewModel(WEAK_PASSWORD)
        viewModel.onCreateClick()

        viewModel.onCreateClick()
        runCurrent()

        assertEquals(PasswordRiskWarning(PasswordRisk.WEAK), viewModel.riskConsent.warning)
        coVerify(exactly = 0) { vault.create(any()) }
    }

    @Test
    fun onCreateClick_warningAccepted_createsWithTheTypedPassword() = runTest(dispatcher) {
        val viewModel = filledViewModel(WEAK_PASSWORD)
        viewModel.onCreateClick()
        viewModel.riskConsent.onAcceptedChange(true)

        viewModel.onCreateClick()
        runCurrent()

        assertNull(viewModel.riskConsent.warning)
        coVerify(exactly = 1) { vault.create(match { it.concatToString() == WEAK_PASSWORD }) }
    }

    @Test
    fun onBack_warningShown_closesItAndKeepsTheFields() = runTest(dispatcher) {
        val viewModel = filledViewModel(WEAK_PASSWORD)
        viewModel.onCreateClick()

        viewModel.riskConsent.onBack()

        assertNull(viewModel.riskConsent.warning)
        assertEquals(WEAK_PASSWORD, viewModel.uiState.password)
        assertEquals(WEAK_PASSWORD, viewModel.uiState.confirmation)
    }

    @Test
    fun canSubmit_nonLatinCharacters_isFalse() {
        assertFalse(filledViewModel("Пароль-1").uiState.canSubmit)
    }

    private fun filledViewModel(password: String) = CreatePasswordViewModel(vault, PassphraseValidator()).apply {
        onPasswordChange(password)
        onConfirmationChange(password)
        onUnderstoodChange(true)
    }

    private companion object {
        const val STRONG_PASSWORD = "Correct-horse1"
        const val WEAK_PASSWORD = "horse"
    }
}

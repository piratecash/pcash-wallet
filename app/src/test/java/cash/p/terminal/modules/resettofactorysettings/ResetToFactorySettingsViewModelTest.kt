package cash.p.terminal.modules.resettofactorysettings

import cash.p.terminal.tangem.domain.TangemConfig
import cash.p.terminal.tangem.domain.usecase.ResetToFactorySettingsUseCase
import cash.p.terminal.tangem.ui.HardwareWalletError
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import com.tangem.common.CompletionResult
import com.tangem.common.core.TangemSdkError
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ResetToFactorySettingsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val walletPublicKey = byteArrayOf(1, 2, 3)
    private val isAppLocked = MutableStateFlow(false)
    private val cardReset = CompletionResult.Success<Pair<ByteArray?, Boolean>>(walletPublicKey to true)
    private val useCase = mockk<ResetToFactorySettingsUseCase> {
        coEvery { resetPrimaryCard(any(), any()) } returns cardReset
        coEvery { resetBackupCard(any(), any()) } returns cardReset
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun resetCards_noBackupCards_finishesWithoutDialog() = runTest(dispatcher) {
        val viewModel = createViewModel(backupCards = 0)

        reset(viewModel)

        assertTrue(viewModel.uiState.value.success)
        assertNull(viewModel.uiState.value.dialog)
    }

    @Test
    fun resetCards_primaryResetWithBackupCard_asksBeforeScanningBackupCard() = runTest(dispatcher) {
        val viewModel = createViewModel(backupCards = 1)

        reset(viewModel)

        assertTrue(viewModel.uiState.value.primaryCardWasReset)
        assertEquals(ResetCardsDialog.ContinueReset, viewModel.uiState.value.dialog)
        coVerify(exactly = 0) { useCase.resetBackupCard(any(), any()) }
    }

    @Test
    fun resetCards_cardReset_opensDialogOnlyAfterScanDelay() = runTest(dispatcher) {
        val viewModel = createViewModel(backupCards = 1)

        viewModel.resetCards()
        advanceTimeBy(TangemConfig.SCAN_DELAY)
        assertTrue(viewModel.uiState.value.primaryCardWasReset)
        assertNull(viewModel.uiState.value.dialog)

        runCurrent()
        assertEquals(ResetCardsDialog.ContinueReset, viewModel.uiState.value.dialog)
    }

    @Test
    fun resetCards_appLocked_keepsDialogAndDoesNotScan() = runTest(dispatcher) {
        val viewModel = createViewModel(backupCards = 1)
        reset(viewModel)
        isAppLocked.value = true

        reset(viewModel)

        assertEquals(ResetCardsDialog.ContinueReset, viewModel.uiState.value.dialog)
        coVerify(exactly = 0) { useCase.resetBackupCard(any(), any()) }
    }

    @Test
    fun resetCards_twoBackupCards_asksBeforeEachAndFinishesAfterLast() = runTest(dispatcher) {
        val viewModel = createViewModel(backupCards = 2)
        reset(viewModel)

        reset(viewModel)

        assertEquals(ResetCardsDialog.ContinueReset, viewModel.uiState.value.dialog)
        assertEquals(2, viewModel.uiState.value.currentBackupCard)
        assertFalse(viewModel.uiState.value.success)

        reset(viewModel)

        assertNull(viewModel.uiState.value.dialog)
        assertTrue(viewModel.uiState.value.success)
        coVerify(exactly = 1) { useCase.resetBackupCard(1, walletPublicKey) }
        coVerify(exactly = 1) { useCase.resetBackupCard(2, walletPublicKey) }
    }

    @Test
    fun resetCards_foreignBackupCard_showsInterruptedDialogWithoutError() = runTest(dispatcher) {
        assertBackupFailureInterrupts(TangemSdkError.WalletNotFound())
    }

    @Test
    fun resetCards_backupScanCancelled_showsInterruptedDialogWithoutError() = runTest(dispatcher) {
        assertBackupFailureInterrupts(TangemSdkError.UserCancelled())
    }

    @Test
    fun resetCards_afterInterruption_scansSameBackupCardAgain() = runTest(dispatcher) {
        val viewModel = createViewModel(backupCards = 1)
        reset(viewModel)
        viewModel.onResetInterrupted()
        assertEquals(ResetCardsDialog.InterruptedReset, viewModel.uiState.value.dialog)

        reset(viewModel)

        coVerify(exactly = 1) { useCase.resetBackupCard(1, walletPublicKey) }
        assertTrue(viewModel.uiState.value.success)
        assertNull(viewModel.uiState.value.dialog)
    }

    @Test
    fun resetCards_primaryFails_sendsErrorWithoutDialog() = runTest(dispatcher) {
        coEvery { useCase.resetPrimaryCard(any(), any()) } returns
            CompletionResult.Failure(TangemSdkError.WalletNotFound())
        val viewModel = createViewModel(backupCards = 1)
        val errors = collectErrors(viewModel)

        reset(viewModel)

        assertEquals(listOf(HardwareWalletError.UnknownError), errors)
        assertFalse(viewModel.uiState.value.primaryCardWasReset)
        assertNull(viewModel.uiState.value.dialog)
    }

    @Test
    fun resetCards_calledTwiceDuringScan_startsOneScan() = runTest(dispatcher) {
        val scan = CompletableDeferred<CompletionResult<Pair<ByteArray?, Boolean>>>()
        coEvery { useCase.resetPrimaryCard(any(), any()) } coAnswers { scan.await() }
        val viewModel = createViewModel(backupCards = 1)

        reset(viewModel)
        reset(viewModel)
        scan.complete(cardReset)
        advanceUntilIdle()

        coVerify(exactly = 1) { useCase.resetPrimaryCard("card", false) }
        coVerify(exactly = 0) { useCase.resetBackupCard(any(), any()) }
    }

    private fun TestScope.assertBackupFailureInterrupts(error: TangemSdkError) {
        coEvery { useCase.resetBackupCard(any(), any()) } returns CompletionResult.Failure(error)
        val viewModel = createViewModel(backupCards = 1)
        val errors = collectErrors(viewModel)
        reset(viewModel)

        reset(viewModel)

        assertEquals(ResetCardsDialog.InterruptedReset, viewModel.uiState.value.dialog)
        assertEquals(1, viewModel.uiState.value.currentBackupCard)
        assertFalse(viewModel.uiState.value.success)
        assertTrue(errors.isEmpty())
    }

    private fun TestScope.collectErrors(viewModel: ResetToFactorySettingsViewModel): List<HardwareWalletError> {
        val errors = mutableListOf<HardwareWalletError>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.errorEvents.toList(errors) }
        return errors
    }

    private fun TestScope.reset(viewModel: ResetToFactorySettingsViewModel) {
        viewModel.resetCards()
        advanceUntilIdle()
    }

    private fun createViewModel(backupCards: Int) = ResetToFactorySettingsViewModel(
        resetToFactorySettingsUseCase = useCase,
        accountManager = mockk(relaxed = true),
        deletionPreflight = mockk(relaxed = true),
        hardwareCardVerificationManager = mockk { every { isAppLockedFlow } returns isAppLocked },
    ).apply {
        account = Account(
            id = "account",
            name = "Tangem",
            type = AccountType.HardwareCard(
                cardId = "card",
                backupCardsCount = backupCards,
                walletPublicKey = "AABB",
                signedHashes = 0,
            ),
            origin = AccountOrigin.Created,
            level = 0,
        )
    }
}

package cash.p.terminal.trezor.ui

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cash.p.terminal.trezor.domain.TrezorCancelledException
import cash.p.terminal.trezor.domain.usecase.ICreateTrezorWalletUseCase
import cash.p.terminal.trezor.domain.usecase.TrezorMoneroRestoreHeightProvider
import cash.p.terminal.trezor.domain.usecase.TrezorMoneroRestoreHeightResolver
import cash.p.terminal.trezorkit.TrezorNotInitializedException
import cash.p.terminal.trezorkit.TrezorUsbClaimedByOtherAppException
import cash.p.terminal.trezorkit.TrezorUsbDriverMissingException
import cash.p.terminal.trezorkit.TrezorUsbOsAccessDeniedException
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException.Problem
import io.horizontalsystems.core.Translator
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.jetbrains.compose.resources.StringResource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TrezorWalletViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val viewModelStore = ViewModelStore()
    private val heightResolver = mockk<TrezorMoneroRestoreHeightResolver>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } answers { firstArg<StringResource>().key }
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        Dispatchers.resetMain()
        unmockkObject(Translator)
    }

    @Test
    fun connectTrezor_osAccessDenied_showsPromptAndOpensUdevInstructions() = runTest(dispatcher) {
        assertOsSetupPrompt(
            DesktopUsbSetupException(Problem.OsAccessDenied, TrezorUsbOsAccessDeniedException()),
            "https://trezor.io/guides/trezorctl/udev-rules",
        )
    }

    @Test
    fun connectTrezor_driverMissing_showsPromptAndOpensZadig() = runTest(dispatcher) {
        assertOsSetupPrompt(
            DesktopUsbSetupException(Problem.DriverMissing, TrezorUsbDriverMissingException()),
            "https://zadig.akeo.ie/",
        )
    }

    @Test
    fun connectTrezor_claimedByOtherApp_showsBusyTextWithoutPrompt() = runTest(dispatcher) {
        val viewModel = viewModel {
            throw DesktopUsbSetupException(Problem.ClaimedByOtherApp, TrezorUsbClaimedByOtherAppException())
        }

        viewModel.connectTrezor()

        assertNull(viewModel.uiState.osSetupProblem)
        assertEquals(TrezorSideEffect.ShowError("trezor_usb_claimed_by_other_app"), viewModel.sideEffects.first())
    }

    @Test
    fun dismissSetupPrompt_osSetupPromptShown_hidesIt() = runTest(dispatcher) {
        val viewModel = viewModel {
            throw DesktopUsbSetupException(Problem.OsAccessDenied, TrezorUsbOsAccessDeniedException())
        }
        viewModel.connectTrezor()

        viewModel.dismissSetupPrompt()

        assertNull(viewModel.uiState.osSetupProblem)
    }

    @Test
    fun connectTrezor_success_keepsLoadingUntilWalletCreationCompletes() = runTest(dispatcher) {
        val completion = CompletableDeferred<Unit>()
        val viewModel = viewModel { completion.await() }

        viewModel.connectTrezor()

        assertTrue(viewModel.uiState.loading)
        completion.complete(Unit)

        assertFalse(viewModel.uiState.loading)
        assertTrue(viewModel.uiState.success)
    }

    @Test
    fun connectTrezor_notInitialized_clearsLoadingAndShowsSetupPrompt() = runTest(dispatcher) {
        val completion = CompletableDeferred<Unit>()
        val viewModel = viewModel {
            completion.await()
            throw TrezorNotInitializedException("Not initialized")
        }

        viewModel.connectTrezor()

        assertTrue(viewModel.uiState.loading)
        completion.complete(Unit)

        assertFalse(viewModel.uiState.loading)
        assertTrue(viewModel.uiState.showNotInitialized)
        assertFalse(viewModel.uiState.success)
    }

    @Test
    fun connectTrezor_userCancellation_clearsLoadingWithoutSuccessOrPrompt() = runTest(dispatcher) {
        val completion = CompletableDeferred<Unit>()
        val viewModel = viewModel {
            completion.await()
            throw TrezorCancelledException()
        }

        viewModel.connectTrezor()

        assertTrue(viewModel.uiState.loading)
        completion.complete(Unit)

        assertFalse(viewModel.uiState.loading)
        assertFalse(viewModel.uiState.success)
        assertFalse(viewModel.uiState.showNotInitialized)
    }

    @Test
    fun connectTrezor_failure_clearsLoadingWithoutSuccessOrPrompt() = runTest(dispatcher) {
        val completion = CompletableDeferred<Unit>()
        val viewModel = viewModel {
            completion.await()
            error("failed")
        }

        viewModel.connectTrezor()

        assertTrue(viewModel.uiState.loading)
        completion.complete(Unit)

        assertFalse(viewModel.uiState.loading)
        assertFalse(viewModel.uiState.success)
        assertFalse(viewModel.uiState.showNotInitialized)
    }

    @Test
    fun connectTrezor_duplicateInvocation_doesNotCancelOrRestartActiveOperation() = runTest(dispatcher) {
        val completion = CompletableDeferred<Unit>()
        var invocationCount = 0
        val viewModel = viewModel {
            invocationCount += 1
            completion.await()
        }

        viewModel.connectTrezor()
        viewModel.connectTrezor()

        assertTrue(viewModel.uiState.loading)
        assertEquals(1, invocationCount)
        completion.complete(Unit)

        assertFalse(viewModel.uiState.loading)
        assertTrue(viewModel.uiState.success)
        assertEquals(1, invocationCount)
    }

    @Test
    fun connectTrezor_viewModelCleared_cancelsWalletCreation() = runTest(dispatcher) {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val viewModel = viewModel {
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }

        viewModel.connectTrezor()
        started.await()

        assertTrue(viewModel.uiState.loading)
        viewModelStore.clear()
        cancelled.await()
        assertFalse(viewModel.uiState.loading)
    }

    @Test
    fun connectTrezor_restoreHeightRequested_showsUnselectedChoiceWithoutSpinner() =
        runTest(dispatcher) {
            val viewModel = viewModel { provider ->
                provider.getRestoreHeight()
            }

            viewModel.connectTrezor()

            assertFalse(viewModel.uiState.loading)
            assertTrue(viewModel.uiState.moneroRestore.visible)
            assertEquals(null, viewModel.uiState.moneroRestore.mode)
            assertFalse(viewModel.uiState.moneroRestore.canSubmit)
            assertFalse(viewModel.uiState.success)
        }

    @Test
    fun submitMoneroRestore_newWallet_usesTodayHeightAndResumesCreation() =
        runTest(dispatcher) {
            val resolvedHeight = CompletableDeferred<Long>()
            val finishCreation = CompletableDeferred<Unit>()
            io.mockk.every { heightResolver.getTodayHeight() } returns RESTORE_HEIGHT
            val viewModel = viewModel { provider ->
                resolvedHeight.complete(provider.getRestoreHeight())
                finishCreation.await()
            }
            viewModel.connectTrezor()

            viewModel.selectMoneroRestoreMode(TrezorMoneroRestoreMode.NewWallet)
            assertTrue(viewModel.uiState.moneroRestore.canSubmit)
            viewModel.submitMoneroRestore()

            assertEquals(RESTORE_HEIGHT, resolvedHeight.await())
            assertFalse(viewModel.uiState.moneroRestore.visible)
            assertTrue(viewModel.uiState.loading)
            finishCreation.complete(Unit)
            assertTrue(viewModel.uiState.success)
        }

    @Test
    fun submitMoneroRestore_newWalletWithoutAutomaticHeight_keepsPromptAndShowsError() =
        runTest(dispatcher) {
            io.mockk.every { heightResolver.getTodayHeight() } returns -1L
            val viewModel = viewModel { provider ->
                provider.getRestoreHeight()
            }
            viewModel.connectTrezor()
            viewModel.selectMoneroRestoreMode(TrezorMoneroRestoreMode.NewWallet)

            viewModel.submitMoneroRestore()

            assertTrue(viewModel.uiState.moneroRestore.visible)
            assertTrue(viewModel.uiState.moneroRestore.automaticHeightUnavailable)
            assertFalse(viewModel.uiState.moneroRestore.invalidHeight)
            assertFalse(viewModel.uiState.loading)
            assertFalse(viewModel.uiState.success)
        }

    @Test
    fun submitMoneroRestore_existingWalletWithInvalidHeight_keepsPromptAndShowsError() =
        runTest(dispatcher) {
            io.mockk.every { heightResolver.resolve("not-a-height") } returns -1L
            val viewModel = viewModel { provider ->
                provider.getRestoreHeight()
            }
            viewModel.connectTrezor()
            viewModel.selectMoneroRestoreMode(TrezorMoneroRestoreMode.ExistingWallet)
            viewModel.setMoneroRestoreHeight("not-a-height")

            viewModel.submitMoneroRestore()

            assertTrue(viewModel.uiState.moneroRestore.visible)
            assertTrue(viewModel.uiState.moneroRestore.invalidHeight)
            assertFalse(viewModel.uiState.loading)
            assertFalse(viewModel.uiState.success)
        }

    @Test
    fun submitMoneroRestore_existingWalletWithValidHeight_resumesCreation() =
        runTest(dispatcher) {
            val resolvedHeight = CompletableDeferred<Long>()
            val finishCreation = CompletableDeferred<Unit>()
            io.mockk.every { heightResolver.resolve("2020-01-01") } returns RESTORE_HEIGHT
            val viewModel = viewModel { provider ->
                resolvedHeight.complete(provider.getRestoreHeight())
                finishCreation.await()
            }
            viewModel.connectTrezor()
            viewModel.selectMoneroRestoreMode(TrezorMoneroRestoreMode.ExistingWallet)
            viewModel.setMoneroRestoreHeight("2020-01-01")

            viewModel.submitMoneroRestore()

            assertEquals(RESTORE_HEIGHT, resolvedHeight.await())
            assertFalse(viewModel.uiState.moneroRestore.visible)
            assertTrue(viewModel.uiState.loading)
            finishCreation.complete(Unit)
            assertTrue(viewModel.uiState.success)
        }

    @Test
    fun connectTrezor_viewModelClearedWhileRestoreChoiceVisible_cancelsRequest() =
        runTest(dispatcher) {
            val cancelled = CompletableDeferred<Unit>()
            val viewModel = viewModel { provider ->
                try {
                    provider.getRestoreHeight()
                } finally {
                    cancelled.complete(Unit)
                }
            }
            viewModel.connectTrezor()
            assertTrue(viewModel.uiState.moneroRestore.visible)

            viewModelStore.clear()

            cancelled.await()
            assertFalse(viewModel.uiState.loading)
        }

    private suspend fun assertOsSetupPrompt(failure: DesktopUsbSetupException, url: String) {
        val viewModel = viewModel { throw failure }

        viewModel.connectTrezor()
        assertEquals(failure.problem, viewModel.uiState.osSetupProblem)
        viewModel.openSetupGuide()

        assertNull(viewModel.uiState.osSetupProblem)
        assertEquals(TrezorSideEffect.OpenUrl(url), viewModel.sideEffects.first())
    }

    private fun viewModel(block: suspend (TrezorMoneroRestoreHeightProvider) -> Unit): TrezorWalletViewModel {
        val useCase = object : ICreateTrezorWalletUseCase {
            override suspend fun invoke(
                accountName: String,
                moneroRestoreHeightProvider: TrezorMoneroRestoreHeightProvider,
            ): AccountType.TrezorDevice {
                block(moneroRestoreHeightProvider)
                return mockk<AccountType.TrezorDevice>()
            }
        }
        return TrezorWalletViewModel(
            accountName = "Trezor",
            createTrezorWalletUseCase = useCase,
            moneroRestoreHeightResolver = heightResolver,
        ).let { viewModel ->
            // ViewModelStore.put is restricted and absent at runtime on desktop; the provider registers it instead.
            val factory = viewModelFactory { initializer { viewModel } }
            ViewModelProvider.create(viewModelStore, factory)["test-vm", TrezorWalletViewModel::class]
        }
    }

    private companion object {
        const val RESTORE_HEIGHT = 3_529_956L
    }
}

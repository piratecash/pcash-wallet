package cash.p.terminal.trezor.ui

import cash.p.terminal.core.managers.MoneroTrezorReadiness
import cash.p.terminal.trezor.domain.usecase.ICreateTrezorWalletUseCase
import cash.p.terminal.trezor.domain.usecase.TrezorMoneroRestoreHeightProvider
import cash.p.terminal.trezor.domain.usecase.TrezorMoneroRestoreHeightResolver
import cash.p.terminal.trezorkit.TrezorUsbClaimedByOtherAppException
import cash.p.terminal.trezorkit.TrezorUsbOsAccessDeniedException
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException.Problem
import io.horizontalsystems.core.Translator
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.jetbrains.compose.resources.StringResource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** Safe 5 onboarding re-acquires USB for Monero after the restore-height prompt; that failure arrives wrapped. */
@OptIn(ExperimentalCoroutinesApi::class)
class TrezorWalletViewModelMoneroFailureTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val readiness = MoneroTrezorReadiness(mockk())
    private val heightResolver = mockk<TrezorMoneroRestoreHeightResolver> {
        every { getTodayHeight() } returns RESTORE_HEIGHT
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } answers { firstArg<StringResource>().key }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkObject(Translator)
    }

    @Test
    fun connectTrezor_moneroAcquisitionClaimedByOtherApp_showsBusyText() = runTest(dispatcher) {
        val viewModel = failingAfterRestoreHeight(TrezorUsbClaimedByOtherAppException())

        assertNull(viewModel.uiState.osSetupProblem)
        assertEquals(TrezorSideEffect.ShowError("trezor_usb_claimed_by_other_app"), viewModel.sideEffects.first())
    }

    @Test
    fun connectTrezor_moneroAcquisitionOsAccessDenied_showsSetupPrompt() = runTest(dispatcher) {
        val viewModel = failingAfterRestoreHeight(TrezorUsbOsAccessDeniedException())

        assertEquals(Problem.OsAccessDenied, viewModel.uiState.osSetupProblem)
    }

    private fun failingAfterRestoreHeight(usbFailure: Exception): TrezorWalletViewModel {
        val useCase = object : ICreateTrezorWalletUseCase {
            override suspend fun invoke(
                accountName: String,
                moneroRestoreHeightProvider: TrezorMoneroRestoreHeightProvider,
            ): AccountType.TrezorDevice {
                moneroRestoreHeightProvider.getRestoreHeight()
                throw readiness.hardwareFailure(usbFailure)
            }
        }
        return TrezorWalletViewModel("Trezor", useCase, heightResolver).apply {
            connectTrezor()
            selectMoneroRestoreMode(TrezorMoneroRestoreMode.NewWallet)
            submitMoneroRestore()
        }
    }

    private companion object {
        const val RESTORE_HEIGHT = 3_529_956L
    }
}

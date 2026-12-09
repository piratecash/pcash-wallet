package cash.p.terminal.trezor.client

import cash.p.terminal.trezorkit.TrezorUsbClaimedByOtherAppException
import cash.p.terminal.trezorkit.TrezorUsbDriverMissingException
import cash.p.terminal.trezorkit.TrezorUsbInterfaceUnavailableException
import cash.p.terminal.trezorkit.TrezorUsbOpenFailedException
import cash.p.terminal.trezorkit.TrezorUsbOsAccessDeniedException
import cash.p.terminal.trezorkit.TrezorUsbPermissionDeniedException
import cash.p.terminal.trezorkit.transport.TrezorUsbCoordinator
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException.Problem
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class DesktopUsbSetupFailuresTest {

    @Test
    fun toDesktopUsbSetupExceptionOrNull_desktopSubclasses_carryProblemAndKitCause() {
        mapOf(
            TrezorUsbOsAccessDeniedException() to Problem.OsAccessDenied,
            TrezorUsbDriverMissingException() to Problem.DriverMissing,
            TrezorUsbClaimedByOtherAppException() to Problem.ClaimedByOtherApp,
        ).forEach { (kitError, problem) ->
            val carrier = kitError.toDesktopUsbSetupExceptionOrNull()

            assertEquals(problem, carrier?.problem)
            assertSame(kitError, carrier?.cause)
        }
    }

    @Test
    fun toDesktopUsbSetupExceptionOrNull_baseClasses_returnsNull() {
        listOf(
            TrezorUsbPermissionDeniedException(),
            TrezorUsbOpenFailedException(),
            TrezorUsbInterfaceUnavailableException(),
        ).forEach { assertNull(it.toString(), it.toDesktopUsbSetupExceptionOrNull()) }
    }

    @Test
    fun connect_claimedByOtherApp_throwsCarrierWithKitCause() = runTest {
        val kitError = TrezorUsbClaimedByOtherAppException()

        val error = runCatching { provider(kitError).connect { } }.exceptionOrNull() as DesktopUsbSetupException

        assertEquals(Problem.ClaimedByOtherApp, error.problem)
        assertSame(kitError, error.cause)
    }

    @Test
    fun connect_baseKitFailure_rethrowsItUnchanged() = runTest {
        val kitError = TrezorUsbInterfaceUnavailableException()

        val error = runCatching { provider(kitError).connect { } }.exceptionOrNull()

        assertSame(kitError, error)
    }

    private fun provider(failure: Exception): UsbTrezorClientProvider {
        val coordinator = mockk<TrezorUsbCoordinator> {
            coEvery { withTransport<Unit>(any()) } throws failure
        }
        return UsbTrezorClientProvider(coordinator, mockk(), mockk())
    }
}

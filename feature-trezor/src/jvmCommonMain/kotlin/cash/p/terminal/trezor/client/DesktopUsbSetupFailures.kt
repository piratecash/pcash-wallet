package cash.p.terminal.trezor.client

import cash.p.terminal.trezorkit.TrezorUsbClaimedByOtherAppException
import cash.p.terminal.trezorkit.TrezorUsbDriverMissingException
import cash.p.terminal.trezorkit.TrezorUsbOsAccessDeniedException
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException.Problem

/** Only the desktop libusb backend throws these kit exceptions. */
fun Throwable.toDesktopUsbSetupExceptionOrNull(): DesktopUsbSetupException? {
    val problem = when (this) {
        is TrezorUsbOsAccessDeniedException -> Problem.OsAccessDenied
        is TrezorUsbDriverMissingException -> Problem.DriverMissing
        is TrezorUsbClaimedByOtherAppException -> Problem.ClaimedByOtherApp
        else -> return null
    }
    return DesktopUsbSetupException(problem, this)
}

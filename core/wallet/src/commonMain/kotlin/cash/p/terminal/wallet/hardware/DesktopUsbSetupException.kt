package cash.p.terminal.wallet.hardware

import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ledger_connect_failed
import cash.p.terminal.resources.ledger_usb_claimed_by_other_app
import cash.p.terminal.resources.ledger_usb_os_access_denied
import cash.p.terminal.resources.trezor_usb_claimed_by_other_app
import cash.p.terminal.resources.trezor_usb_driver_missing
import cash.p.terminal.resources.trezor_usb_os_access_denied
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.findCauseOfType
import org.jetbrains.compose.resources.StringResource

/** A desktop USB failure the user fixes outside the app; its text travels with it through every display path. */
class DesktopUsbSetupException(
    val problem: Problem,
    cause: Throwable,
    val vendor: HardwareVendor = HardwareVendor.Trezor,
) : HardwareSigningException(problem.name, cause) {

    enum class Problem {
        OsAccessDenied,
        DriverMissing,
        ClaimedByOtherApp,
        ;

        fun messageRes(vendor: HardwareVendor): StringResource = when (vendor) {
            HardwareVendor.Trezor -> when (this) {
                OsAccessDenied -> Res.string.trezor_usb_os_access_denied
                DriverMissing -> Res.string.trezor_usb_driver_missing
                ClaimedByOtherApp -> Res.string.trezor_usb_claimed_by_other_app
            }
            HardwareVendor.Ledger -> when (this) {
                OsAccessDenied -> Res.string.ledger_usb_os_access_denied
                ClaimedByOtherApp -> Res.string.ledger_usb_claimed_by_other_app
                DriverMissing -> Res.string.ledger_connect_failed
            }
        }
    }

    val messageRes: StringResource
        get() = problem.messageRes(vendor)

    override val message: String
        get() = Translator.getString(messageRes)
}

fun Throwable.findDesktopUsbSetupException(): DesktopUsbSetupException? = findCauseOfType()

package cash.p.terminal.wallet.hardware

import cash.p.terminal.resources.Res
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
) : HardwareSigningException(problem.name, cause) {

    enum class Problem(val messageRes: StringResource) {
        OsAccessDenied(Res.string.trezor_usb_os_access_denied),
        DriverMissing(Res.string.trezor_usb_driver_missing),
        ClaimedByOtherApp(Res.string.trezor_usb_claimed_by_other_app),
    }

    val messageRes: StringResource
        get() = problem.messageRes

    override val message: String
        get() = Translator.getString(messageRes)
}

fun Throwable.findDesktopUsbSetupException(): DesktopUsbSetupException? = findCauseOfType()

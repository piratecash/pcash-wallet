package cash.p.terminal.wallet.hardware

import cash.p.terminal.resources.Res
import cash.p.terminal.resources.hardware_unlock_device_to_sync
import io.horizontalsystems.core.Translator

/** The device auto-locked; its confirmed session resumes once the user unlocks it. */
class HardwareDeviceLockedException(cause: Throwable? = null) : HardwareSigningException("Device locked", cause) {
    override val message: String
        get() = Translator.getString(Res.string.hardware_unlock_device_to_sync)
}

package cash.p.terminal.core.managers

import cash.p.terminal.trezor.usb.LibUsbDevice
import cash.p.terminal.trezor.usb.LibUsbTrezorBackend
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Trezor plug and unplug events from libusb polling; the first sample is only the starting point. */
class LibUsbTrezorAttachments(private val backend: LibUsbTrezorBackend) : TrezorAttachments {
    override val attached: Flow<Unit> = changes { before, now -> !before.containsAll(now) }

    override val detached: Flow<Unit> = changes { before, now -> !now.containsAll(before) }

    private fun changes(happened: (before: Set<LibUsbDevice>, now: Set<LibUsbDevice>) -> Boolean): Flow<Unit> =
        flow {
            var before: Set<LibUsbDevice>? = null
            backend.observeAttachedTrezors().collect { now ->
                if (before?.let { happened(it, now) } == true) emit(Unit)
                before = now
            }
        }
}

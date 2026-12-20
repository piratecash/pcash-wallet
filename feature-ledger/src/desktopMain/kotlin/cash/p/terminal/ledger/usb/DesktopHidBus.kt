package cash.p.terminal.ledger.usb

import cash.p.terminal.ledgerkit.transport.DesktopHidLedger
import cash.p.terminal.ledgerkit.transport.DesktopLedgerDevice
import cash.p.terminal.ledgerkit.transport.DesktopOpenedLedger

internal interface DesktopHidBus {
    fun attachedDevices(): List<DesktopLedgerDevice>
    fun openSingle(): DesktopOpenedLedger
}

internal object NativeDesktopHidBus : DesktopHidBus {
    override fun attachedDevices(): List<DesktopLedgerDevice> = DesktopHidLedger.attachedDevices()
    override fun openSingle(): DesktopOpenedLedger = DesktopHidLedger.openSingle()
}

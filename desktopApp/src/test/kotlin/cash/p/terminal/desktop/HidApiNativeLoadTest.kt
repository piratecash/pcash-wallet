package cash.p.terminal.desktop

import cash.p.terminal.ledgerkit.transport.DesktopHidLedger
import cash.p.terminal.ledgerkit.transport.DesktopLedgerDevice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HidApiNativeLoadTest {

    @Test
    fun attachedDevicesLoadsBundledHidapiWithoutUnpacking() {
        assertEquals("true", System.getProperty("jna.nounpack"))

        val devices: List<DesktopLedgerDevice> = DesktopHidLedger.attachedDevices()
        assertTrue(devices.all { it.path.isNotBlank() })
    }
}

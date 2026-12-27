package cash.p.terminal.ledger.ui

import cash.p.terminal.ledger.domain.LedgerWaitReason
import cash.p.terminal.ledgerkit.apdu.LedgerException
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ledger_device_request_wait
import cash.p.terminal.resources.ledger_multiple_devices
import cash.p.terminal.resources.ledger_sync_finishing_wait
import cash.p.terminal.resources.ledger_usb_claimed_by_other_app
import cash.p.terminal.resources.ledger_usb_os_access_denied
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException.Problem
import cash.p.terminal.wallet.hardware.HardwareVendor
import io.horizontalsystems.core.Translator
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.jetbrains.compose.resources.StringResource
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LedgerErrorTextTest {

    @BeforeTest
    fun setUp() {
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } answers { firstArg<StringResource>().key }
    }

    @AfterTest
    fun tearDown() = unmockkObject(Translator)

    @Test
    fun ledgerErrorResOrNull_desktopSetupExceptions_returnLedgerResources() {
        val accessDenied = DesktopUsbSetupException(Problem.OsAccessDenied, RuntimeException(), HardwareVendor.Ledger)
        val claimed = DesktopUsbSetupException(Problem.ClaimedByOtherApp, RuntimeException(), HardwareVendor.Ledger)

        assertEquals(Res.string.ledger_usb_os_access_denied, ledgerErrorResOrNull(accessDenied))
        assertEquals(Res.string.ledger_usb_claimed_by_other_app, ledgerErrorResOrNull(claimed))
        assertEquals(Res.string.ledger_usb_claimed_by_other_app, ledgerErrorResOrNull(IllegalStateException(claimed)))
    }

    @Test
    fun ledgerErrorResOrNull_trezorDesktopSetupException_returnsNull() {
        val trezorClaimed = DesktopUsbSetupException(
            Problem.ClaimedByOtherApp,
            RuntimeException(),
            HardwareVendor.Trezor,
        )

        assertNull(ledgerErrorResOrNull(trezorClaimed))
        assertNull(ledgerErrorMessageOrNull(trezorClaimed))
    }

    @Test
    fun ledgerErrorResOrNull_multipleDevicesDirectAndWrapped_returnsMultipleDevicesResource() {
        val direct = LedgerException.MultipleDevices()
        val wrapped = IllegalStateException("start failed", direct)

        assertEquals(Res.string.ledger_multiple_devices, ledgerErrorResOrNull(direct))
        assertEquals(Res.string.ledger_multiple_devices, ledgerErrorResOrNull(wrapped))
    }

    @Test
    fun waitReasonMessageRes_mapsSyncAndDeviceRequest() {
        assertEquals(Res.string.ledger_sync_finishing_wait, LedgerWaitReason.Sync.messageRes)
        assertEquals(Res.string.ledger_device_request_wait, LedgerWaitReason.DeviceRequest.messageRes)
    }
}

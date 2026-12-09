package cash.p.terminal.core.managers

import cash.p.terminal.trezor.usb.LibUsbDevice
import cash.p.terminal.trezor.usb.LibUsbTrezorBackend
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LibUsbTrezorAttachmentsTest {
    private val first = LibUsbDevice(vendorId = 0x1209, productId = 0x53c1, location = "1-1", address = 1)
    private val second = first.copy(location = "1-2")

    @Test
    fun attached_devicesAppearAfterTheFirstSample_emitsOncePerSampleWithNewDevices() = runTest {
        val attachments = attachments(setOf(first), setOf(first, second), setOf(second), emptySet(), setOf(first))

        assertEquals(2, attachments.attached.toList().size)
    }

    @Test
    fun detached_devicesDisappear_emitsOncePerSampleWithMissingDevices() = runTest {
        val attachments = attachments(setOf(first), setOf(first, second), setOf(second), emptySet(), setOf(first))

        assertEquals(2, attachments.detached.toList().size)
    }

    @Test
    fun attached_trezorAlreadyPluggedAtStart_emitsNothing() = runTest {
        assertEquals(0, attachments(setOf(first)).attached.toList().size)
    }

    @Test
    fun detachedAndAttached_replugOnTheSamePortBetweenSamples_emitOnceEach() = runTest {
        val replugged = first.copy(address = first.address + 1)
        val attachments = attachments(setOf(first), setOf(replugged))

        assertEquals(1, attachments.detached.toList().size)
        assertEquals(1, attachments.attached.toList().size)
    }

    private fun attachments(vararg samples: Set<LibUsbDevice>): LibUsbTrezorAttachments {
        val backend = mockk<LibUsbTrezorBackend> {
            every { observeAttachedTrezors() } returns flowOf(*samples)
        }
        return LibUsbTrezorAttachments(backend)
    }
}

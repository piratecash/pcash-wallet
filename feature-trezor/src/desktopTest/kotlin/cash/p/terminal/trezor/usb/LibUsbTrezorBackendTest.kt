package cash.p.terminal.trezor.usb

import cash.p.terminal.trezorkit.TrezorUsbClaimedByOtherAppException
import cash.p.terminal.trezorkit.TrezorUsbDisconnectedException
import cash.p.terminal.trezorkit.TrezorUsbDriverMissingException
import cash.p.terminal.trezorkit.TrezorUsbOpenFailedException
import cash.p.terminal.trezorkit.TrezorUsbOperationTimeoutException
import cash.p.terminal.trezorkit.TrezorUsbOsAccessDeniedException
import cash.p.terminal.trezorkit.TrezorUsbShortPacketException
import cash.p.terminal.trezorkit.TrezorUsbStaleChannelException
import cash.p.terminal.trezorkit.transport.TrezorUsbCoordinator
import cash.p.terminal.trezorkit.transport.TrezorUsbTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.usb4java.LibUsb
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.seconds

class LibUsbTrezorBackendTest {

    private val handle = FakeLibUsbHandle()
    private val bus = FakeLibUsbBus(handle)

    @Test
    fun toOpenFailure_codeStageAndOs_mapsToDesktopException() {
        fun map(code: Int, stage: LibUsbOpenStage, os: HostOs) = LibUsbCallException(code).toOpenFailure(stage, os)

        assertTrue(map(LibUsb.ERROR_ACCESS, LibUsbOpenStage.Open, HostOs.Linux) is TrezorUsbOsAccessDeniedException)
        assertTrue(map(LibUsb.ERROR_ACCESS, LibUsbOpenStage.Claim, HostOs.Linux) is TrezorUsbOsAccessDeniedException)
        assertTrue(
            map(LibUsb.ERROR_NOT_SUPPORTED, LibUsbOpenStage.Open, HostOs.Windows) is TrezorUsbDriverMissingException
        )
        assertTrue(map(LibUsb.ERROR_BUSY, LibUsbOpenStage.Claim, HostOs.Linux) is TrezorUsbClaimedByOtherAppException)
        assertTrue(map(LibUsb.ERROR_ACCESS, LibUsbOpenStage.Claim, HostOs.MacOs) is TrezorUsbClaimedByOtherAppException)
        assertTrue(map(LibUsb.ERROR_NO_DEVICE, LibUsbOpenStage.Open, HostOs.MacOs) is TrezorUsbDisconnectedException)
        listOf(
            map(LibUsb.ERROR_ACCESS, LibUsbOpenStage.Open, HostOs.MacOs),
            map(LibUsb.ERROR_ACCESS, LibUsbOpenStage.Open, HostOs.Windows),
            map(LibUsb.ERROR_ACCESS, LibUsbOpenStage.Claim, HostOs.Windows),
            map(LibUsb.ERROR_NOT_SUPPORTED, LibUsbOpenStage.Open, HostOs.Linux),
            map(LibUsb.ERROR_IO, LibUsbOpenStage.Open, HostOs.Windows),
        ).forEach { failure ->
            assertEquals(TrezorUsbOpenFailedException::class, failure::class)
        }
    }

    @Test
    fun open_claimRejected_closesHandleAndThrowsMappedFailure() {
        handle.claimFailure = LibUsb.ERROR_ACCESS
        val transport = backend(HostOs.MacOs).createTransport(trezor)

        val failure = runCatching { runBlocking { transport.open() } }.exceptionOrNull()

        assertTrue(failure is TrezorUsbClaimedByOtherAppException)
        assertEquals(listOf("close"), handle.events)
    }

    @Test
    fun open_noInterfaceWithEndpointPair_closesHandleAndThrowsOpenFailed() {
        handle.interfaces =
            listOf(LibUsbInterface(0, VENDOR_CLASS, listOf(LibUsbEndpoint(IN_ADDRESS, TRANSFER_INTERRUPT))))
        val transport = backend().createTransport(trezor)

        val failure = runCatching { runBlocking { transport.open() } }.exceptionOrNull()

        assertEquals(TrezorUsbOpenFailedException::class, failure?.let { it::class })
        assertEquals(listOf("close"), handle.events)
    }

    @Test
    fun open_deviceGoneBeforeOpen_throwsDisconnected() {
        bus.openFailure = LibUsb.ERROR_NO_DEVICE
        val transport = backend().createTransport(trezor)

        val failure = runCatching { runBlocking { transport.open() } }.exceptionOrNull()

        assertTrue(failure is TrezorUsbDisconnectedException)
    }

    @Test
    fun readPacket_shortTransfer_throwsShortPacket() {
        handle.transferResult = LibUsbTransfer(LibUsb.SUCCESS, PACKET_SIZE - 1)
        val channel = openTransport().rawChannel()

        assertTrue(runCatching { channel.readPacket() }.exceptionOrNull() is TrezorUsbShortPacketException)
    }

    @Test
    fun readPacket_completedEmptyTransfer_throwsShortPacket() {
        handle.transferResult = LibUsbTransfer(LibUsb.SUCCESS, 0)
        val channel = openTransport().rawChannel()

        val failure = runCatching { channel.readPacket(System.nanoTime() + READ_DEADLINE_NANOS) }.exceptionOrNull()

        assertTrue(failure is TrezorUsbShortPacketException)
    }

    @Test
    fun writePacket_timedOutWithNothingSent_throwsOperationTimeoutAfterOneWrite() {
        handle.transferResult = LibUsbTransfer(LibUsb.ERROR_TIMEOUT, 0)
        val channel = openTransport().rawChannel()

        val failure = runCatching { channel.writePacket(ByteArray(PACKET_SIZE)) }.exceptionOrNull()

        assertTrue(failure is TrezorUsbOperationTimeoutException)
        assertEquals(1, handle.outbound.size)
    }

    @Test
    fun readPacket_quietDeviceFiniteDeadline_timesOutFromOriginalDeadline() {
        handle.transferResult = LibUsbTransfer(LibUsb.ERROR_TIMEOUT, 0)
        val channel = openTransport().rawChannel()
        var failure: Throwable? = null
        val startNanos = System.nanoTime()

        val reader = thread {
            failure = runCatching { channel.readPacket(startNanos + READ_DEADLINE_NANOS) }.exceptionOrNull()
        }
        reader.join(JOIN_TIMEOUT_MS)
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)

        assertTrue(failure is TrezorUsbOperationTimeoutException)
        assertTrue(elapsedMs >= READ_DEADLINE_MS - DEADLINE_TOLERANCE_MS)
        assertTrue(handle.readTimeoutsMs.all { it in 1..MAX_POLL_MS })
        assertTrue(handle.readTimeoutsMs.sum() <= READ_DEADLINE_MS + DEADLINE_TOLERANCE_MS)
    }

    @Test
    fun readPacket_readerInterruptedWhilePolling_stops() {
        handle.transferResult = LibUsbTransfer(LibUsb.ERROR_TIMEOUT, 0)
        val channel = openTransport().rawChannel()
        var failure: Throwable? = null
        val reader = thread { failure = runCatching { channel.readPacket() }.exceptionOrNull() }
        handle.awaitTransferStarted()

        reader.interrupt()
        reader.join(JOIN_TIMEOUT_MS)

        assertFalse(reader.isAlive)
        assertTrue(failure is InterruptedException)
    }

    @Test
    fun readPacket_deviceGone_throwsDisconnected() {
        handle.transferResult = LibUsbTransfer(LibUsb.ERROR_NO_DEVICE, 0)
        val channel = openTransport().rawChannel()

        assertTrue(runCatching { channel.readPacket() }.exceptionOrNull() is TrezorUsbDisconnectedException)
    }

    @Test
    fun close_transferBlocked_returnsOnlyAfterTransferWithOneNativeClose() {
        val transport = openTransport()
        val channel = transport.rawChannel()
        handle.blockTransfers = true
        var readFailure: Throwable? = null
        val reader = thread { readFailure = runCatching { channel.readPacket() }.exceptionOrNull() }
        handle.awaitTransferStarted()

        val closer = thread { transport.close() }
        closer.join(BLOCKED_CHECK_MS)
        assertTrue(closer.isAlive)
        assertFalse("close" in handle.events)

        handle.finishTransfer()
        closer.join(JOIN_TIMEOUT_MS)
        reader.join(JOIN_TIMEOUT_MS)
        transport.close()

        assertFalse(closer.isAlive)
        assertEquals(listOf("claim", "transfer-end", "close"), handle.events)
        assertTrue(readFailure is TrezorUsbDisconnectedException)
    }

    @Test
    fun cancel_concurrentWithClose_closesOnceAfterTransferAndRejectsLaterTransfers() {
        val transport = openTransport()
        val channel = transport.rawChannel()
        handle.blockTransfers = true
        val reader = thread { runCatching { channel.readPacket() } }
        handle.awaitTransferStarted()

        channel.cancel()
        assertFalse("close" in handle.events)
        val closer = thread { transport.close() }
        val canceller = thread { channel.cancel() }
        canceller.join(JOIN_TIMEOUT_MS)
        handle.finishTransfer()
        closer.join(JOIN_TIMEOUT_MS)
        reader.join(JOIN_TIMEOUT_MS)

        assertTrue(runCatching { channel.readPacket() }.exceptionOrNull() is TrezorUsbStaleChannelException)
        assertEquals(listOf("claim", "transfer-end", "close"), handle.events)
    }

    @Test
    fun cancel_transferBlocked_leavesHandleOpenAndFailsNextTransferWithoutNativeCall() {
        val transport = openTransport()
        val channel = transport.rawChannel()
        handle.blockTransfers = true
        val reader = thread { runCatching { channel.readPacket() } }
        handle.awaitTransferStarted()

        channel.cancel()
        handle.finishTransfer()
        reader.join(JOIN_TIMEOUT_MS)

        assertTrue(runCatching { channel.readPacket() }.exceptionOrNull() is TrezorUsbStaleChannelException)
        assertEquals(listOf("claim", "transfer-end"), handle.events)
        transport.close()
        assertEquals(listOf("claim", "transfer-end", "close"), handle.events)
    }

    @Test
    fun withRawChannel_closeWaitsForBlockedTransfer_secondAcquisitionWaitsForClose() = runBlocking {
        val coordinator = TrezorUsbCoordinator(backend())
        handle.blockTransfers = true

        val firstTransferBlocked = CompletableDeferred<Unit>()
        val first = async(Dispatchers.IO) {
            coordinator.withRawChannel { channel ->
                // Like a native bridge whose reader outlives the lease.
                thread { runCatching { channel.readPacket() } }
                handle.awaitTransferStarted()
                firstTransferBlocked.complete(Unit)
            }
        }
        withTimeout(JOIN_TIMEOUT_MS) { firstTransferBlocked.await() }
        val secondEntered = CompletableDeferred<Unit>()
        val second = async(Dispatchers.IO) {
            coordinator.withRawChannel { secondEntered.complete(Unit) }
        }
        delay(BLOCKED_CHECK_MS)
        assertFalse(first.isCompleted)
        assertFalse(secondEntered.isCompleted)

        handle.blockTransfers = false
        handle.finishTransfer()
        first.await()
        second.await()

        assertEquals(listOf("claim", "transfer-end", "close", "claim", "close"), handle.events)
    }

    @Test
    fun observeAttachedTrezors_mixedDevices_emitsOnlyTrezors() = runBlocking {
        val bootloader = trezor.copy(productId = TrezorUsbTransport.PRODUCT_ID_BOOTLOADER, location = "1-3")
        val sameVendorBoard = trezor.copy(productId = OTHER_PRODUCT, location = "1-4")
        bus.devices = listOf(trezor, bootloader, sameVendorBoard, LibUsbDevice(OTHER_VENDOR, 1, "1-5", 6))

        assertEquals(setOf(trezor, bootloader), backend().observeAttachedTrezors().first())
    }

    @Test
    fun observeAttachedTrezors_enumerationFailsThenRecovers_keepsPolling() = runTest {
        bus.enumerations += listOf(emptyList(), null)
        val backend = LibUsbTrezorBackend(bus, HostOs.Linux, StandardTestDispatcher(testScheduler))

        assertEquals(listOf(emptySet(), setOf(trezor)), backend.observeAttachedTrezors().take(2).toList())
    }

    @Test
    fun observeAttachedTrezors_replugOnTheSamePortBetweenSamples_emitsTheNewDevice() = runTest {
        val replugged = trezor.copy(address = trezor.address + 1)
        bus.enumerations += listOf(listOf(trezor), listOf(replugged))
        bus.devices = listOf(replugged)
        val backend = LibUsbTrezorBackend(bus, HostOs.Linux, StandardTestDispatcher(testScheduler))

        val samples = withTimeout(10.seconds) { backend.observeAttachedTrezors().take(2).toList() }

        assertEquals(listOf(setOf(trezor), setOf(replugged)), samples)
    }

    private fun backend(os: HostOs = HostOs.Linux) = LibUsbTrezorBackend(bus, os, Dispatchers.IO)

    private fun openTransport(): TrezorUsbTransport =
        backend().createTransport(trezor).also { runBlocking { it.open() } }

    private companion object {
        const val OTHER_VENDOR = 0x046D
        const val OTHER_PRODUCT = 0x70B1
        const val MAX_POLL_MS = 1_000
        const val READ_DEADLINE_MS = 1_500L
        const val DEADLINE_TOLERANCE_MS = 50L
        val READ_DEADLINE_NANOS = TimeUnit.MILLISECONDS.toNanos(READ_DEADLINE_MS)
        const val BLOCKED_CHECK_MS = 300L
    }
}

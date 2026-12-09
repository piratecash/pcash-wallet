package cash.p.terminal.trezor.usb

import cash.p.terminal.trezorkit.TrezorUsbOpenFailedException
import cash.p.terminal.trezorkit.transport.TrezorUsbTransport
import org.junit.Assert.assertTrue
import org.usb4java.LibUsb
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport

internal const val PACKET_SIZE = 64
internal const val VENDOR_CLASS = 0xFF
internal const val TRANSFER_INTERRUPT = 3
internal const val IN_ADDRESS = 0x81
internal const val JOIN_TIMEOUT_MS = 5_000L
private const val OUT_ADDRESS = 0x01

internal val trezor = LibUsbDevice(
    vendorId = TrezorUsbTransport.VENDOR_ID,
    productId = TrezorUsbTransport.PRODUCT_ID_FIRMWARE,
    location = "1-2",
    address = 5,
)

internal class FakeLibUsbBus(private val handle: FakeLibUsbHandle) : LibUsbBus {
    var devices = listOf(trezor)
    var openFailure: Int? = null

    /** Answered before [devices]; a null entry fails like a negative getDeviceList. */
    val enumerations = ArrayDeque<List<LibUsbDevice>?>()

    override fun devices(): List<LibUsbDevice> {
        if (enumerations.isEmpty()) return devices
        return enumerations.removeFirst() ?: throw TrezorUsbOpenFailedException(LibUsbCallException(LibUsb.ERROR_IO))
    }

    override fun open(device: LibUsbDevice): LibUsbHandle {
        openFailure?.let { throw LibUsbCallException(it) }
        return handle
    }
}

/** Records native calls; reads return queued [inbound] packets first, then [transferResult]. */
internal class FakeLibUsbHandle : LibUsbHandle {
    override var interfaces = listOf(
        LibUsbInterface(
            number = 0,
            interfaceClass = VENDOR_CLASS,
            endpoints = listOf(
                LibUsbEndpoint(IN_ADDRESS, TRANSFER_INTERRUPT),
                LibUsbEndpoint(OUT_ADDRESS, TRANSFER_INTERRUPT),
            ),
        )
    )
    val events = CopyOnWriteArrayList<String>()
    val inbound = ConcurrentLinkedQueue<ByteArray>()
    val outbound = CopyOnWriteArrayList<ByteArray>()
    val readTimeoutsMs = CopyOnWriteArrayList<Int>()
    var claimFailure: Int? = null
    var transferResult = LibUsbTransfer(LibUsb.SUCCESS, PACKET_SIZE)

    @Volatile
    var blockTransfers = false
    private val started = Semaphore(0)
    private val finish = Semaphore(0)

    override fun claim(interfaceNumber: Int) {
        claimFailure?.let { throw LibUsbCallException(it) }
        events += "claim"
    }

    override fun transfer(endpoint: LibUsbEndpoint, data: ByteArray, timeoutMs: Int): LibUsbTransfer {
        started.release()
        if (blockTransfers) check(finish.tryAcquire(JOIN_TIMEOUT_MS, TimeUnit.MILLISECONDS)) { "Not released" }
        events += "transfer-end"
        if (!endpoint.isIn) {
            outbound += data.copyOf()
            return transferResult
        }
        readTimeoutsMs += timeoutMs
        inbound.poll()?.let { packet ->
            packet.copyInto(data)
            return LibUsbTransfer(LibUsb.SUCCESS, packet.size)
        }
        // Like libusb, a quiet read waits out its timeout; an interrupt ends the wait but stays set.
        if (transferResult.timedOutEmpty) LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(timeoutMs.toLong()))
        return transferResult
    }

    override fun close() {
        events += "close"
    }

    fun awaitTransferStarted() = assertTrue(started.tryAcquire(JOIN_TIMEOUT_MS, TimeUnit.MILLISECONDS))

    fun finishTransfer() = finish.release()
}

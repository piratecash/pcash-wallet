package cash.p.terminal.trezor.usb

import cash.p.terminal.trezorkit.TrezorTransportException
import cash.p.terminal.trezorkit.TrezorUsbClaimedByOtherAppException
import cash.p.terminal.trezorkit.TrezorUsbDisconnectedException
import cash.p.terminal.trezorkit.TrezorUsbDriverMissingException
import cash.p.terminal.trezorkit.TrezorUsbOpenFailedException
import cash.p.terminal.trezorkit.TrezorUsbOperationTimeoutException
import cash.p.terminal.trezorkit.TrezorUsbOsAccessDeniedException
import cash.p.terminal.trezorkit.TrezorUsbShortPacketException
import cash.p.terminal.trezorkit.TrezorUsbStaleChannelException
import cash.p.terminal.trezorkit.transport.BlockingTrezorUsbTransport
import cash.p.terminal.trezorkit.transport.ITrezorTransport.Companion.PACKET_SIZE
import cash.p.terminal.trezorkit.transport.TrezorBlockingConnection
import cash.p.terminal.trezorkit.transport.TrezorUsbBackend
import cash.p.terminal.trezorkit.transport.TrezorUsbEndpointDescriptor
import cash.p.terminal.trezorkit.transport.TrezorUsbInterfaceDescriptor
import cash.p.terminal.trezorkit.transport.TrezorUsbTransport
import cash.p.terminal.trezorkit.transport.findTrezorFirmwareDevice
import cash.p.terminal.trezorkit.transport.selectTrezorUsbInterface
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.usb4java.LibUsb
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.time.Duration.Companion.seconds

/** Desktop Trezor access over libusb; there is no runtime permission, the OS answers at open and claim. */
class LibUsbTrezorBackend internal constructor(
    private val bus: LibUsbBus,
    private val os: HostOs,
    private val dispatcher: CoroutineDispatcher,
) : TrezorUsbBackend<LibUsbDevice> {

    constructor(dispatcherProvider: DispatcherProvider) :
        this(NativeLibUsbBus, HostOs.current, dispatcherProvider.io)

    override fun findDevice(): LibUsbDevice =
        bus.devices().findTrezorFirmwareDevice(LibUsbDevice::vendorId, LibUsbDevice::productId)

    override fun createTransport(device: LibUsbDevice): TrezorUsbTransport =
        LibUsbTrezorTransport(bus, device, os, dispatcher)

    override fun isAttached(device: LibUsbDevice): Boolean = device in bus.devices()

    /** Attached Trezors in any mode, polled while collected: libusb has no hotplug on Windows. */
    fun observeAttachedTrezors(): Flow<Set<LibUsbDevice>> = flow {
        while (true) {
            // A failed enumeration only skips this sample.
            val devices = try {
                bus.devices()
            } catch (_: TrezorUsbOpenFailedException) {
                null
            }
            devices?.let { emit(it.filterTo(mutableSetOf(), ::isTrezor)) }
            delay(ATTACHMENT_POLL_INTERVAL)
        }
    }.distinctUntilChanged().flowOn(dispatcher)

    private fun isTrezor(device: LibUsbDevice): Boolean =
        device.vendorId == TrezorUsbTransport.VENDOR_ID &&
            (device.productId == TrezorUsbTransport.PRODUCT_ID_FIRMWARE ||
                device.productId == TrezorUsbTransport.PRODUCT_ID_BOOTLOADER)

    private companion object {
        val ATTACHMENT_POLL_INTERVAL = 2.seconds
    }
}

internal enum class HostOs {
    MacOs, Windows, Linux;

    companion object {
        val current: HostOs = System.getProperty("os.name").orEmpty().let { name ->
            when {
                name.startsWith("Mac", ignoreCase = true) -> MacOs
                name.startsWith("Windows", ignoreCase = true) -> Windows
                else -> Linux
            }
        }
    }
}

internal enum class LibUsbOpenStage { Open, Claim }

internal fun LibUsbCallException.toOpenFailure(stage: LibUsbOpenStage, os: HostOs): Exception = when {
    code == LibUsb.ERROR_ACCESS && os == HostOs.Linux -> TrezorUsbOsAccessDeniedException()
    code == LibUsb.ERROR_NOT_SUPPORTED && os == HostOs.Windows -> TrezorUsbDriverMissingException(this)
    // Darwin reports an interface held exclusively by another app as ACCESS at claim.
    code == LibUsb.ERROR_BUSY ||
        (code == LibUsb.ERROR_ACCESS && stage == LibUsbOpenStage.Claim && os == HostOs.MacOs) ->
        TrezorUsbClaimedByOtherAppException()
    code == LibUsb.ERROR_NO_DEVICE -> TrezorUsbDisconnectedException()
    else -> TrezorUsbOpenFailedException(this)
}

internal class LibUsbTrezorTransport(
    private val bus: LibUsbBus,
    private val device: LibUsbDevice,
    private val os: HostOs,
    dispatcher: CoroutineDispatcher,
) : BlockingTrezorUsbTransport(dispatcher) {

    override fun openConnection(): TrezorBlockingConnection {
        val handle = try {
            bus.open(device)
        } catch (error: LibUsbCallException) {
            throw error.toOpenFailure(LibUsbOpenStage.Open, os)
        }
        try {
            return claim(handle)
        } catch (error: Throwable) {
            try {
                handle.close()
            } catch (cleanupError: RuntimeException) {
                error.addSuppressed(cleanupError)
            }
            throw error
        }
    }

    /** Only marks the connection stale: the handle is closed by [close], once no transfer is running. */
    override fun cancel(connection: TrezorBlockingConnection) {
        (connection as LibUsbConnection).markStale()
    }

    private fun claim(handle: LibUsbHandle): LibUsbConnection {
        val interfaces = handle.interfaces
        val selection = selectTrezorUsbInterface(interfaces.map { it.descriptor() })
            ?: throw TrezorUsbOpenFailedException()
        val usbInterface = interfaces[selection.interfaceIndex]
        try {
            handle.claim(usbInterface.number)
        } catch (error: LibUsbCallException) {
            throw error.toOpenFailure(LibUsbOpenStage.Claim, os)
        }
        return LibUsbConnection(
            handle,
            endpointIn = usbInterface.endpoints[selection.endpointInIndex],
            endpointOut = usbInterface.endpoints[selection.endpointOutIndex],
        )
    }

    private fun LibUsbInterface.descriptor() = TrezorUsbInterfaceDescriptor(
        interfaceClass = interfaceClass,
        endpoints = endpoints.map { TrezorUsbEndpointDescriptor(it.isIn, it.transferType) },
    )

    /** The handle is closed only when no transfer is running on it, whatever order callers use. */
    private inner class LibUsbConnection(
        private val handle: LibUsbHandle,
        private val endpointIn: LibUsbEndpoint,
        private val endpointOut: LibUsbEndpoint,
    ) : TrezorBlockingConnection {
        private val lock = ReentrantLock()
        private val idle = lock.newCondition()
        private var stale = false
        private var inFlight = 0
        private var closed = false

        fun markStale() = lock.withLock { stale = true }

        // Bounded by one transfer: a read poll (<= 1 s) or a write timeout.
        override fun close() = lock.withLock {
            stale = true
            while (inFlight > 0) idle.awaitUninterruptibly()
            if (!closed) {
                closed = true
                handle.close()
            }
        }

        // A timed-out write may have been partially sent, so it is never retried on this session.
        override fun writePacket(packet: ByteArray) {
            val written = transfer(endpointOut, packet, WRITE_TIMEOUT_MS)
            when {
                written.timedOutEmpty -> throw TrezorUsbOperationTimeoutException()
                written.failed -> throw transferFailure(written.status)
                written.count != PACKET_SIZE -> throw TrezorUsbShortPacketException("write", written.count)
            }
        }

        override fun readPacket(deadlineNanos: Long): ByteArray {
            val packet = ByteArray(PACKET_SIZE)
            while (true) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                val read = transfer(endpointIn, packet, pollTimeoutMs(deadlineNanos))
                when {
                    read.timedOutEmpty -> continue
                    read.failed -> throw transferFailure(read.status)
                    read.count != PACKET_SIZE -> throw TrezorUsbShortPacketException("read", read.count)
                }
                return packet
            }
        }

        private fun transfer(endpoint: LibUsbEndpoint, data: ByteArray, timeoutMs: Int): LibUsbTransfer {
            lock.withLock {
                if (stale) throw TrezorUsbStaleChannelException()
                inFlight++
            }
            try {
                val result = handle.transfer(endpoint, data, timeoutMs)
                if (lock.withLock { stale }) throw TrezorUsbDisconnectedException()
                return result
            } finally {
                lock.withLock {
                    inFlight--
                    if (inFlight == 0) idle.signalAll()
                }
            }
        }

        private fun transferFailure(code: Int): Exception =
            if (code == LibUsb.ERROR_NO_DEVICE) {
                TrezorUsbDisconnectedException()
            } else {
                TrezorTransportException("Trezor USB transfer failed", LibUsbCallException(code))
            }
    }

    private companion object {
        const val WRITE_TIMEOUT_MS = 5_000
    }
}

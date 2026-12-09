package cash.p.terminal.trezor.usb

import cash.p.terminal.trezorkit.TrezorUsbOpenFailedException
import cash.p.terminal.trezorkit.transport.TrezorUsbEndpointDescriptor
import org.usb4java.ConfigDescriptor
import org.usb4java.Context
import org.usb4java.Device
import org.usb4java.DeviceDescriptor
import org.usb4java.DeviceHandle
import org.usb4java.DeviceList
import org.usb4java.LibUsb
import java.nio.ByteBuffer
import java.nio.IntBuffer

/**
 * A USB device as libusb lists it; [location] (bus and port path) tells apart identical devices.
 * [address] changes on every enumeration, so a device replugged into the same port is a different one.
 */
data class LibUsbDevice(val vendorId: Int, val productId: Int, val location: String, val address: Int)

internal data class LibUsbEndpoint(val address: Int, val attributes: Int) {
    val isIn: Boolean get() = address and DIRECTION_IN != 0
    val transferType: Int get() = attributes and TRANSFER_TYPE_MASK
}

internal data class LibUsbInterface(val number: Int, val interfaceClass: Int, val endpoints: List<LibUsbEndpoint>)

internal class LibUsbCallException(val code: Int) : Exception("libusb error $code")

/** A libusb transfer [status] and the bytes moved, which a timeout can leave non-zero. */
internal data class LibUsbTransfer(val status: Int, val count: Int) {
    val timedOutEmpty: Boolean get() = status == LibUsb.ERROR_TIMEOUT && count == 0
    val failed: Boolean get() = status != LibUsb.SUCCESS && status != LibUsb.ERROR_TIMEOUT
}

/** The libusb calls the Trezor backend makes; a seam so tests run without the native library. */
internal interface LibUsbBus {
    fun devices(): List<LibUsbDevice>

    /** @throws LibUsbCallException libusb refused to read the device's configuration or to open it. */
    fun open(device: LibUsbDevice): LibUsbHandle
}

internal interface LibUsbHandle {
    val interfaces: List<LibUsbInterface>

    /** @throws LibUsbCallException libusb refused to claim the interface. */
    fun claim(interfaceNumber: Int)

    fun transfer(endpoint: LibUsbEndpoint, data: ByteArray, timeoutMs: Int): LibUsbTransfer

    /** Releases the claimed interface and closes the handle. */
    fun close()
}

/** One libusb context per process, created on first use. */
internal object NativeLibUsbBus : LibUsbBus {
    private val context: Context by lazy {
        Context().also { context ->
            val result = LibUsb.init(context)
            if (result != LibUsb.SUCCESS) throw TrezorUsbOpenFailedException(LibUsbCallException(result))
        }
    }

    override fun devices(): List<LibUsbDevice> = withDeviceList { devices -> devices.mapNotNull { it.info() } }

    override fun open(device: LibUsbDevice): LibUsbHandle = withDeviceList { devices ->
        val usbDevice = devices.firstOrNull { it.info() == device }
            ?: throw LibUsbCallException(LibUsb.ERROR_NO_DEVICE)
        val interfaces = usbDevice.interfaces()
        val handle = DeviceHandle()
        val result = LibUsb.open(usbDevice, handle)
        if (result != LibUsb.SUCCESS) throw LibUsbCallException(result)
        NativeLibUsbHandle(handle, interfaces)
    }

    private fun <T> withDeviceList(block: (List<Device>) -> T): T {
        val list = DeviceList()
        val count = LibUsb.getDeviceList(context, list)
        if (count < 0) throw TrezorUsbOpenFailedException(LibUsbCallException(count))
        try {
            return block(list.toList())
        } finally {
            LibUsb.freeDeviceList(list, true)
        }
    }

    private fun Device.info(): LibUsbDevice? {
        val descriptor = DeviceDescriptor()
        if (LibUsb.getDeviceDescriptor(this, descriptor) != LibUsb.SUCCESS) return null
        val ports = ByteBuffer.allocateDirect(MAX_PORT_DEPTH)
        val depth = LibUsb.getPortNumbers(this, ports).coerceAtLeast(0)
        val portPath = (0 until depth).joinToString(".") { "${ports.get(it).unsigned()}" }
        return LibUsbDevice(
            vendorId = descriptor.idVendor().toInt() and USHORT_MASK,
            productId = descriptor.idProduct().toInt() and USHORT_MASK,
            location = "${LibUsb.getBusNumber(this)}-$portPath",
            address = LibUsb.getDeviceAddress(this),
        )
    }

    private fun Device.interfaces(): List<LibUsbInterface> {
        val config = ConfigDescriptor()
        val result = LibUsb.getActiveConfigDescriptor(this, config)
        if (result != LibUsb.SUCCESS) throw LibUsbCallException(result)
        try {
            return config.iface().mapNotNull { it.altsetting().firstOrNull() }.map { setting ->
                LibUsbInterface(
                    number = setting.bInterfaceNumber().toInt(),
                    interfaceClass = setting.bInterfaceClass().unsigned(),
                    endpoints = setting.endpoint().map {
                        LibUsbEndpoint(it.bEndpointAddress().unsigned(), it.bmAttributes().unsigned())
                    },
                )
            }
        } finally {
            LibUsb.freeConfigDescriptor(config)
        }
    }
}

private class NativeLibUsbHandle(
    private val handle: DeviceHandle,
    override val interfaces: List<LibUsbInterface>,
) : LibUsbHandle {
    private var claimedInterface: Int? = null

    override fun claim(interfaceNumber: Int) {
        // Linux only; other systems answer NOT_SUPPORTED, which is fine.
        LibUsb.setAutoDetachKernelDriver(handle, true)
        val result = LibUsb.claimInterface(handle, interfaceNumber)
        if (result != LibUsb.SUCCESS) throw LibUsbCallException(result)
        claimedInterface = interfaceNumber
    }

    override fun transfer(endpoint: LibUsbEndpoint, data: ByteArray, timeoutMs: Int): LibUsbTransfer {
        val buffer = ByteBuffer.allocateDirect(data.size)
        if (!endpoint.isIn) buffer.put(data).rewind()
        val transferred = IntBuffer.allocate(1)
        val address = endpoint.address.toByte()
        val result = if (endpoint.transferType == TrezorUsbEndpointDescriptor.TRANSFER_INTERRUPT) {
            LibUsb.interruptTransfer(handle, address, buffer, transferred, timeoutMs.toLong())
        } else {
            LibUsb.bulkTransfer(handle, address, buffer, transferred, timeoutMs.toLong())
        }
        val transfer = LibUsbTransfer(result, transferred.get(0))
        if (endpoint.isIn && !transfer.failed) buffer.get(data, 0, transfer.count)
        return transfer
    }

    override fun close() {
        claimedInterface?.let { LibUsb.releaseInterface(handle, it) }
        LibUsb.close(handle)
    }
}

private fun Byte.unsigned(): Int = toInt() and UBYTE_MASK

private const val DIRECTION_IN = 0x80
private const val TRANSFER_TYPE_MASK = 0x03
private const val UBYTE_MASK = 0xFF
private const val USHORT_MASK = 0xFFFF

// The USB 3.0 spec limits hub depth to 7.
private const val MAX_PORT_DEPTH = 7

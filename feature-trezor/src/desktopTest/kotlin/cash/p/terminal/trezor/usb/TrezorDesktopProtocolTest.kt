package cash.p.terminal.trezor.usb

import cash.p.terminal.trezorkit.protocol.FramingCodec
import cash.p.terminal.trezorkit.protocol.FramingDecoder
import cash.p.terminal.trezorkit.protocol.MessageTypeRegistry
import cash.p.terminal.trezorkit.protocol.TrezorSession
import com.satoshilabs.trezor.lib.protobuf.TrezorMessage.MessageType
import com.satoshilabs.trezor.lib.protobuf.TrezorMessageManagement.Features
import com.satoshilabs.trezor.lib.protobuf.TrezorMessageManagement.Initialize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** The kit's lite protobuf gencode on the desktop runtime classpath, end to end over the libusb transport. */
class TrezorDesktopProtocolTest {

    @Test
    fun exchange_initializeOverLibUsbTransport_returnsFeatures() = runBlocking {
        val handle = FakeLibUsbHandle()
        val features = Features.newBuilder()
            .setVendor("trezor.io")
            .setMajorVersion(2)
            .setMinorVersion(8)
            .setPatchVersion(1)
            .setInternalModel("T3T1")
            .build()
        handle.inbound += FramingCodec.encode(MessageType.MessageType_Features_VALUE, features.toByteArray())
        val transport = LibUsbTrezorBackend(FakeLibUsbBus(handle), HostOs.MacOs, Dispatchers.IO)
            .createTransport(trezor)
        val session = TrezorSession(transport, MessageTypeRegistry, Dispatchers.IO)

        val response = session.withSession { exchange(Initialize.getDefaultInstance()) }

        assertEquals(features, response)
        assertEquals(
            listOf(MessageType.MessageType_Initialize_VALUE),
            FramingDecoder().let { decoder -> handle.outbound.mapNotNull(decoder::offer).map { it.msgType } },
        )
    }
}

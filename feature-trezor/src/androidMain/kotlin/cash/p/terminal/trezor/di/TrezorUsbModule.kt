package cash.p.terminal.trezor.di

import android.content.Context
import android.hardware.usb.UsbManager
import cash.p.terminal.trezor.client.TrezorUsbPermissionRequester
import cash.p.terminal.trezorkit.TrezorUsbDeviceNotFoundException
import cash.p.terminal.trezorkit.transport.AndroidTrezorUsbBackend
import cash.p.terminal.trezorkit.transport.TrezorUsbBackend
import cash.p.terminal.trezorkit.transport.TrezorUsbCoordinator
import cash.p.terminal.trezorkit.transport.TrezorUsbTransport
import cash.p.terminal.trezorkit.transport.UsbPermissionRequester
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.bind
import org.koin.dsl.module

val trezorUsbModule = module {
    singleOf(::TrezorUsbPermissionRequester) bind UsbPermissionRequester::class
    single<TrezorUsbBackend<*>> {
        get<Context>().getSystemService(UsbManager::class.java)
            ?.let { AndroidTrezorUsbBackend(it, get()) }
            ?: NoUsbTrezorBackend
    }
    single { TrezorUsbCoordinator(get<TrezorUsbBackend<*>>()) }
}

/** Cloud phones and containers have no USB host service, so no Trezor can be attached. */
private object NoUsbTrezorBackend : TrezorUsbBackend<Nothing> {
    override fun findDevice(): Nothing = throw TrezorUsbDeviceNotFoundException()

    override fun createTransport(device: Nothing): TrezorUsbTransport = device

    override fun isAttached(device: Nothing): Boolean = false
}

package cash.p.terminal.trezor.di

import cash.p.terminal.trezor.usb.LibUsbTrezorBackend
import cash.p.terminal.trezorkit.transport.TrezorUsbBackend
import cash.p.terminal.trezorkit.transport.TrezorUsbCoordinator
import org.koin.dsl.bind
import org.koin.dsl.module

val trezorUsbModule = module {
    single { LibUsbTrezorBackend(dispatcherProvider = get()) } bind TrezorUsbBackend::class
    single { TrezorUsbCoordinator(get<LibUsbTrezorBackend>()) }
}

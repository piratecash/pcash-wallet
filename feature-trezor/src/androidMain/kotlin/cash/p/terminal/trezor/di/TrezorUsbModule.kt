package cash.p.terminal.trezor.di

import cash.p.terminal.trezor.client.TrezorUsbPermissionRequester
import cash.p.terminal.trezorkit.transport.AndroidTrezorUsbBackend
import cash.p.terminal.trezorkit.transport.TrezorUsbBackend
import cash.p.terminal.trezorkit.transport.TrezorUsbCoordinator
import cash.p.terminal.trezorkit.transport.UsbPermissionRequester
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.bind
import org.koin.dsl.module

val trezorUsbModule = module {
    singleOf(::TrezorUsbPermissionRequester) bind UsbPermissionRequester::class
    single { AndroidTrezorUsbBackend(get(), get()) } bind TrezorUsbBackend::class
    single { TrezorUsbCoordinator(get<AndroidTrezorUsbBackend>()) }
}

package cash.p.terminal.feature.wallet.di

import cash.p.terminal.core.managers.DefaultMoneroDeviceWalletNative
import cash.p.terminal.core.managers.DefaultMoneroNativeWalletRuntime
import cash.p.terminal.core.managers.MoneroDeviceWalletFileStore
import cash.p.terminal.core.managers.MoneroDeviceWalletNative
import cash.p.terminal.core.managers.MoneroDeviceWalletProvisioner
import cash.p.terminal.core.managers.MoneroNativeWalletRuntime
import cash.p.terminal.core.managers.MoneroTrezorOperationGateway
import cash.p.terminal.core.managers.MoneroTrezorReadiness
import cash.p.terminal.core.usecase.AddMoneroToTrezorAccountUseCase
import cash.p.terminal.core.usecase.CreateTrezorWalletUseCase
import cash.p.terminal.core.usecase.HardwareAccountActivator
import cash.p.terminal.core.usecase.MoneroRestoreHeightResolver
import cash.p.terminal.modules.hardwarewallet.HardwareWalletViewModel
import cash.p.terminal.modules.managewallets.TrezorHardwareWalletKeyProvisioner
import cash.p.terminal.trezor.domain.usecase.ICreateTrezorWalletUseCase
import cash.p.terminal.trezor.domain.usecase.TrezorMoneroRestoreHeightResolver
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.bind
import org.koin.dsl.module

/** Trezor wallets on both platforms: the add screen, account creation and the Monero device wallet. */
val trezorWalletModule = module {
    singleOf(::DefaultMoneroNativeWalletRuntime) bind MoneroNativeWalletRuntime::class
    singleOf(::MoneroTrezorOperationGateway)
    singleOf(::MoneroTrezorReadiness)
    singleOf(::DefaultMoneroDeviceWalletNative) bind MoneroDeviceWalletNative::class
    singleOf(::MoneroDeviceWalletFileStore)
    singleOf(::MoneroDeviceWalletProvisioner)
    factoryOf(::MoneroRestoreHeightResolver) bind TrezorMoneroRestoreHeightResolver::class
    singleOf(::AddMoneroToTrezorAccountUseCase)
    factoryOf(::CreateTrezorWalletUseCase) bind ICreateTrezorWalletUseCase::class
    factoryOf(::HardwareAccountActivator)
    factoryOf(::TrezorHardwareWalletKeyProvisioner)
    viewModelOf(::HardwareWalletViewModel)
}

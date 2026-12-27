package cash.p.terminal.feature.wallet.di

import cash.p.terminal.core.managers.MoneroDeviceOperationGateway
import cash.p.terminal.core.managers.MoneroHardwareGateway
import cash.p.terminal.core.managers.MoneroLedgerOperationGateway
import cash.p.terminal.core.usecase.CreateLedgerWalletUseCase
import cash.p.terminal.ledger.domain.ICreateLedgerWalletUseCase
import cash.p.terminal.modules.managewallets.LedgerHardwareWalletKeyProvisioner
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.bind
import org.koin.dsl.module

/** Ledger wallets on both platforms: account creation, key provisioning and Monero device routing. */
val ledgerWalletModule = module {
    singleOf(::MoneroLedgerOperationGateway)
    singleOf(::MoneroDeviceOperationGateway) bind MoneroHardwareGateway::class
    factoryOf(::CreateLedgerWalletUseCase) bind ICreateLedgerWalletUseCase::class
    factoryOf(::LedgerHardwareWalletKeyProvisioner)
}

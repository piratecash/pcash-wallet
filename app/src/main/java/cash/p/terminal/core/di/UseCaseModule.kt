package cash.p.terminal.core.di

import cash.p.terminal.core.policy.CompositeHardwareWalletTokenPolicy
import cash.p.terminal.core.policy.CompositeScanToAddUseCase
import cash.p.terminal.core.usecase.AndroidMoneroWalletStorage
import cash.p.terminal.core.usecase.CreateHardwareWalletUseCase
import cash.p.terminal.core.usecase.CreateLedgerWalletUseCase
import cash.p.terminal.ledger.domain.ICreateLedgerWalletUseCase
import cash.p.terminal.ledger.domain.LedgerHardwareWalletTokenPolicy
import cash.p.terminal.core.usecase.GetMoneroWalletFilesNameUseCase
import cash.p.terminal.core.usecase.MoneroWalletStorage
import cash.p.terminal.domain.usecase.ClearLegacyZcashDataUseCase
import cash.p.terminal.domain.usecase.DeleteAllContactsUseCase
import cash.p.terminal.domain.usecase.ResetUseCase
import cash.p.terminal.manager.ITorConnectionStatusUseCase
import cash.p.terminal.modules.pin.SendZecOnDuressUseCase
import cash.p.terminal.modules.softwareupdate.domain.GooglePlayUpdateAvailability
import cash.p.terminal.modules.softwareupdate.domain.GooglePlayUpdateAvailabilityProvider
import cash.p.terminal.modules.tor.TorConnectionStatusUseCase
import cash.p.terminal.tangem.domain.policy.TangemHardwareWalletTokenPolicy
import cash.p.terminal.tangem.domain.usecase.ICreateHardwareWalletUseCase
import cash.p.terminal.trezor.domain.policy.TrezorHardwareWalletTokenPolicy
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import cash.p.terminal.wallet.useCases.IGetMoneroWalletFilesNameUseCase
import cash.p.terminal.wallet.useCases.ScanToAddUseCase
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

val useCaseModule = module {
    factoryOf(::AndroidMoneroWalletStorage) bind MoneroWalletStorage::class
    factory<GooglePlayUpdateAvailabilityProvider> {
        GooglePlayUpdateAvailabilityProvider { GooglePlayUpdateAvailability.NotAvailable }
    }
    factoryOf(::CreateHardwareWalletUseCase) bind ICreateHardwareWalletUseCase::class
    factoryOf(::CreateLedgerWalletUseCase) bind ICreateLedgerWalletUseCase::class
    factoryOf(::GetMoneroWalletFilesNameUseCase) bind IGetMoneroWalletFilesNameUseCase::class
    singleOf(::TorConnectionStatusUseCase) bind ITorConnectionStatusUseCase::class
    factoryOf(::ClearLegacyZcashDataUseCase)
    singleOf(::DeleteAllContactsUseCase)
    singleOf(::ResetUseCase)
    singleOf(::SendZecOnDuressUseCase)
    single<HardwareWalletTokenPolicy> {
        CompositeHardwareWalletTokenPolicy(
            mapOf(
                AccountType.HardwareCard::class to get<TangemHardwareWalletTokenPolicy>(),
                AccountType.TrezorDevice::class to get<TrezorHardwareWalletTokenPolicy>(),
                AccountType.LedgerDevice::class to get<LedgerHardwareWalletTokenPolicy>(),
            ),
        )
    }
    single<ScanToAddUseCase> {
        CompositeScanToAddUseCase(
            get(),
            mapOf(
                AccountType.HardwareCard::class to get(named("tangem")),
                AccountType.TrezorDevice::class to get(named("trezor")),
                AccountType.LedgerDevice::class to get(named("ledger")),
            ),
            get(),
        )
    }
}

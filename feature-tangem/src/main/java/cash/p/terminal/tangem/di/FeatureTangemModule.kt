package cash.p.terminal.tangem.di

import cash.p.terminal.tangem.domain.AndroidNfcStateProvider
import cash.p.terminal.tangem.domain.policy.TangemHardwareWalletTokenPolicy
import cash.p.terminal.tangem.domain.sdk.CardSdkConfigRepository
import cash.p.terminal.tangem.domain.sdk.CardSdkProvider
import cash.p.terminal.tangem.domain.sdk.DefaultSdkInitializer
import cash.p.terminal.tangem.domain.sdk.SdkInitializer
import cash.p.terminal.tangem.domain.sdk.TangemSdkManager
import cash.p.terminal.tangem.domain.usecase.AndroidTangemImportBackupStorageProvider
import cash.p.terminal.tangem.domain.usecase.BackupHardwareWalletUseCase
import cash.p.terminal.tangem.domain.usecase.ClearPendingTangemImportUseCase
import cash.p.terminal.tangem.domain.usecase.CollectDerivationsUseCase
import cash.p.terminal.tangem.domain.usecase.IClearPendingTangemImportUseCase
import cash.p.terminal.tangem.domain.usecase.ITangemBackupSession
import cash.p.terminal.tangem.domain.usecase.ITangemImportBackupStorageProvider
import cash.p.terminal.tangem.domain.usecase.ResetToFactorySettingsUseCase
import cash.p.terminal.tangem.domain.usecase.SignHashesTransactionUseCase
import cash.p.terminal.tangem.domain.usecase.SignMultipleHashesUseCase
import cash.p.terminal.tangem.domain.usecase.SignOneHashTransactionUseCase
import cash.p.terminal.tangem.domain.usecase.TangemBackupSession
import cash.p.terminal.tangem.domain.usecase.TangemCreatePublicKeyUseCase
import cash.p.terminal.tangem.domain.usecase.TangemCreateWalletsUseCase
import cash.p.terminal.tangem.domain.usecase.TangemImportHardwareServices
import cash.p.terminal.tangem.domain.usecase.TangemImportWalletServices
import cash.p.terminal.tangem.domain.usecase.TangemScanUseCase
import cash.p.terminal.tangem.domain.usecase.ValidateBackUseCase
import cash.p.terminal.tangem.domain.usecase.VerifyTangemCardUseCase
import cash.p.terminal.tangem.ui.HardwareWalletOnboardingViewModel
import cash.p.terminal.tangem.ui.accesscode.AddAccessCodeViewModel
import cash.p.terminal.tangem.ui.accesscoderecovery.AccessCodeRecoveryViewModel
import cash.p.terminal.tangem.ui.importwallet.TangemImportAccessCodeViewModel
import cash.p.terminal.tangem.ui.importwallet.TangemImportViewModel
import cash.p.terminal.wallet.useCases.ScanToAddUseCase
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

val featureTangemModule = module {
    factoryOf(::TangemScanUseCase)
    factory<ScanToAddUseCase>(named("tangem")) { get<TangemScanUseCase>() }
    factoryOf(::TangemCreatePublicKeyUseCase)
    factoryOf(::CollectDerivationsUseCase)
    factoryOf(::SignOneHashTransactionUseCase)
    factoryOf(::SignHashesTransactionUseCase)
    singleOf(::SignMultipleHashesUseCase)
    factoryOf(::TangemCreateWalletsUseCase)
    factoryOf(::BackupHardwareWalletUseCase)
    singleOf(::ValidateBackUseCase)
    singleOf(::ResetToFactorySettingsUseCase)

    single<SdkInitializer> { DefaultSdkInitializer }
    singleOf(::CardSdkProvider)
    singleOf(::TangemSdkManager)
    singleOf(::CardSdkConfigRepository)
    singleOf(::AndroidTangemImportBackupStorageProvider) bind ITangemImportBackupStorageProvider::class
    singleOf(::TangemBackupSession) bind ITangemBackupSession::class
    factoryOf(::ClearPendingTangemImportUseCase) bind IClearPendingTangemImportUseCase::class
    factoryOf(::TangemImportWalletServices)
    factoryOf(::TangemImportHardwareServices)
    singleOf(::AndroidNfcStateProvider)
    singleOf(::VerifyTangemCardUseCase)

    singleOf(::TangemHardwareWalletTokenPolicy)

    viewModelOf(::HardwareWalletOnboardingViewModel)
    viewModelOf(::AddAccessCodeViewModel)
    viewModelOf(::AccessCodeRecoveryViewModel)
    viewModelOf(::TangemImportViewModel)
    viewModelOf(::TangemImportAccessCodeViewModel)
}

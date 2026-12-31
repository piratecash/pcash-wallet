package cash.p.terminal.shared.desktop

import cash.p.terminal.core.managers.DeletedWalletChecker
import cash.p.terminal.feature.wallet.di.walletConnectModule
import cash.p.terminal.modules.multiswap.providers.SwapProvidersStorage
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WalletConnectAvailability
import cash.p.terminal.premium.data.LevelSettings
import cash.p.terminal.ui.compose.BalanceHideOnFlipHandler
import cash.p.terminal.modules.contacts.ContactsFileStorage
import cash.p.terminal.modules.contacts.DeleteContactsPinSettings
import cash.p.terminal.core.AppUpdateStorage
import cash.p.terminal.core.AppVersionStorage
import cash.p.terminal.core.BalanceSettingsStorage
import cash.p.terminal.core.FeatureFlagsStorage
import cash.p.terminal.core.IRestoreSettingsStorage
import cash.p.terminal.core.NetworkSettingsStorage
import cash.p.terminal.core.ReleaseNotesStorage
import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.WalletOnboardingStorage
import cash.p.terminal.core.adapters.BitcoinHardwareSigners
import cash.p.terminal.core.managers.AmlStatusManager
import cash.p.terminal.core.managers.BalanceHiddenManager
import cash.p.terminal.core.managers.BaseTokenManager
import cash.p.terminal.core.managers.SpamManager
import cash.p.terminal.core.managers.TermsManager
import cash.p.terminal.core.managers.TransactionHiddenManager
import cash.p.terminal.core.PreferencesReloadable
import cash.p.terminal.modules.market.settings.MarketHomeSettings
import cash.p.terminal.modules.multiswap.providers.SwapProvidersRepository
import cash.p.terminal.modules.multiswap.providers.backendswap.BackendSwapProvidersRepository
import cash.p.terminal.core.managers.BeamKitDatabaseKeyProvider
import cash.p.terminal.core.managers.BeamResetMarker
import cash.p.terminal.core.managers.BeamStorageLocator
import cash.p.terminal.core.managers.BitcoinKitDatabaseKeyProvider
import cash.p.terminal.core.managers.BitcoinKitDatabaseManager
import cash.p.terminal.core.managers.BtcBlockchainManager
import cash.p.terminal.core.managers.EvmBlockchainCatalog
import cash.p.terminal.core.managers.EvmBlockchains
import cash.p.terminal.core.managers.EvmHardwareSigners
import cash.p.terminal.core.managers.MoneroHardwareGateway
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.PlatformAccountDataCleaner
import cash.p.terminal.core.managers.WalletServicesStarter
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.core.adapters.zcash.ZcashHardwareSigners
import cash.p.terminal.core.managers.SolanaHardwareSigners
import cash.p.terminal.core.managers.StellarHardwareSigners
import cash.p.terminal.core.managers.TonHardwareSigners
import cash.p.terminal.core.managers.TronHardwareSigners
import cash.p.terminal.core.managers.EvmKitDatabaseKeyProvider
import cash.p.terminal.core.managers.EvmSyncSourceManager
import cash.p.terminal.core.managers.KitPlatformContexts
import cash.p.terminal.core.managers.TonConnectManager
import cash.p.terminal.core.managers.TonConnectStorage
import cash.p.terminal.core.managers.KitStorageNaming
import cash.p.terminal.core.managers.SolanaKitDatabaseKeyProvider
import cash.p.terminal.core.managers.SolanaRpcSourceManager
import cash.p.terminal.core.managers.StellarKitDatabaseKeyProvider
import cash.p.terminal.core.managers.TonKitDatabaseKeyProvider
import cash.p.terminal.core.managers.TronKitDatabaseKeyProvider
import cash.p.terminal.core.managers.TrezorAttachments
import cash.p.terminal.core.policy.CompositeHardwareWalletTokenPolicy
import cash.p.terminal.core.policy.CompositeScanToAddUseCase
import cash.p.terminal.core.managers.TrezorHardwareSigners
import cash.p.terminal.core.managers.LibUsbTrezorAttachments
import cash.p.terminal.core.managers.TrezorMoneroHeightStore
import cash.p.terminal.ledger.domain.LedgerAppAccess
import cash.p.terminal.ledger.domain.LedgerHardwareWalletTokenPolicy
import cash.p.terminal.ledger.ethereum.LedgerTokenDescriptorSync
import cash.p.terminal.ledgerkit.LedgerSession
import cash.p.terminal.modules.managewallets.CompositeHardwareWalletKeyProvisioner
import cash.p.terminal.modules.managewallets.LedgerHardwareWalletKeyProvisioner
import cash.p.terminal.shared.desktop.vault.DesktopTrezorMoneroHeightStore
import cash.p.terminal.modules.managewallets.TrezorHardwareWalletKeyProvisioner
import cash.p.terminal.trezor.domain.policy.TrezorHardwareWalletTokenPolicy
import cash.p.terminal.core.providers.AddressResolutionConfig
import cash.p.terminal.core.NonFatalReporter
import cash.p.terminal.core.crash.CrashReporters
import cash.p.terminal.core.crash.CrashSharing
import cash.p.terminal.core.crash.CrashSharingStorage
import cash.p.terminal.modules.settings.privacy.PrivacyViewModel
import cash.p.terminal.shared.desktop.crash.DesktopCrashSharingStorage
import cash.p.terminal.core.adapters.zcash.session.DesktopZcashBlockDownloadPolicy
import cash.p.terminal.core.adapters.zcash.session.ZcashBlockDownloadPolicy
import cash.p.terminal.core.adapters.zcash.session.ZcashDbKeyProvider
import cash.p.terminal.shared.desktop.vault.DesktopZcashDbKeyProvider
import cash.p.terminal.shared.desktop.vault.VaultLoginEvents
import cash.p.terminal.shared.desktop.journal.DesktopDeleteContactsPinSettings
import cash.p.terminal.shared.desktop.journal.DesktopLoggingSettings
import cash.p.terminal.shared.desktop.journal.DesktopLoginJournal
import cash.p.terminal.shared.desktop.journal.DesktopLoginCameraAccess
import cash.p.terminal.shared.desktop.journal.DesktopLoginJournalSecrets
import cash.p.terminal.shared.desktop.journal.DesktopLoginPhotoExporter
import cash.p.terminal.shared.desktop.journal.DesktopPremiumPlatformSettings
import cash.p.terminal.shared.desktop.journal.DesktopLoginRecordRepository
import cash.p.terminal.shared.desktop.journal.DesktopSelfieCamera
import cash.p.terminal.shared.desktop.journal.FailedAttemptRecorder
import cash.p.terminal.shared.desktop.journal.JournalQueue
import cash.p.terminal.shared.desktop.journal.SelfieCamera
import cash.p.terminal.feature.logging.photo.LoginPhotoExporter
import cash.p.terminal.feature.logging.photo.LoginPhotoSource
import cash.p.terminal.feature.logging.settings.LoginCameraAccess
import cash.p.terminal.modules.premium.settings.PremiumPlatformSettings
import cash.p.terminal.feature.logging.settings.LoginJournalSecrets
import cash.p.terminal.modules.contacts.ContactsRepository
import io.horizontalsystems.core.ILoggingSettings
import io.horizontalsystems.core.ILoginRecordRepository
import cash.p.terminal.core.storage.AccountsStorage
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.core.storage.sessionLevel
import io.horizontalsystems.core.logger.LogScope
import io.horizontalsystems.core.storage.LogsDao
import cash.p.terminal.core.tor.TorSyncCoordinator
import cash.p.terminal.core.tor.TorSyncState
import cash.p.terminal.core.storage.BlockchainSettingsStorage
import cash.p.terminal.core.storage.EnabledWalletsStorage
import cash.p.terminal.core.storage.EvmSyncSourceStorage
import cash.p.terminal.core.storage.RestoreSettingsStorage
import cash.p.terminal.core.usecase.GetMoneroWalletFilesNameUseCase
import cash.p.terminal.core.usecase.MoneroWalletStorage
import cash.p.terminal.feature.wallet.AppRestarter
import cash.p.terminal.feature.wallet.BackupFileLauncher
import cash.p.terminal.feature.wallet.PinStateInfo
import cash.p.terminal.modules.pin.DuressSecretController
import cash.p.terminal.modules.pin.DuressSecretPages
import cash.p.terminal.feature.wallet.SecretActionAuthorizer
import cash.p.terminal.feature.wallet.WalletPlatformPages
import cash.p.terminal.feature.wallet.WalletSendPages
import cash.p.terminal.modules.backuplocal.fullbackup.AppSettingsBackup
import cash.p.terminal.modules.backuplocal.fullbackup.WalletBackupProvider
import cash.p.terminal.modules.balance.BalanceViewTypeManager
import cash.p.terminal.modules.blockchainstatus.StatusReportBuildInfo
import cash.p.terminal.modules.blockchainstatus.StatusReportExporter
import cash.p.terminal.modules.settings.appcache.PlatformCacheCleaner
import cash.p.terminal.modules.settings.appstatus.AppStatusPlatformInfo
import cash.p.terminal.modules.settings.appearance.LaunchScreenService
import cash.p.terminal.modules.send.offline.OfflineQrImageSaver
import cash.p.terminal.modules.send.offline.OfflineTransactionFiles
import cash.p.terminal.modules.softwareupdate.AppUpdateLauncher
import cash.p.terminal.modules.softwareupdate.domain.GooglePlayUpdateAvailability
import cash.p.terminal.modules.softwareupdate.domain.GooglePlayUpdateAvailabilityProvider
import cash.p.terminal.modules.softwareupdate.domain.InstallSourceProvider
import cash.p.terminal.modules.theme.ThemeService
import cash.p.terminal.shared.desktop.qrscanner.DesktopOs
import cash.p.terminal.navigation.AppPages
import cash.p.terminal.premium.data.database.PremiumDatabaseRouter
import cash.p.terminal.shared.desktop.vault.DesktopAccountSettings
import cash.p.terminal.shared.desktop.vault.DesktopBeamKitDatabaseKeyProvider
import cash.p.terminal.shared.desktop.vault.DesktopBeamStorageLocator
import cash.p.terminal.shared.desktop.vault.DesktopBitcoinKitDatabaseKeyProvider
import cash.p.terminal.shared.desktop.vault.DesktopEvmKitDatabaseKeyProvider
import cash.p.terminal.shared.desktop.vault.DesktopKitPlatformContexts
import cash.p.terminal.shared.desktop.vault.DesktopKitStorageNaming
import cash.p.terminal.shared.desktop.vault.DesktopLevelSettings
import cash.p.terminal.shared.desktop.vault.DesktopWalletLayer
import cash.p.terminal.shared.desktop.vault.DesktopPremiumDatabaseRouter
import cash.p.terminal.shared.desktop.vault.DesktopSolanaKitDatabaseKeyProvider
import cash.p.terminal.shared.desktop.vault.DesktopStellarKitDatabaseKeyProvider
import cash.p.terminal.shared.desktop.vault.DesktopStorageRouter
import cash.p.terminal.shared.desktop.vault.DesktopTonKitDatabaseKeyProvider
import cash.p.terminal.shared.desktop.vault.DesktopTronKitDatabaseKeyProvider
import cash.p.terminal.wallet.IAccountsStorage
import cash.p.terminal.wallet.IDeletedWalletChecker
import cash.p.terminal.wallet.IEnabledWalletStorage
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.amount.BitcoinUnitProvider
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.wallet.hardware.HardwareCardVerificationStorage
import cash.p.terminal.modules.balance.BalancePlatformActions
import cash.p.terminal.modules.managewallets.HardwareWalletKeyProvisioner
import cash.p.terminal.wallet.di.MARKET_HTTP_CACHE
import cash.p.terminal.wallet.navigation.WalletPages
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import cash.p.terminal.wallet.policy.PlatformChainSupport
import cash.p.terminal.wallet.policy.PlatformOperationSupport
import cash.p.terminal.wallet.useCases.IGetMoneroWalletFilesNameUseCase
import cash.p.terminal.wallet.useCases.IRemoveMoneroWalletFilesUseCase
import cash.p.terminal.wallet.useCases.ScanToAddUseCase
import io.horizontalsystems.core.ExternalActivityGuard
import io.horizontalsystems.core.ISystemInfoManager
import io.horizontalsystems.core.IThirdKeyboard
import io.horizontalsystems.hdwalletkit.Mnemonic
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.core.qualifier.named
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.core.managers.TransactionAdapterManager
import org.koin.dsl.bind
import org.koin.dsl.binds
import org.koin.dsl.module

/** Storage, wallet and premium seams of the desktop app; the databases come from the open vault session. */
internal val desktopWalletModule = module {
    includes(walletConnectModule)
    singleOf(::DesktopStorageRouter) bind StorageRouter::class
    singleOf(::ExternalActivityGuard)
    singleOf(::DesktopHardwareCardVerificationStorage) bind HardwareCardVerificationStorage::class
    singleOf(::DesktopHardwareCardVerificationManager) bind HardwareCardVerificationManager::class
    singleOf(::DesktopPremiumDatabaseRouter) bind PremiumDatabaseRouter::class
    singleOf(::AccountsStorage) bind IAccountsStorage::class
    singleOf(::EnabledWalletsStorage) bind IEnabledWalletStorage::class
    singleOf(::RestoreSettingsStorage) bind IRestoreSettingsStorage::class
    singleOf(::DesktopWalletOnboardingStorage) bind WalletOnboardingStorage::class
    singleOf(::DesktopMoneroWalletStorage) bind MoneroWalletStorage::class
    singleOf(::Mnemonic)
    singleOf(::DeletedWalletChecker) bind IDeletedWalletChecker::class
    factoryOf(::GetMoneroWalletFilesNameUseCase) bind IGetMoneroWalletFilesNameUseCase::class
    factoryOf(::DesktopRemoveMoneroWalletFilesUseCase) bind IRemoveMoneroWalletFilesUseCase::class
    // The catalog alone: EvmBlockchainManager opens offline-mode storage, which needs the unlocked vault.
    singleOf(::EvmBlockchainCatalog) bind EvmBlockchains::class
    singleOf(::BlockchainSettingsStorage)
    singleOf(::EvmSyncSourceStorage)
    singleOf(::BtcBlockchainManager)
    singleOf(::EvmSyncSourceManager)
    singleOf(::SolanaRpcSourceManager)
    singleOf(::ThemeService)
    singleOf(::LaunchScreenService)
    singleOf(::BalanceViewTypeManager)
    singleOf(::DesktopAppSettingsBackup) bind AppSettingsBackup::class
    singleOf(::DesktopContactsFileStorage) bind ContactsFileStorage::class
    singleOf(::DesktopBackupFileLauncher) bind BackupFileLauncher::class
    singleOf(::DesktopOfflineTransactionFiles) binds
        arrayOf(OfflineTransactionFiles::class, OfflineQrImageSaver::class)
    singleOf(::WalletBackupProvider)
    single {
        // Lazy: the adapters behind these read the storage, which opens only at the first unlock.
        DesktopWalletSession(
            get(), get(), get(), get(),
            lazy { get<CheckPremiumUseCase>() },
            lazy { get<WalletServicesStarter>() },
            get(),
            lazy {
                listOf<PreferencesReloadable>(
                    get<TransactionHiddenManager>(), get<BalanceHiddenManager>(), get<SpamManager>(),
                    get<SwapProvidersRepository>(), get<BackendSwapProvidersRepository>(), get<BaseTokenManager>(),
                    get<TermsManager>(), PreferencesReloadable { get<MarketHomeSettings>().reload() },
                )
            },
            get(),
        )
    } bind DesktopWalletLayer::class
    single {
        DesktopLedgerSessionHolders(
            lazy { get<LedgerTokenDescriptorSync>() },
            get<LedgerSession>(),
            get<LedgerAppAccess>(),
        )
    }
    single { DesktopHardwareSessionHolders(lazy { get<MoneroHardwareGateway>() }, get()) }
    single { DesktopDappConnectors(lazy { get<TonConnectManager>() }, lazy { get<DesktopWalletConnect>() }) }
    single {
        DesktopWalletAccountHolders(
            lazy { get<IAdapterManager>() },
            lazy { get<TransactionAdapterManager>() },
            lazy { get<OfflineModeManager>() },
            lazy { get<BitcoinKitDatabaseManager>() },
            lazy { get<AmlStatusManager>() },
            get(),
            get(),
            get(),
            get(),
        )
    }
    single { WalletConnectAvailability(available = false) }
    single<WalletConnectSdk> { ReownWalletConnectSdk() }
    single { DesktopWalletConnect(get(), get(), get(), get(), get(), lazy { get<WCSessionManager>() }, get()) }
    singleOf(::DesktopTonConnectStorage) bind TonConnectStorage::class
    single {
        TonConnectManager(
            adapterFactory = get(),
            appName = "P.cash Wallet",
            appVersion = get<DesktopAppVersion>().name,
            storage = get(),
            accountManager = get(),
            router = get(),
            dispatcherProvider = get(),
            hardwareCardVerificationManager = get(),
        )
    }
    singleOf(::DesktopLogGate)
    single<LogScope> { DesktopLogScope(get()) }
    factory<LogsDao> { GatedLogsDao(get<StorageRouter>().sessionLevel.logsDao(), get()) }
    single { DesktopBalanceAutoHide(get(), get(), lazy { get<BalanceHiddenManager>() }) }
    single<HardwareWalletTokenPolicy> {
        CompositeHardwareWalletTokenPolicy(
            mapOf(
                AccountType.TrezorDevice::class to get<TrezorHardwareWalletTokenPolicy>(),
                AccountType.LedgerDevice::class to get<LedgerHardwareWalletTokenPolicy>(),
            ),
        )
    }
    singleOf(::TrezorHardwareSigners) binds arrayOf(
        EvmHardwareSigners::class, BitcoinHardwareSigners::class, SolanaHardwareSigners::class,
        TronHardwareSigners::class, StellarHardwareSigners::class, ZcashHardwareSigners::class,
    )
    single<TonHardwareSigners> { DesktopNoTonHardwareSigners }
    singleOf(::LibUsbTrezorAttachments) bind TrezorAttachments::class
    singleOf(::DesktopTrezorMoneroHeightStore) bind TrezorMoneroHeightStore::class
    single<PlatformAccountDataCleaner> { DesktopPlatformAccountDataCleaner }
    singleOf(::DesktopPinStateInfo) bind PinStateInfo::class
    singleOf(::DesktopHiddenWalletEntry)
    singleOf(::DesktopDuressSecretController) bind DuressSecretController::class
    singleOf(::DesktopDuressSecretPages) bind DuressSecretPages::class
    singleOf(::DesktopDeleteContactsPinSettings) bind DeleteContactsPinSettings::class
    single<AddressResolutionConfig> { DesktopAddressResolutionConfig }
    single<IThirdKeyboard> { DesktopThirdKeyboard }
    singleOf(::DesktopBeamResetMarker) bind BeamResetMarker::class
    singleOf(::JournalQueue)
    singleOf(::DesktopSelfieCamera) bind SelfieCamera::class
    singleOf(::FailedAttemptRecorder)
    singleOf(::DesktopLoginRecordRepository) binds arrayOf(ILoginRecordRepository::class, LoginPhotoSource::class)
    singleOf(::DesktopLoggingSettings) bind ILoggingSettings::class
    singleOf(::DesktopLoginJournalSecrets) bind LoginJournalSecrets::class
    singleOf(::DesktopLoginCameraAccess) bind LoginCameraAccess::class
    singleOf(::DesktopLoginPhotoExporter) bind LoginPhotoExporter::class
    singleOf(::DesktopPremiumPlatformSettings) bind PremiumPlatformSettings::class
    single {
        // Lazy: premium and contacts read the storage, which opens only at the first unlock.
        DesktopLoginJournal(
            get(), get(),
            lazy { get<CheckPremiumUseCase>() },
            lazy { get<ContactsRepository>() },
            get(), get(), get(), get(),
        )
    } bind VaultLoginEvents::class
    singleOf(::DesktopWalletPages) binds
        arrayOf(AppPages::class, WalletPages::class, WalletPlatformPages::class, WalletSendPages::class)
    singleOf(::DesktopSecretActionAuthorizer) bind SecretActionAuthorizer::class
    singleOf(::DesktopAppRestarter) bind AppRestarter::class
    singleOf(::DesktopWalletSettingsStorage) binds arrayOf(
        BalanceSettingsStorage::class, BitcoinUnitProvider::class, TransactionSettingsStorage::class,
        NetworkSettingsStorage::class,
        ReleaseNotesStorage::class, AppVersionStorage::class, SwapProvidersStorage::class, AppUpdateStorage::class,
        FeatureFlagsStorage::class,
    )
    single<InstallSourceProvider> { DesktopInstallSourceProvider(DesktopOs.current) }
    single { GooglePlayUpdateAvailabilityProvider { GooglePlayUpdateAvailability.NotAvailable } }
    singleOf(::DesktopAppUpdateLauncher) bind AppUpdateLauncher::class
    singleOf(::DesktopUpdateAutoCheck)
    singleOf(::DesktopFeatureFlagsRefresh)
    single<PlatformChainSupport> { DesktopPlatformChainSupport }
    single<PlatformOperationSupport> { DesktopPlatformOperationSupport }
    single<BalanceHideOnFlipHandler> { DesktopBalanceHideOnFlipHandler }
    single<HardwareWalletKeyProvisioner> {
        CompositeHardwareWalletKeyProvisioner(
            mapOf(
                AccountType.TrezorDevice::class to get<TrezorHardwareWalletKeyProvisioner>(),
                AccountType.LedgerDevice::class to get<LedgerHardwareWalletKeyProvisioner>(),
            ),
        )
    }
    single<ScanToAddUseCase> {
        CompositeScanToAddUseCase(
            get(),
            mapOf(
                AccountType.TrezorDevice::class to get(named("trezor")),
                AccountType.LedgerDevice::class to get(named("ledger")),
            ),
            get(),
        )
    }
    singleOf(::DesktopBalancePlatformActions) bind BalancePlatformActions::class
    singleOf(::DesktopSystemInfoManager) bind ISystemInfoManager::class
    singleOf(::DesktopStatusReportBuildInfo) bind StatusReportBuildInfo::class
    singleOf(::DesktopStatusReportExporter) bind StatusReportExporter::class
    singleOf(::DesktopAppStatusPlatformInfo) bind AppStatusPlatformInfo::class
    single<PlatformCacheCleaner> {
        DesktopPlatformCacheCleaner(get(named(MARKET_HTTP_CACHE)), get(), get())
    }
    singleOf(::DesktopKitPlatformContexts) bind KitPlatformContexts::class
    singleOf(::DesktopKitStorageNaming) bind KitStorageNaming::class
    singleOf(::DesktopBeamStorageLocator) bind BeamStorageLocator::class
    singleOf(::DesktopAccountSettings)
    singleOf(::DesktopLevelSettings) bind LevelSettings::class
    singleOf(::DesktopBitcoinKitDatabaseKeyProvider) bind BitcoinKitDatabaseKeyProvider::class
    singleOf(::DesktopTonKitDatabaseKeyProvider) bind TonKitDatabaseKeyProvider::class
    singleOf(::DesktopTronKitDatabaseKeyProvider) bind TronKitDatabaseKeyProvider::class
    singleOf(::DesktopEvmKitDatabaseKeyProvider) bind EvmKitDatabaseKeyProvider::class
    singleOf(::DesktopSolanaKitDatabaseKeyProvider) bind SolanaKitDatabaseKeyProvider::class
    singleOf(::DesktopStellarKitDatabaseKeyProvider) bind StellarKitDatabaseKeyProvider::class
    singleOf(::DesktopZcashDbKeyProvider) bind ZcashDbKeyProvider::class
    singleOf(::DesktopZcashBlockDownloadPolicy) bind ZcashBlockDownloadPolicy::class
    singleOf(::DesktopBeamKitDatabaseKeyProvider) bind BeamKitDatabaseKeyProvider::class
    // Replaced by the running services in the packaged app: tests and development runs report nowhere.
    single { CrashReporters(emptyList()) } bind NonFatalReporter::class
    singleOf(::DesktopCrashSharingStorage) bind CrashSharingStorage::class
    singleOf(::CrashSharing)
    viewModelOf(::PrivacyViewModel)
    single {
        // Lazy: the wallet stack opens the storage, which exists only after the first unlock.
        TorSyncCoordinator(get(), lazy { get() }, lazy { get() }, lazy { get() }, get())
    } bind TorSyncState::class
}

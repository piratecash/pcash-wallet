package cash.p.terminal.shared.desktop

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import cash.p.terminal.core.AppearanceSettingsStore
import cash.p.terminal.core.managers.DefaultCurrencyManager
import cash.p.terminal.core.managers.NumberFormatter
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.modules.chart.ChartIndicatorStorage
import cash.p.terminal.modules.market.MarketPages
import cash.p.terminal.modules.pin.core.ILockoutManager
import cash.p.terminal.modules.pin.core.ILockoutUntilDateFactory
import cash.p.terminal.modules.pin.core.LockoutManager
import cash.p.terminal.modules.pin.core.LockoutUntilDateFactory
import cash.p.terminal.modules.pin.core.UptimeProvider
import cash.p.terminal.network.desktopAppDataDirectory
import cash.p.terminal.network.desktopAppDataFile
import cash.p.terminal.network.desktopTorDataDirectory
import cash.p.terminal.feature.logging.detail.LoggingDetailViewModel
import cash.p.terminal.feature.logging.history.LoggingListViewModel
import cash.p.terminal.feature.logging.settings.LoggingSettingsViewModel
import cash.p.terminal.shared.desktop.journal.JournalSecretCheckViewModel
import cash.p.terminal.shared.desktop.journal.JournalSecretPasswordViewModel
import cash.p.terminal.shared.desktop.lock.ChangePasswordViewModel
import cash.p.terminal.shared.desktop.lock.DuressPasswordViewModel
import cash.p.terminal.shared.desktop.lock.HiddenWalletPasswordViewModel
import cash.p.terminal.shared.desktop.lock.TransactionsHidePasswordViewModel
import cash.p.terminal.shared.desktop.lock.ConfirmPasswordPage
import cash.p.terminal.shared.desktop.lock.ConfirmPasswordViewModel
import cash.p.terminal.shared.desktop.lock.CreatePasswordViewModel
import cash.p.terminal.shared.desktop.lock.DesktopInactivityLock
import cash.p.terminal.shared.desktop.lock.ForgotPasswordViewModel
import cash.p.terminal.shared.desktop.lock.UnlockViewModel
import cash.p.terminal.modules.qrscanner.QrCodeImageDecoder
import cash.p.terminal.shared.desktop.qrscanner.DesktopQrCodeImageDecoder
import cash.p.terminal.shared.desktop.qrscanner.DesktopQrScannerViewModel
import cash.p.terminal.shared.desktop.qrscanner.DesktopWebcamSession
import cash.p.terminal.shared.desktop.qrscanner.DesktopWebcamSettings
import cash.p.terminal.shared.desktop.settings.DesktopAutoLockIntervalsViewModel
import cash.p.terminal.shared.desktop.settings.DesktopLanguageSettingsViewModel
import cash.p.terminal.shared.desktop.settings.DesktopDuressSectionViewModel
import cash.p.terminal.shared.desktop.settings.DesktopAdvancedSecurityViewModel
import cash.p.terminal.shared.desktop.settings.DesktopSecurityViewModel
import cash.p.terminal.shared.desktop.settings.DesktopSettingsPages
import cash.p.terminal.shared.desktop.vault.DefaultSqlCipherDriverFactory
import cash.p.terminal.shared.desktop.vault.DesktopAppearanceReset
import cash.p.terminal.shared.desktop.vault.DesktopPreferencesReset
import cash.p.terminal.shared.desktop.vault.DesktopSecretFieldsEncryption
import cash.p.terminal.shared.desktop.vault.DesktopUptimeProvider
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.shared.desktop.vault.DesktopWalletLayer
import cash.p.terminal.shared.desktop.vault.IncompleteResetHandler
import cash.p.terminal.shared.desktop.vault.NoStorageCheckpoints
import cash.p.terminal.shared.desktop.vault.StorageCheckpoints
import cash.p.terminal.shared.desktop.vault.DesktopVaultFiles
import cash.p.terminal.shared.desktop.vault.SqlCipherDriverFactory
import cash.p.terminal.shared.desktop.vault.VaultLoginEvents
import cash.p.terminal.shared.desktop.vault.VaultNoise
import cash.p.terminal.vault.PasswordVault
import cash.p.terminal.shared.main.DesktopHudMessenger
import cash.p.terminal.shared.main.ScreenCaptureProtection
import cash.p.terminal.shared.main.MainTabStorage
import cash.p.terminal.shared.market.MarketCatalogSyncer
import cash.p.terminal.shared.settings.SettingsPages
import cash.p.terminal.ui_compose.components.HudMessenger
import cash.p.terminal.ui_compose.components.UrlOpener
import cash.p.terminal.feature.wallet.di.featureWalletModule
import cash.p.terminal.feature.wallet.di.ledgerWalletModule
import cash.p.terminal.feature.wallet.di.trezorWalletModule
import cash.p.terminal.ledger.di.LEDGER_TOKEN_DESCRIPTORS
import cash.p.terminal.ledger.di.featureLedgerModule
import cash.p.terminal.ledger.di.ledgerUsbModule
import cash.p.terminal.trezor.di.featureTrezorModule
import cash.p.terminal.trezor.di.trezorUsbModule
import cash.p.terminal.featureStacking.di.featureStackingModule
import cash.p.terminal.premium.di.featurePremiumModule
import cash.p.terminal.wallet.di.walletFeatureModule
import com.google.gson.Gson
import io.horizontalsystems.core.AppForegroundState
import io.horizontalsystems.core.BaseCurrencyStorage
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.CurrentDateProvider
import cash.p.terminal.modules.markdown.desktopMarkdownModule
import io.horizontalsystems.core.DefaultDispatcherProvider
import io.horizontalsystems.core.DesktopAppForegroundState
import io.horizontalsystems.core.DesktopClipboardManager
import io.horizontalsystems.core.DesktopLanguageManager
import io.horizontalsystems.core.DesktopSettingsStore
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.IBackgroundManager
import io.horizontalsystems.core.ICurrentDateProvider
import io.horizontalsystems.core.IEncryptionManager
import io.horizontalsystems.core.ILanguageManager
import io.horizontalsystems.core.ILockoutStorage
import io.horizontalsystems.core.PasswordlessMarkStorage
import io.horizontalsystems.core.MarketSettingsStore
import cash.p.terminal.core.ITorManager
import cash.p.terminal.core.managers.TorManager
import cash.p.terminal.core.tor.TorGateway
import cash.p.terminal.core.tor.TorPlatform
import cash.p.terminal.core.tor.TorSettings
import cash.p.terminal.manager.ITorConnectionStatusUseCase
import cash.p.terminal.modules.settings.security.tor.SecurityTorSettingsViewModel
import cash.p.terminal.modules.tor.TorConnectionStatusUseCase
import cash.p.terminal.shared.desktop.qrscanner.DesktopOs
import cash.p.terminal.shared.desktop.tor.DesktopTorPlatform
import cash.p.terminal.shared.desktop.tor.DesktopTorSettings
import cash.p.terminal.shared.desktop.tor.ProcessTorGateway
import java.io.File
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.bind
import org.koin.dsl.binds
import org.koin.dsl.module

/** DataStore allows one instance per file and process: whoever opens it before Koin hands it to [desktopSettingsModule]. */
fun openDesktopSettings() = DesktopSettingsStore(desktopAppDataFile("settings.preferences_pb"))

fun desktopSettingsModule(openSettings: () -> DesktopSettingsStore) = module {
    single { openSettings() } binds
        arrayOf(
            MarketSettingsStore::class,
            BaseCurrencyStorage::class,
            ILockoutStorage::class,
            PasswordlessMarkStorage::class,
        )
}

/** Desktop implementations of the seams the shared features resolve from the host Koin graph. */
val desktopFeatureModule = module {
    includes(
        walletFeatureModule,
        featureWalletModule,
        trezorWalletModule,
        featureTrezorModule,
        trezorUsbModule,
        ledgerWalletModule,
        featureLedgerModule,
        ledgerUsbModule,
        featureStackingModule,
        featurePremiumModule,
        desktopWalletModule,
        desktopMarkdownModule,
        desktopSettingsModule(::openDesktopSettings),
    )

    singleOf(::DesktopAppearanceSettingsStore) binds arrayOf(AppearanceSettingsStore::class, MainTabStorage::class)
    single {
        DesktopChartIndicatorStorage(desktopAppDataFile("chart_indicators.preferences_pb"), Gson(), get())
    } bind ChartIndicatorStorage::class

    singleOf(::DefaultCurrencyManager) bind CurrencyManager::class
    singleOf(::NumberFormatter) bind IAppNumberFormatter::class
    singleOf(::DesktopLanguageManager) bind ILanguageManager::class
    singleOf(::DesktopAppForegroundState) bind AppForegroundState::class
    singleOf(::DesktopBackgroundManager) bind IBackgroundManager::class
    single<NetworkInterfaceProbe> { SystemNetworkInterfaceProbe }
    singleOf(::DesktopConnectivityManager) bind IConnectivityManager::class
    single { DesktopTorPlatform(DesktopOs.current) } bind TorPlatform::class
    singleOf(::DesktopTorSettings) bind TorSettings::class
    single {
        val resources = System.getProperty("compose.application.resources.dir")
        ProcessTorGateway(resources?.let { File(it, "tor/tor") }, desktopTorDataDirectory(), DesktopOs.current)
    } bind TorGateway::class
    singleOf(::TorManager) bind ITorManager::class
    singleOf(::TorConnectionStatusUseCase) bind ITorConnectionStatusUseCase::class
    singleOf(::DesktopClipboardManager) bind IClipboardManager::class
    singleOf(::DefaultDispatcherProvider) bind DispatcherProvider::class

    single { DesktopVaultFiles(desktopAppDataDirectory()) }
    single { get<DesktopVaultFiles>().run { PasswordVault(vaultFile, eraseTagsFile = actionsFile) } }
    singleOf(::DesktopUptimeProvider) bind UptimeProvider::class
    singleOf(::CurrentDateProvider) bind ICurrentDateProvider::class
    singleOf(::LockoutUntilDateFactory) bind ILockoutUntilDateFactory::class
    singleOf(::LockoutManager) bind ILockoutManager::class
    singleOf(::DefaultSqlCipherDriverFactory) bind SqlCipherDriverFactory::class
    single<DataStore<Preferences>>(LEDGER_TOKEN_DESCRIPTORS) {
        PreferenceDataStoreFactory.create(
            // Only a cache of what CAL can serve again: a corrupt file must not stop the app.
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            produceFile = { desktopAppDataFile("ledger_token_descriptors.preferences_pb") },
        )
    }
    single {
        DesktopPreferencesReset(get(), get(), get(), get(), get(), get(), get(LEDGER_TOKEN_DESCRIPTORS), get())
    }
    singleOf(::DesktopAppearanceReset)
    single<StorageCheckpoints> { NoStorageCheckpoints }
    single { VaultNoise() }
    single {
        // Lazy: the wallet session is built over this vault.
        DesktopVault(
            get(), get(), get(), get(), get(), get(), get(), get(),
            lazy { get<DesktopWalletLayer>() },
            lazy { get<VaultLoginEvents>() },
            lazy { get<IncompleteResetHandler>() },
            get(),
        )
    }
    singleOf(::DesktopAppExit)
    singleOf(::ProcessAppRelauncher) bind DesktopAppRelauncher::class
    singleOf(::DesktopWipeCoordinator) bind IncompleteResetHandler::class
    singleOf(::DesktopSecretFieldsEncryption) bind IEncryptionManager::class
    singleOf(::DesktopInactivityLock)
    singleOf(::DesktopSettingsPages) bind SettingsPages::class
    singleOf(::DesktopQrCodeImageDecoder) bind QrCodeImageDecoder::class
    singleOf(::DesktopWebcamSettings)
    factoryOf(::DesktopWebcamSession)

    viewModelOf(::CreatePasswordViewModel)
    viewModelOf(::UnlockViewModel)
    viewModelOf(::ForgotPasswordViewModel)
    viewModelOf(::ChangePasswordViewModel)
    viewModel { (check: ConfirmPasswordPage.Check) -> ConfirmPasswordViewModel(check, get(), get(), get()) }
    viewModelOf(::DesktopSecurityViewModel)
    viewModelOf(::DesktopAdvancedSecurityViewModel)
    viewModelOf(::SecurityTorSettingsViewModel)
    viewModelOf(::DesktopDuressSectionViewModel)
    viewModel { (accountIds: List<String>) -> DuressPasswordViewModel(accountIds, get(), get(), get(), get()) }
    viewModelOf(::HiddenWalletPasswordViewModel)
    viewModelOf(::TransactionsHidePasswordViewModel)
    viewModelOf(::LoggingSettingsViewModel)
    viewModelOf(::LoggingListViewModel)
    viewModelOf(::LoggingDetailViewModel)
    viewModelOf(::JournalSecretCheckViewModel)
    viewModelOf(::JournalSecretPasswordViewModel)
    viewModelOf(::DesktopAutoLockIntervalsViewModel)
    viewModelOf(::DesktopLanguageSettingsViewModel)
    viewModelOf(::DesktopQrScannerViewModel)

    singleOf(::DesktopMarketPages) bind MarketPages::class
    singleOf(::DesktopHudMessenger) bind HudMessenger::class
    singleOf(::ScreenCaptureProtection)
    singleOf(::DesktopUrlOpener) bind UrlOpener::class
    singleOf(::MarketCatalogSyncer)
}

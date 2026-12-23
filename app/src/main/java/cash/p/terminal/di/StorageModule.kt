package cash.p.terminal.di

import android.content.Context
import cash.p.terminal.core.IRestoreSettingsStorage
import cash.p.terminal.core.managers.RestoreSettingsTrezorMoneroHeightStore
import cash.p.terminal.core.managers.TrezorMoneroHeightStore
import cash.p.terminal.core.managers.DeletedWalletChecker
import cash.p.terminal.core.managers.NumberFormatter
import cash.p.terminal.wallet.IDeletedWalletChecker
import cash.p.terminal.core.storage.AccountsStorage
import cash.p.terminal.core.storage.AppDatabase
import cash.p.terminal.core.storage.AppDatabaseProvider
import cash.p.terminal.core.storage.BlockchainSettingsStorage
import cash.p.terminal.core.storage.buildAppDatabase
import cash.p.terminal.core.storage.EnabledWalletsStorage
import cash.p.terminal.core.storage.EvmSyncSourceStorage
import cash.p.terminal.core.storage.PendingTangemImportStoreImpl
import cash.p.terminal.core.storage.RestoreSettingsStorage
import cash.p.terminal.core.storage.SingleDatabaseStorageRouter
import cash.p.terminal.core.storage.StaticAppDatabaseProvider
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.modules.pin.core.PinDbStorage
import cash.p.terminal.tangem.domain.usecase.IPendingTangemImportStore
import cash.p.terminal.wallet.IAccountsStorage
import cash.p.terminal.wallet.IEnabledWalletStorage
import io.horizontalsystems.core.IAppNumberFormatter
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.bind
import org.koin.dsl.module

val storageModule = module {
    single { buildAppDatabase(get()) }
    singleOf(::StaticAppDatabaseProvider) bind AppDatabaseProvider::class
    singleOf(::SingleDatabaseStorageRouter) bind StorageRouter::class
    singleOf(::NumberFormatter) bind IAppNumberFormatter::class
    singleOf(::RestoreSettingsStorage) bind IRestoreSettingsStorage::class
    singleOf(::RestoreSettingsTrezorMoneroHeightStore) bind TrezorMoneroHeightStore::class
    singleOf(::AccountsStorage) bind IAccountsStorage::class
    singleOf(::EnabledWalletsStorage) bind IEnabledWalletStorage::class
    singleOf(::BlockchainSettingsStorage)
    singleOf(::EvmSyncSourceStorage)
    single {
        val prefs = get<Context>().getSharedPreferences(PendingTangemImportStoreImpl.PREFS_NAME, Context.MODE_PRIVATE)
        PendingTangemImportStoreImpl(prefs, get(), get())
    } bind IPendingTangemImportStore::class



    single { get<AppDatabase>().addressLabelDao() }
    single { get<AppDatabase>().evmMethodLabelDao() }
    single { get<AppDatabase>().syncerStateDao() }
    single { get<AppDatabase>().recentAddressDao() }
    singleOf(::DeletedWalletChecker) bind IDeletedWalletChecker::class
    single { get<AppDatabase>().poisonAddressDao() }
    single { get<AppDatabase>().pendingTransactionDao() }
    single { get<AppDatabase>().locallyCreatedTransactionDao() }
    single { get<AppDatabase>().swapProviderTransactionsDao() }
    single { get<StorageRouter>().shared.pinDao() }
    single { get<StorageRouter>().shared.chartIndicatorSettingsDao() }
    singleOf(::PinDbStorage)
}

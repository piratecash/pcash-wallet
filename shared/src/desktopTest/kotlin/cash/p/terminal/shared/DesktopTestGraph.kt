package cash.p.terminal.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import cash.p.terminal.feature.market.di.marketFeatureModule
import cash.p.terminal.ledger.di.LEDGER_TOKEN_DESCRIPTORS
import cash.p.terminal.ledger.domain.LedgerAttachments
import cash.p.terminal.ledger.domain.LedgerConnector
import cash.p.terminal.ledger.domain.LedgerNotFoundException
import cash.p.terminal.ledgerkit.device.LedgerModel
import cash.p.terminal.ledgerkit.transport.LedgerTransport
import cash.p.terminal.modules.chart.ChartIndicatorStorage
import cash.p.terminal.shared.desktop.DesktopAppVersion
import cash.p.terminal.shared.desktop.DesktopChartIndicatorStorage
import cash.p.terminal.shared.desktop.desktopFeatureModule
import cash.p.terminal.network.binance.api.BinanceApi
import cash.p.terminal.network.data.AppHeadersProvider
import cash.p.terminal.network.di.networkModule
import cash.p.terminal.network.evmlabel.api.EvmLabelApi
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.network.zcash.domain.usecase.GetZcashHeightUseCase
import cash.p.terminal.shared.desktop.vault.CreateOutcome
import cash.p.terminal.shared.desktop.vault.DesktopPreferencesReset
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.shared.desktop.vault.DesktopVaultFiles
import cash.p.terminal.shared.desktop.vault.TEST_ARGON2
import cash.p.terminal.shared.desktop.vault.TEST_NOISE
import cash.p.terminal.vault.PasswordVault
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.FullCoin
import cash.p.terminal.wallet.favorites.MarketFavoritesManager
import cash.p.terminal.wallet.models.MarketGlobal
import cash.p.terminal.wallet.models.MarketInfo
import com.google.gson.Gson
import io.horizontalsystems.core.BaseCurrencyStorage
import io.horizontalsystems.core.DefaultDispatcherProvider
import io.horizontalsystems.core.DesktopSettingsStore
import io.horizontalsystems.core.ILockoutStorage
import io.horizontalsystems.core.PasswordlessMarkStorage
import io.horizontalsystems.core.MarketSettingsStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Single
import java.io.File
import java.io.IOException
import java.math.BigDecimal
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.bind
import org.koin.dsl.binds
import org.koin.dsl.module

internal val BITCOIN = Coin(uid = "bitcoin", name = "Bitcoin", code = "BTC", marketCapRank = 1)

internal const val USD_TOTAL_CAP = 1_000_000_000_000L
internal const val EUR_TOTAL_CAP = 2_000_000_000_000L

/** Starts the real desktop Koin graph with a mocked [MarketKitWrapper] and private temp storage. */
internal object DesktopTestGraph {

    private var dataDir: File? = null

    fun start(marketKit: MarketKitWrapper = marketKitMock()) {
        val dataDir = createTempDirectory().toFile().also { this.dataDir = it }
        startKoin {
            modules(
                networkModule,
                desktopFeatureModule,
                marketFeatureModule,
                testModule(marketKit, dataDir),
                networkStandIns,
            )
        }
    }

    /** As after the first unlock: the main page builds its view models over the open storage. */
    fun startUnlocked() {
        start()
        runBlocking { check(GlobalContext.get().get<DesktopVault>().create("password".toCharArray()) == CreateOutcome.SUCCESS) }
    }

    fun stop() {
        runBlocking { GlobalContext.get().get<DesktopVault>().close() }
        stopKoin()
        // deleteOnExit() skips a non-empty directory, and the vault fills this one.
        dataDir?.deleteRecursively()
        dataDir = null
    }

    fun marketKitMock(): MarketKitWrapper = mockk(relaxed = true) {
        every { marketGlobalSingle("USD") } returns Single.just(marketGlobal(USD_TOTAL_CAP))
        every { marketGlobalSingle("EUR") } returns Single.just(marketGlobal(EUR_TOTAL_CAP))
        every { topCoinsMarketInfosSingle(any(), any()) } returns Single.just(listOf(bitcoinMarketInfo()))
        every { fullCoins(listOf(BITCOIN.uid)) } returns listOf(FullCoin(BITCOIN, emptyList()))
        // A relaxed price is zero, and the balance total divides by it.
        every { coinPrice(any(), any()) } returns null
    }

    private fun testModule(marketKit: MarketKitWrapper, dataDir: File) = module {
        single { marketKit }
        single {
            MarketFavoritesManager(
                PreferenceDataStoreFactory.create { File(dataDir, "favorites.preferences_pb") },
                mockk(relaxed = true),
            )
        }
        single { DesktopSettingsStore(File(dataDir, "settings.preferences_pb")) } binds
            arrayOf(
                MarketSettingsStore::class,
                BaseCurrencyStorage::class,
                ILockoutStorage::class,
                PasswordlessMarkStorage::class,
            )
        // The vault of a test never leaves the temp directory: the real one holds the user's wallets.
        single { DesktopVaultFiles(dataDir) }
        single { PasswordVault(get<DesktopVaultFiles>().vaultFile, TEST_ARGON2) }
        single { TEST_NOISE }
        single<DesktopPreferencesReset> { mockk(relaxed = true) }
        single {
            DesktopChartIndicatorStorage(File(dataDir, "indicators.preferences_pb"), Gson(), DefaultDispatcherProvider())
        } bind ChartIndicatorStorage::class
        single<DataStore<Preferences>>(LEDGER_TOKEN_DESCRIPTORS) {
            PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                produceFile = { File(dataDir, "ledger_token_descriptors.preferences_pb") },
            )
        }
        single<LedgerConnector> { NoLedgerConnector }
        single<LedgerAttachments> { NoLedgerAttachments }
    }

    /** Over the real network module, so nothing here calls out; the headers come from `desktopApp`. */
    val networkStandIns = module {
        single<BinanceApi> { mockk(relaxed = true) }
        single<PiratePlaceRepository> { mockk(relaxed = true) }
        single<GetZcashHeightUseCase> { mockk(relaxed = true) }
        single<AppHeadersProvider> { mockk(relaxed = true) }
        single { DesktopAppVersion("1.0.0") }
        single<EvmLabelApi> { mockk { coEvery { updatesStatus() } throws IOException("No network in tests") } }
    }

    private fun marketGlobal(marketCap: Long) = MarketGlobal(
        marketCap = BigDecimal(marketCap),
        marketCapChange = null,
        defiMarketCap = null,
        defiMarketCapChange = null,
        volume = null,
        volumeChange = null,
        btcDominance = null,
        btcDominanceChange = null,
        tvl = null,
        tvlChange = null,
        etfTotalInflow = null,
        etfDailyInflow = null,
    )

    private fun bitcoinMarketInfo() = MarketInfo(
        fullCoin = FullCoin(BITCOIN, emptyList()),
        price = BigDecimal(60_000),
        priceChange1d = BigDecimal.ONE,
        priceChange24h = BigDecimal.ONE,
        priceChange7d = null,
        priceChange14d = null,
        priceChange30d = null,
        priceChange90d = null,
        priceChange200d = null,
        priceChange1y = null,
        marketCap = BigDecimal(USD_TOTAL_CAP),
        marketCapRank = 1,
        totalVolume = BigDecimal(1_000_000),
        athPercentage = null,
        atlPercentage = null,
        listedOnTopExchanges = null,
        solidCex = null,
        solidDex = null,
        goodDistribution = null,
        advice = null,
    )
}

private object NoLedgerConnector : LedgerConnector {
    override val awaitingPermission: StateFlow<Boolean> = MutableStateFlow(false)
    override val isDevicePresent: Boolean = false
    override val model: LedgerModel = LedgerModel.Unknown
    override suspend fun open(): LedgerTransport = throw LedgerNotFoundException()
}

private object NoLedgerAttachments : LedgerAttachments {
    override val attached = emptyFlow<Unit>()
}

private class TestHostOwner : LifecycleOwner, ViewModelStoreOwner {
    override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    override val viewModelStore = ViewModelStore()
}

/** The test scene has no window, so it supplies the lifecycle and ViewModel owners a real window provides. */
@Composable
internal fun TestWindowHost(content: @Composable () -> Unit) {
    val owner = remember { TestHostOwner() }
    CompositionLocalProvider(
        LocalLifecycleOwner provides owner,
        LocalViewModelStoreOwner provides owner,
        content = content,
    )
}

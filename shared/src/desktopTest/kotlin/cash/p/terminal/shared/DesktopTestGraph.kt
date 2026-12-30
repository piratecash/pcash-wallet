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
import cash.p.terminal.network.github.domain.repository.AppUpdateRepository
import cash.p.terminal.network.pirate.api.FeatureFlagsApi
import cash.p.terminal.network.pirate.domain.market.CoinCard
import cash.p.terminal.network.pirate.domain.market.CoinsPage
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository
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
        single<PlaceMarketsRepository> {
            mockk(relaxed = true) {
                coEvery { coins(any()) } returns CoinsPage(listOf(bitcoinMarketCoin()), 1)
                coEvery { coinsByIds(any(), any()) } returns listOf(bitcoinMarketCoin())
                coEvery { coinCard(any()) } returns bitcoinCard()
            }
        }
        single<GetZcashHeightUseCase> { mockk(relaxed = true) }
        single<AppHeadersProvider> { mockk(relaxed = true) }
        single { DesktopAppVersion("1.0.0") }
        single<FeatureFlagsApi> { mockk { coEvery { getFeatureFlags() } throws IOException("No network in tests") } }
        single<EvmLabelApi> { mockk { coEvery { updatesStatus() } throws IOException("No network in tests") } }
        single<AppUpdateRepository> {
            mockk {
                coEvery { getLatestRelease() } throws IOException("No network in tests")
                coEvery { getVersionHistoryMinors() } throws IOException("No network in tests")
                coEvery { getChangelogMarkdown(any(), any(), any(), any()) } throws IOException("No network in tests")
            }
        }
    }

    private fun bitcoinCard(): CoinCard = mockk(relaxed = true) {
        every { id } returns BITCOIN.uid
        every { name } returns BITCOIN.name
        every { symbol } returns BITCOIN.code
        every { rank } returns 1
    }

    private fun bitcoinMarketCoin() = MarketCoin(
        id = BITCOIN.uid,
        name = BITCOIN.name,
        symbol = BITCOIN.code,
        image = null,
        rank = 1,
        prices = mapOf("usd" to BigDecimal(60_000), "eur" to BigDecimal(55_000)),
        marketCaps = emptyMap(),
        volumes24h = emptyMap(),
        priceChanges = emptyMap(),
        isActive = true,
        isCurrency = false,
        isRealCurrency = false,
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

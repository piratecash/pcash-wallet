package cash.p.terminal.shared.desktop.session

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.execSQL
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.feature.market.di.marketFeatureModule
import cash.p.terminal.modules.chart.ChartIndicatorStorage
import cash.p.terminal.network.di.networkModule
import cash.p.terminal.shared.desktop.DesktopChartIndicatorStorage
import cash.p.terminal.shared.desktop.WalletConnectSdk
import cash.p.terminal.shared.desktop.vault.TEST_ARGON2
import cash.p.terminal.shared.desktop.vault.TEST_NOISE
import cash.p.terminal.vault.Argon2Params
import cash.p.terminal.vault.PasswordVault
import cash.p.terminal.wallet.favorites.MarketFavoritesManager
import com.google.gson.Gson
import io.horizontalsystems.core.DefaultDispatcherProvider
import cash.p.terminal.shared.DesktopTestGraph
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.shared.desktop.DesktopAppRelauncher
import cash.p.terminal.shared.desktop.DesktopWalletSession
import cash.p.terminal.shared.desktop.DesktopWipeCoordinator
import cash.p.terminal.shared.desktop.desktopFeatureModule
import cash.p.terminal.shared.desktop.vault.DesktopPreferencesReset
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.shared.desktop.vault.DesktopVaultFiles
import cash.p.terminal.shared.desktop.vault.StorageCheckpoints
import cash.p.terminal.shared.desktop.vault.TestCheckpoints
import cash.p.terminal.shared.desktop.vault.WipeOutcome
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.BaseCurrencyStorage
import io.horizontalsystems.core.DesktopSettingsStore
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.ILockoutStorage
import io.horizontalsystems.core.PasswordlessMarkStorage
import io.horizontalsystems.core.MarketSettingsStore
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.bind
import org.koin.dsl.binds
import org.koin.dsl.module
import java.io.File
import java.util.UUID
import cash.p.terminal.wallet.MnemonicScheme

/**
 * One desktop process over the real Koin graph and a private data directory: [restart] keeps the directory,
 * like quitting and starting the app again. The network and the wallet list (it needs the market catalog) are mocked.
 */
internal class DesktopWalletGraph(
    val dataDirectory: File,
    val piratePlaceRepository: PiratePlaceRepository = mockk(relaxed = true),
    private val argon2: Argon2Params = TEST_ARGON2,
    private val walletConnectSdk: WalletConnectSdk = TestWalletConnectSdk(IOException("No WalletConnect in tests")),
) {
    // A process holds one DataStore per file, and a restart in the same JVM cannot release the first one.
    private val settingsStore = DesktopSettingsStore(File(dataDirectory, "settings.preferences_pb"))
    private val chartIndicatorStorage = DesktopChartIndicatorStorage(
        File(dataDirectory, "chart_indicators.preferences_pb"), Gson(), DefaultDispatcherProvider(),
    )
    private lateinit var scope: CoroutineScope
    lateinit var koin: Koin
        private set

    val vault: DesktopVault get() = koin.get()
    val accountManager: IAccountManager get() = koin.get()
    val checkPremiumUseCase: CheckPremiumUseCase get() = koin.get()

    /** What the mocked wallet list holds; the adapters follow it. */
    val activeWallets = MutableStateFlow<List<Wallet>>(emptyList())

    val checkpoints = TestCheckpoints()

    /** A test never starts a second app process. */
    val relauncher = mockk<DesktopAppRelauncher> { every { relaunch(any()) } returns true }

    /** As the real wallet list: the wallets of an account that is no longer visible leave it. */
    fun followVisibleAccounts() {
        scope.launch {
            accountManager.accountsFlow.collect { accounts ->
                val visible = accounts.mapTo(mutableSetOf()) { it.id }
                activeWallets.update { wallets -> wallets.filter { it.account.id in visible } }
            }
        }
    }

    fun start(): DesktopWalletGraph = apply {
        // As desktop main(): the kits' crypto provider.
        EthereumKit.init()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        koin = startKoin {
            modules(networkModule, marketFeatureModule, desktopFeatureModule, DesktopTestGraph.networkStandIns, testModule())
        }.koin
        koin.get<DesktopWalletSession>().start(scope)
        koin.get<DesktopWipeCoordinator>().start(scope)
    }

    suspend fun restart() {
        stop()
        start()
    }

    /** The warm-up reads on real IO threads; stopped first, it cannot fail in the background of another test. */
    suspend fun wipe(): WipeOutcome {
        checkPremiumUseCase.stopWarmUp()
        return vault.wipe()
    }

    /** The wipe ends the process; the next vault belongs to a new one. */
    suspend fun wipeAndRelaunch(): WipeOutcome = wipe().also { restart() }

    suspend fun closeVault() {
        checkPremiumUseCase.stopWarmUp()
        vault.close()
    }

    suspend fun stop() {
        try {
            closeVault()
        } finally {
            scope.cancel()
            stopKoin()
        }
    }

    private fun testModule() = module {
        // The vault of a test never leaves the temp directory: the real one holds the user's wallets.
        single { DesktopVaultFiles(dataDirectory) }
        single { get<DesktopVaultFiles>().run { PasswordVault(vaultFile, argon2, actionsFile) } }
        single { TEST_NOISE }
        single { settingsStore } binds arrayOf(
            MarketSettingsStore::class,
            BaseCurrencyStorage::class,
            ILockoutStorage::class,
            PasswordlessMarkStorage::class,
        )
        single<DesktopPreferencesReset> { mockk(relaxed = true) }
        single<DispatcherProvider> { TestDispatcherProvider(Dispatchers.Unconfined, scope) }
        single { piratePlaceRepository }
        single { relauncher }
        single { walletConnectSdk }
        single<StorageCheckpoints> { checkpoints }
        single { chartIndicatorStorage } bind ChartIndicatorStorage::class
        single<MarketFavoritesManager> { mockk { coEvery { getAll() } returns emptyList() } }
        single<IWalletManager> {
            val wallets = activeWallets
            mockk(relaxed = true) {
                every { activeWalletsFlow } returns wallets
                every { activeWallets } answers { wallets.value }
            }
        }
    }
}

/** Opens the databases the real SDK opens and keeps them open, without its network; then fails when [failure] is given. */
internal class TestWalletConnectSdk(
    private val failure: Throwable? = null,
    private val onShutdown: () -> Unit = {},
) : WalletConnectSdk {
    val directories = mutableListOf<File>()
    val connections = mutableListOf<Connection>()

    override fun initialize(storageDirectory: File, databaseDriver: SQLiteDriver) {
        directories += storageDirectory
        SDK_DATABASES.forEach { name ->
            val connection = Connection(databaseDriver.open(File(storageDirectory, name).path), storageDirectory)
            connections += connection
            connection.execSQL("CREATE TABLE IF NOT EXISTS wc_topics (id TEXT)")
        }
        failure?.let { throw it }
    }

    override suspend fun shutdown() {
        onShutdown()
        connections.filterNot { it.isClosed }.forEach { it.close() }
    }

    class Connection(
        private val connection: SQLiteConnection,
        val directory: File,
    ) : SQLiteConnection by connection {
        var isClosed = false
            private set
        var closedBeforeTheErase = false
            private set

        override fun close() {
            isClosed = true
            closedBeforeTheErase = directory.exists()
            connection.close()
        }
    }

    private companion object {
        val SDK_DATABASES = listOf("WalletConnectKeys.db", "WalletConnectAndroidCore.db", "WalletConnectV2.db")
    }
}

/** The BIP-39 test vector: a public phrase that no real wallet uses. */
internal val TEST_WORDS = List(11) { "abandon" } + "about"

internal fun mnemonicAccount(isBackedUp: Boolean, words: List<String> = TEST_WORDS) = Account(
    id = UUID.randomUUID().toString(),
    name = "Wallet",
    type = AccountType.Mnemonic(words, passphrase = "", scheme = MnemonicScheme.Standard),
    origin = AccountOrigin.Created,
    level = 0,
    isBackedUp = isBackedUp,
)

/** Every file of the data directory, so a check covers the database, its WAL and the kit databases. */
internal fun File.anyFileContains(text: String): Boolean =
    walkTopDown().filter(File::isFile).any { String(it.readBytes(), Charsets.ISO_8859_1).contains(text) }

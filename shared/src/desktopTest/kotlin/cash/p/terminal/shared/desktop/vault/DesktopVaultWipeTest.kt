package cash.p.terminal.shared.desktop.vault

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.crash.CrashSharing
import cash.p.terminal.core.managers.DefaultCurrencyManager
import cash.p.terminal.entities.SyncerState
import cash.p.terminal.entities.LaunchPage
import cash.p.terminal.modules.balance.BalanceViewTypeManager
import cash.p.terminal.modules.chart.ChartIndicatorManager
import cash.p.terminal.modules.settings.appearance.LaunchScreenService
import cash.p.terminal.modules.settings.appearance.PriceChangeInterval
import cash.p.terminal.modules.theme.ThemeService
import cash.p.terminal.modules.theme.ThemeType
import cash.p.terminal.shared.desktop.DesktopAppearanceSettingsStore
import cash.p.terminal.shared.desktop.balanceHiddenManager
import cash.p.terminal.shared.desktop.backup.DesktopSettingsBackupFixture
import cash.p.terminal.wallet.balance.BalanceViewType
import cash.p.terminal.modules.chart.ChartIndicatorSetting
import cash.p.terminal.shared.desktop.DesktopChartIndicatorStorage
import cash.p.terminal.vault.PasswordVault
import cash.p.terminal.wallet.favorites.MarketFavoritesManager
import com.google.gson.Gson
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DesktopLanguageManager
import io.horizontalsystems.core.DesktopSettingsStore
import io.mockk.Runs
import io.mockk.andThenJust
import io.mockk.every
import io.mockk.mockk
import io.mockk.verifyOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeTrue
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermission
import java.util.Locale
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopVaultWipeTest {

    private val fixture = DesktopVaultFixture()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dispatcherProvider = TestDispatcherProvider(Dispatchers.Unconfined, scope)
    private val publicCache = File(fixture.dataDirectory, "market-http-cache").apply { mkdirs() }

    @AfterTest
    fun tearDown() = fixture.tearDown()

    @Test
    fun wipe_unlockedVault_erasesTheDataAndResetsTheOpenStores() = runTest {
        val settingsStore = DesktopSettingsStore(File(fixture.dataDirectory, "settings.preferences_pb"), scope)
        val favoritesManager = favoritesManager()
        val currencyManager = DefaultCurrencyManager(settingsStore)
        val indicatorStorage = DesktopChartIndicatorStorage(
            File(fixture.dataDirectory, "indicators.preferences_pb"),
            Gson(),
            dispatcherProvider,
        )
        val chartIndicatorManager = ChartIndicatorManager(indicatorStorage, settingsStore)
        val languageManager = DesktopLanguageManager(settingsStore)
        val ledgerTokenDescriptors = ledgerTokenDescriptors()
        val systemLocaleTag = Locale.getDefault().toLanguageTag()
        val vault = vault(
            settingsStore = settingsStore,
            favoritesManager = favoritesManager,
            currencyManager = currencyManager,
            chartIndicatorManager = chartIndicatorManager,
            languageManager = languageManager,
            ledgerTokenDescriptors = ledgerTokenDescriptors,
        )

        vault.create(password())
        session(vault).shared.syncerStateDao().insert(SyncerState("height", "42"))
        fixture.files.contactsFile.apply { parentFile?.mkdirs() }.writeText("sealed")
        settingsStore.launchPage = "market"
        currencyManager.setBaseCurrencyCode("EUR")
        favoritesManager.add("bitcoin")
        languageManager.currentLocaleTag = "ru"
        indicatorStorage.insertAll(listOf(ChartIndicatorSetting.defaults().first().copy(enabled = false)))
        ledgerTokenDescriptors.edit { it[stringPreferencesKey("1:0xabc")] = "deadbeef" }

        assertEquals(WipeOutcome.SUCCESS, vault.wipe())

        assertEquals(DesktopVaultState.NoVault, vault.state.value)
        assertFalse(fixture.files.vaultFile.exists())
        assertFalse(fixture.files.vaultDirectory.exists())
        assertFalse(fixture.files.contactsFile.exists())
        assertEquals(null, settingsStore.launchPage)
        assertEquals(emptySet(), favoritesManager.favoriteCoinUids.first())
        assertEquals(DefaultCurrencyManager.DEFAULT_CURRENCY_CODE, currencyManager.baseCurrency.code)
        assertTrue(ledgerTokenDescriptors.data.first().asMap().isEmpty())
        assertEquals(
            ChartIndicatorSetting.defaults().map { it.id to it.enabled },
            indicatorStorage.all().map { it.id to it.enabled },
        )
        assertEquals(systemLocaleTag, languageManager.currentLocaleTag)
        assertEquals(systemLocaleTag, Locale.getDefault().toLanguageTag())
        assertTrue(publicCache.exists())

        val nextProcessVault = vault(
            settingsStore = settingsStore,
            favoritesManager = favoritesManager,
            currencyManager = currencyManager,
            chartIndicatorManager = chartIndicatorManager,
            languageManager = languageManager,
            ledgerTokenDescriptors = ledgerTokenDescriptors,
        )
        assertEquals(CreateOutcome.SUCCESS, nextProcessVault.create(password()))
        assertTrue(fixture.files.vaultFile.exists())
    }

    @Test
    fun wipe_appearanceChanged_putsTheManagersAndStoredValuesBackToDefaults() = runTest {
        val settingsStore = DesktopSettingsStore(File(fixture.dataDirectory, "settings.preferences_pb"), scope)
        val appearanceStore = DesktopAppearanceSettingsStore(settingsStore)
        val themeService = ThemeService(appearanceStore)
        val launchScreenService = LaunchScreenService(appearanceStore)
        val balanceViewTypeManager = BalanceViewTypeManager(appearanceStore)
        val balanceHiddenManager = balanceHiddenManager(settingsStore, dispatcherProvider)
        val vault = vault(
            settingsStore = settingsStore,
            themeService = themeService,
            launchScreenService = launchScreenService,
            balanceViewTypeManager = balanceViewTypeManager,
        )
        vault.create(password())
        themeService.setThemeType(ThemeType.Dark)
        launchScreenService.setLaunchScreen(LaunchPage.Market)
        balanceViewTypeManager.setViewType(BalanceViewType.FiatThenCoin)
        appearanceStore.marketsTabEnabled = false
        appearanceStore.balanceTabButtonsEnabled = false
        appearanceStore.priceChangeInterval = PriceChangeInterval.FROM_UTC_MIDNIGHT
        balanceHiddenManager.setBalanceAutoHidden(true)

        assertEquals(WipeOutcome.SUCCESS, vault.wipe())

        assertEquals(ThemeType.System, themeService.optionsFlow.value.selected)
        assertEquals(LaunchPage.Auto, launchScreenService.optionsFlow.value.selected)
        assertEquals(BalanceViewType.CoinThenFiat, balanceViewTypeManager.balanceViewTypeFlow.value)
        assertTrue(appearanceStore.marketsTabEnabledFlow.value)
        assertTrue(appearanceStore.balanceTabButtonsEnabledFlow.value)
        assertEquals(PriceChangeInterval.LAST_24H, appearanceStore.priceChangeIntervalFlow.value)
        assertFalse(balanceHiddenManager.balanceAutoHidden)
    }

    @Test
    fun wipe_restoredBackupSettings_newVaultExportsTheDefaults() = runTest {
        val backupFixture = DesktopSettingsBackupFixture()
        try {
            val defaults = backupFixture.export()
            backupFixture.backup.restore(DesktopSettingsBackupFixture.androidSettings(), DesktopSettingsBackupFixture.PASSPHRASE)
            assertNotEquals(defaults, backupFixture.export())

            assertEquals(WipeOutcome.SUCCESS, backupFixture.vault.wipe())
            backupFixture.relaunchVault()
            assertEquals(CreateOutcome.SUCCESS, backupFixture.vault.create(password()))

            assertEquals(defaults, backupFixture.export())
        } finally {
            backupFixture.tearDown()
        }
    }

    @Test
    fun wipe_orphanSlotTemp_deletesItToo() = runTest {
        val vault = fixture.vault()
        vault.create(password())
        val orphan = File(fixture.dataDirectory, "vault.pcv.123.tmp").apply { writeBytes(byteArrayOf(1)) }

        assertEquals(WipeOutcome.SUCCESS, vault.wipe())

        assertFalse(orphan.exists())
    }

    @Test
    fun wipe_dataDirectoryCannotBeListed_failsWithoutClaimingTheSlotsAreGone() = runTest {
        val directory = fixture.dataDirectory.toPath()
        assumeTrue(Files.getFileAttributeView(directory, PosixFileAttributeView::class.java) != null)
        val vault = fixture.vault()
        vault.create(password())
        val orphan = File(fixture.dataDirectory, "vault.pcv.123.tmp").apply { writeBytes(byteArrayOf(1)) }
        val permissions = Files.getPosixFilePermissions(directory)
        Files.setPosixFilePermissions(
            directory,
            setOf(PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE),
        )

        try {
            assertEquals(WipeOutcome.FAILED, vault.wipe())

            assertEquals(DesktopVaultState.Locked, vault.state.value)
            assertTrue(orphan.exists())
        } finally {
            Files.setPosixFilePermissions(directory, permissions)
        }

        assertEquals(WipeOutcome.SUCCESS, vault.wipe())
        assertFalse(orphan.exists())
    }

    @Test
    fun wipe_slotFileCannotBeDeleted_failsAndStaysLocked() = runTest {
        // A non-empty directory in the slot file's place makes File.delete fail on every OS.
        File(fixture.files.vaultFile, "content").apply { parentFile.mkdirs() }.writeBytes(byteArrayOf(1))
        val vault = fixture.vault()

        assertEquals(WipeOutcome.FAILED, vault.wipe())

        assertEquals(DesktopVaultState.Locked, vault.state.value)
    }

    @Test
    fun wipe_settingsResetFails_staysLockedAndTheRetryFinishesTheReset() = runTest {
        val settingsStore = mockk<DesktopSettingsStore>(relaxed = true)
        every { settingsStore.clearAll() } throws IOException("datastore is busy") andThenJust Runs
        val vault = vault(settingsStore = settingsStore)
        vault.create(password())

        assertEquals(WipeOutcome.FAILED, vault.wipe())
        assertEquals(DesktopVaultState.Locked, vault.state.value)
        assertEquals(DesktopVaultState.Locked, vault(settingsStore = settingsStore).state.value)

        assertEquals(WipeOutcome.SUCCESS, vault.wipe())
        assertEquals(DesktopVaultState.NoVault, vault.state.value)
    }

    @Test
    fun wipe_failsWithAnUnlockQueuedBehindIt_neverOpensTheStorageAgain() = runTest {
        val settingsStore = mockk<DesktopSettingsStore>(relaxed = true)
        val vault = vault(settingsStore = settingsStore)
        vault.create(password())
        lateinit var queuedUnlock: Deferred<UnlockOutcome>
        every { settingsStore.clearAll() } answers {
            queuedUnlock = async(start = CoroutineStart.UNDISPATCHED) { vault.unlock(password()) }
            throw IOException("datastore is busy")
        }

        assertEquals(WipeOutcome.FAILED, vault.wipe())

        assertEquals(UnlockOutcome.StorageUnavailable, queuedUnlock.await())
        assertNull(vault.openSession())
        assertEquals(DesktopVaultState.Locked, vault.state.value)
    }

    @Test
    fun wipe_slotDeletionFailsWithAnotherLanguage_keepsTheLanguageOnScreen() = runTest {
        val originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try {
            val settingsStore = DesktopSettingsStore(File(fixture.dataDirectory, "settings.preferences_pb"), scope)
            val languageManager = DesktopLanguageManager(settingsStore)
            languageManager.currentLocaleTag = "ru"
            File(fixture.files.vaultFile, "content").apply { parentFile.mkdirs() }.writeBytes(byteArrayOf(1))
            val vault = vault(settingsStore = settingsStore, languageManager = languageManager)

            assertEquals(WipeOutcome.FAILED, vault.wipe())

            assertEquals("ru", languageManager.localeTag.value)
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    fun wipe_unlockedVault_closesWalletLayerBeforeResettingPreferences() = runTest {
        val settingsStore = mockk<DesktopSettingsStore>(relaxed = true)
        var closingsAtReset = -1
        every { settingsStore.clearAll() } answers { closingsAtReset = fixture.walletLayer.sessionClosings }
        val vault = vault(settingsStore = settingsStore)
        vault.create(password())

        assertEquals(WipeOutcome.SUCCESS, vault.wipe())

        assertEquals(1, fixture.walletLayer.sessionClosings)
        assertEquals(1, closingsAtReset)
    }

    @Test
    fun wipe_unlockedVault_resetsCrashSharingAfterItsStoredChoiceIsErased() = runTest {
        val settingsStore = mockk<DesktopSettingsStore>(relaxed = true)
        val crashSharing = mockk<CrashSharing>(relaxed = true)
        val vault = vault(settingsStore = settingsStore, crashSharing = crashSharing)
        vault.create(password())

        assertEquals(WipeOutcome.SUCCESS, vault.wipe())

        verifyOrder {
            settingsStore.clearAll()
            crashSharing.reset()
        }
    }

    @Test
    fun close_unlockedVault_closesWalletLayerOnce() = runTest {
        val vault = vault()
        vault.create(password())

        vault.close()
        vault.close()

        assertEquals(1, fixture.walletLayer.sessionClosings)
    }

    private fun favoritesManager() = MarketFavoritesManager(
        PreferenceDataStoreFactory.create(scope = scope) { File(fixture.dataDirectory, "favorites.preferences_pb") },
        mockk(relaxed = true),
    )

    private fun ledgerTokenDescriptors() = PreferenceDataStoreFactory.create(scope = scope) {
        File(fixture.dataDirectory, "ledger_token_descriptors.preferences_pb")
    }

    private fun vault(
        settingsStore: DesktopSettingsStore = mockk(relaxed = true),
        favoritesManager: MarketFavoritesManager = mockk(relaxed = true),
        currencyManager: CurrencyManager = mockk(relaxed = true),
        chartIndicatorManager: ChartIndicatorManager = mockk(relaxed = true),
        languageManager: DesktopLanguageManager = mockk(relaxed = true),
        themeService: ThemeService = mockk(relaxed = true),
        launchScreenService: LaunchScreenService = mockk(relaxed = true),
        balanceViewTypeManager: BalanceViewTypeManager = mockk(relaxed = true),
        ledgerTokenDescriptors: DataStore<Preferences> = mockk(relaxed = true),
        crashSharing: CrashSharing = mockk(relaxed = true),
    ) = DesktopVault(
        files = fixture.files,
        passwordVault = PasswordVault(fixture.files.vaultFile, TEST_ARGON2),
        lockoutManager = fixture.lockoutManager,
        passwordlessMark = settingsStore,
        preferencesReset = DesktopPreferencesReset(
            settingsStore = settingsStore,
            favoritesManager = favoritesManager,
            currencyManager = currencyManager,
            chartIndicatorManager = chartIndicatorManager,
            languageManager = languageManager,
            appearanceReset = DesktopAppearanceReset(themeService, launchScreenService, balanceViewTypeManager),
            ledgerTokenDescriptors = ledgerTokenDescriptors,
            crashSharing = crashSharing,
        ),
        dispatcherProvider = dispatcherProvider,
        driverFactory = DefaultSqlCipherDriverFactory(),
        checkpoints = NoStorageCheckpoints,
        walletLayer = lazyOf(fixture.walletLayer),
        noise = TEST_NOISE,
    )

    private fun session(vault: DesktopVault): DesktopStorageSession =
        (vault.state.value as DesktopVaultState.Unlocked).session
}

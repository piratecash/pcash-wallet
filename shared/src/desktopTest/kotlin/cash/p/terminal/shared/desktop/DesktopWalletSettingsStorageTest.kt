package cash.p.terminal.shared.desktop

import cash.p.terminal.entities.AppVersion
import cash.p.terminal.modules.amount.AmountInputType
import cash.p.terminal.modules.softwareupdate.domain.UpdateCheckInterval
import cash.p.terminal.wallet.amount.BitcoinUnit
import io.horizontalsystems.core.DesktopSettingsStore
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopWalletSettingsStorageTest {

    private val directory = Files.createTempDirectory("wallet-settings-store").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val settingsStore = DesktopSettingsStore(File(directory, "settings.preferences_pb"), scope)
    private val storage = DesktopWalletSettingsStorage(settingsStore, mockk(relaxed = true), mockk(relaxed = true))

    @AfterTest
    fun tearDown() {
        scope.cancel()
        directory.deleteRecursively()
    }

    @Test
    fun sendSettings_nothingStored_returnTheAndroidDefaults() {
        assertNull(storage.amountInputType)
        assertTrue(storage.rbfEnabled)
        assertFalse(storage.utxoExpertModeEnabled)
        assertFalse(storage.utxoExpertModeEnabledFlow.value)
        assertFalse(storage.swapMevProtectionEnabled)
        assertFalse(storage.transferPasscodeEnabled)
        assertTrue(storage.smartMiddleEnabled)
        assertTrue(storage.smartMiddleEnabledFlow.value)
    }

    @Test
    fun sendSettings_written_areReadBackAndTheFlowFollows() {
        storage.amountInputType = AmountInputType.CURRENCY
        storage.rbfEnabled = false
        storage.utxoExpertModeEnabled = true
        storage.swapMevProtectionEnabled = true
        storage.transferPasscodeEnabled = true
        storage.smartMiddleEnabled = false

        assertEquals(AmountInputType.CURRENCY, storage.amountInputType)
        assertFalse(storage.rbfEnabled)
        assertTrue(storage.utxoExpertModeEnabled)
        assertTrue(storage.utxoExpertModeEnabledFlow.value)
        assertTrue(storage.swapMevProtectionEnabled)
        assertTrue(storage.transferPasscodeEnabled)
        assertFalse(storage.smartMiddleEnabled)
        assertFalse(storage.smartMiddleEnabledFlow.value)

        storage.amountInputType = null
        assertNull(storage.amountInputType)
    }

    @Test
    fun amountDisplay_written_isReadBackAndTheFlowFollows() {
        assertEquals(BitcoinUnit.Btc, storage.bitcoinUnitFlow.value)
        assertTrue(storage.isRoundingAmountMainPageFlow.value)

        storage.bitcoinUnit = BitcoinUnit.Sats
        storage.isRoundingAmountMainPage = false

        assertEquals(BitcoinUnit.Sats, storage.bitcoinUnit)
        assertEquals(BitcoinUnit.Sats, storage.bitcoinUnitFlow.value)
        assertFalse(storage.isRoundingAmountMainPage)
        assertFalse(storage.isRoundingAmountMainPageFlow.value)
    }

    @Test
    fun bitcoinUnit_unknownStoredValue_isBtc() {
        settingsStore.setString("bitcoinUnit", "Bits")

        assertEquals(BitcoinUnit.Btc, storage.bitcoinUnit)
    }

    @Test
    fun swapProvidersAndFeatureFlags_written_areReadBack() {
        assertEquals(emptySet(), storage.disabledProviderIds)
        assertNull(storage.backendProviders)
        assertNull(storage.featureFlags)
        assertEquals(0L, storage.featureFlagsUpdatedAt)

        storage.disabledProviderIds = setOf("oneinch", "changenow")
        storage.backendProviders = """[{"name":"changelly"}]"""
        storage.featureFlags = """{"markets":{"enabled":false}}"""
        storage.featureFlagsUpdatedAt = 1_700_000_000_000L

        assertEquals(setOf("oneinch", "changenow"), storage.disabledProviderIds)
        assertEquals("""[{"name":"changelly"}]""", storage.backendProviders)
        val reopened = DesktopWalletSettingsStorage(settingsStore, mockk(relaxed = true), mockk(relaxed = true))
        assertEquals("""{"markets":{"enabled":false}}""", reopened.featureFlags)
        assertEquals(1_700_000_000_000L, reopened.featureFlagsUpdatedAt)
    }

    @Test
    fun releaseNotes_nothingStored_showsAfterUpdateAndHasNoShownVersion() {
        assertTrue(storage.showChangelogAfterUpdate)
        assertNull(storage.changelogShownForAppVersion)
    }

    @Test
    fun releaseNotes_written_isReadBack() {
        storage.showChangelogAfterUpdate = false
        storage.changelogShownForAppVersion = "1.2.3"

        assertFalse(storage.showChangelogAfterUpdate)
        assertEquals("1.2.3", storage.changelogShownForAppVersion)
    }

    @Test
    fun appUpdate_nothingStored_checksDailyAndHasNoKnownVersion() {
        assertEquals(UpdateCheckInterval.DAY, storage.updateCheckInterval)
        assertEquals(0L, storage.lastUpdateCheckTimestamp)
        assertNull(storage.latestKnownVersion)
    }

    @Test
    fun appUpdate_written_isReadBackAndVersionCanBeForgotten() {
        storage.updateCheckInterval = UpdateCheckInterval.WEEK
        storage.lastUpdateCheckTimestamp = 1_700_000_000_000L
        storage.latestKnownVersion = "2.4.0"

        assertEquals(UpdateCheckInterval.WEEK, storage.updateCheckInterval)
        assertEquals(1_700_000_000_000L, storage.lastUpdateCheckTimestamp)
        assertEquals("2.4.0", storage.latestKnownVersion)

        storage.latestKnownVersion = null
        assertNull(storage.latestKnownVersion)
    }

    @Test
    fun appVersions_written_isReadBack() {
        val versions = listOf(AppVersion("1.0.0", 10L), AppVersion("1.1.0", 20L))
        assertEquals(emptyList(), storage.appVersions)

        storage.appVersions = versions

        assertEquals(versions, storage.appVersions)
    }

    @Test
    fun nftSettings_nothingStored_showCollectionsWithNoDismissedHints() {
        assertTrue(storage.showNftCollections)
        assertTrue(storage.showNftCollectionsFlow.value)
        assertEquals(emptySet(), storage.dismissedNftVersionHints)
    }

    @Test
    fun nftSettings_written_areReadBackAndTheFlowFollows() {
        storage.showNftCollections = false

        assertFalse(storage.showNftCollections)
        assertFalse(storage.showNftCollectionsFlow.value)
    }

    @Test
    fun appVersions_corruptValue_isEmpty() {
        settingsStore.setString("appVersions", "{not json")

        assertEquals(emptyList(), storage.appVersions)
    }
}

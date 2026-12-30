package cash.p.terminal.core.managers

import cash.p.terminal.core.storage.BlockchainSettingDao
import cash.p.terminal.core.storage.BlockchainSettingsStorage
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.entities.BlockchainSettingRecord
import cash.p.zcash.DEFAULT_PRIVATE_LOOKUP_URL
import cash.p.zcash.PrivateLookupConfig
import cash.p.zcash.PrivateLookupMode
import cash.p.zcash.ZcashSdk
import cash.p.zcash.isPrivateLookupUrl
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val OWN_URL = "https://search.example.com"
private const val INVALID_URL = "http://search.example.com"

class ZcashPrivateLookupManagerTest {

    private val rows = mutableMapOf<String, BlockchainSettingRecord>()
    private val dao = mockk<BlockchainSettingDao> {
        every { getBlockchainSetting(any(), any()) } answers { rows[secondArg()] }
        every { insert(any()) } answers { firstArg<BlockchainSettingRecord>().let { rows[it.key] = it } }
    }
    private val router = mockk<StorageRouter> { every { shared.blockchainSettingDao() } returns dao }
    private val storage = BlockchainSettingsStorage(router)
    private val manager = ZcashPrivateLookupManager(storage)

    @Before
    fun setUp() {
        mockkStatic("cash.p.zcash.ZcashSdkKt")
        every { ZcashSdk.isPrivateLookupUrl(any()) } answers { secondArg<String>().startsWith("https://") }
    }

    @After
    fun tearDown() = unmockkAll()

    private fun TestScope.changes() = mutableListOf<PrivateLookupConfig>().also { seen ->
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            manager.changedFlow.collect { seen += manager.config }
        }
    }

    @Test
    fun config_nothingStored_isOffWithTheDefaultServer() {
        assertEquals(PrivateLookupConfig(PrivateLookupMode.OFF, DEFAULT_PRIVATE_LOOKUP_URL), manager.config)
    }

    @Test
    fun config_unknownStoredMode_isPrivate() {
        storage.zcashPrivateLookup = listOf("when_possible")

        assertEquals(PrivateLookupMode.ON, manager.config.mode)
    }

    @Test
    fun select_everyMode_isReadBackAndReported() = runTest {
        val changes = changes()
        manager.setServer(OWN_URL)

        val modes = listOf(PrivateLookupMode.ON, PrivateLookupMode.OFF)
        modes.forEach(manager::select)

        assertEquals((listOf(PrivateLookupMode.OFF) + modes).map { PrivateLookupConfig(it, OWN_URL) }, changes)
    }

    @Test
    fun restore_databaseWriteFails_leavesNoHalfOfTheSettingBehind() {
        every { dao.insert(any()) } answers {
            firstArg<BlockchainSettingRecord>().let { rows[it.key] = it }
        } andThenThrows IllegalStateException("disk is full")

        tryOrNull { manager.restore(PrivateLookupMode.ON, OWN_URL) }

        assertEquals(PrivateLookupConfig(PrivateLookupMode.ON, OWN_URL), manager.config)
    }

    @Test
    fun select_currentMode_reportsNothing() = runTest {
        val changes = changes()

        manager.select(PrivateLookupMode.OFF)

        assertTrue(changes.isEmpty())
    }

    @Test
    fun setServer_invalidUrl_keepsTheCurrentOne() = runTest {
        val changes = changes()

        assertFalse(manager.setServer(INVALID_URL))

        assertEquals(DEFAULT_PRIVATE_LOOKUP_URL, manager.config.url)
        assertTrue(changes.isEmpty())
    }

    @Test
    fun restore_stricterMode_takesTheModeAndTheServer() {
        manager.restore(PrivateLookupMode.ON, OWN_URL)

        assertEquals(PrivateLookupConfig(PrivateLookupMode.ON, OWN_URL), manager.config)
    }

    @Test
    fun restore_weakerMode_keepsTheModeAndTheServer() {
        manager.select(PrivateLookupMode.ON)

        manager.restore(PrivateLookupMode.OFF, OWN_URL)

        assertEquals(PrivateLookupConfig(PrivateLookupMode.ON, DEFAULT_PRIVATE_LOOKUP_URL), manager.config)
    }

    @Test
    fun restore_invalidUrl_usesTheDefaultServer() {
        manager.restore(PrivateLookupMode.ON, INVALID_URL)

        assertEquals(PrivateLookupConfig(PrivateLookupMode.ON, DEFAULT_PRIVATE_LOOKUP_URL), manager.config)
    }
}

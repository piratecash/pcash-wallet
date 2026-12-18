package cash.p.terminal.ledger.bitcoin

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import cash.p.terminal.ledger.FakeKeyFetcher
import cash.p.terminal.ledger.FakeLedgerDevice
import cash.p.terminal.ledger.bitcoin.BtcTxFixtures.bitcoinBip84
import cash.p.terminal.ledger.bitcoin.BtcTxFixtures.bitcoinBip86
import cash.p.terminal.ledger.bitcoin.BtcTxFixtures.storedKey
import cash.p.terminal.ledger.domain.LedgerAppAccess
import cash.p.terminal.ledger.domain.LedgerAppKeyFetchers
import cash.p.terminal.ledger.domain.LedgerConnector
import cash.p.terminal.ledger.domain.LedgerIdentityMismatchException
import cash.p.terminal.ledger.domain.LedgerKeyReader
import cash.p.terminal.ledger.domain.LedgerUserOperations
import cash.p.terminal.ledger.ethereum.InMemoryPreferences
import cash.p.terminal.ledgerkit.LedgerSession
import cash.p.terminal.ledgerkit.apdu.StatusWord
import cash.p.terminal.ledgerkit.device.LedgerModel
import cash.p.terminal.ledgerkit.transport.LedgerTransport
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.hdwalletkit.Utils
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerTaprootSafetyTest {

    private val preferences = InMemoryPreferences()
    private val account = mockk<Account> {
        every { id } returns ACCOUNT_ID
        every { isHardwareWalletAccount } returns true
    }

    @Test
    fun requiredVersion_nanoS_usesPatchThreshold2_2_10() = runTest {
        mapOf("2.2.9" to "2.2.10", "2.2.10" to null, "2.2.11" to null, "2.3.0" to null).forEach { (version, expected) ->
            val ledger = Ledger(version, model = LedgerModel.NanoS)

            ledger.reader.read(listOf(bitcoinBip86, bitcoinBip84), expectedConnection = null) {}

            assertEquals(expected, ledger.requiredVersion(TAPROOT_KEY, LedgerModel.NanoS.name), version)
            assertEquals("2.2.10", ledger.requiredVersion(SEGWIT_KEY, LedgerModel.NanoS.name), version)
        }
    }

    @Test
    fun requiredVersion_otherModels_useThreshold2_6_0() = runTest {
        val otherModels = LedgerModel.entries.filter { it != LedgerModel.NanoS }
        val cases = mapOf("2.2.10" to "2.6.0", "2.5.1" to "2.6.0", "2.6.0" to null, "2.10.0" to null)
        otherModels.forEach { model ->
            cases.forEach { (version, expected) ->
                val ledger = Ledger(version, model = model)

                ledger.reader.read(listOf(bitcoinBip86, bitcoinBip84), expectedConnection = null) {}

                assertEquals(expected, ledger.requiredVersion(TAPROOT_KEY, model.name), "${model.name} $version")
                assertEquals("2.6.0", ledger.requiredVersion(SEGWIT_KEY, model.name), "${model.name} $version")
            }
        }
    }

    @Test
    fun requiredVersion_appUpdatedBeforeNextOperation_clearsWarning() = runTest {
        listOf(
            Triple(LedgerModel.NanoS, "2.2.9", "2.2.10"),
            Triple(LedgerModel.NanoSPlus, "2.5.1", "2.6.0"),
        ).forEach { (model, oldVersion, fixedVersion) ->
            val store = InMemoryPreferences()
            Ledger(oldVersion, model = model, preferences = store).use()
            val updated = Ledger(fixedVersion, model = model, preferences = store)
            assertEquals(fixedVersion, updated.requiredVersion(TAPROOT_KEY, model.name))

            updated.use()

            assertNull(updated.requiredVersion(TAPROOT_KEY, model.name))
        }
    }

    @Test
    fun requiredVersion_unparseableOrPrereleaseVersion_warnsAndInvalidatesPreviousSafeRecord() = runTest {
        listOf("2.2.10-rc1", "2.6.0.1", "2.6.invalid").forEach { version ->
            val store = InMemoryPreferences()
            val unknown = Ledger(version, model = LedgerModel.NanoS, preferences = store)
            unknown.use()
            assertEquals("2.2.10", unknown.requiredVersion(TAPROOT_KEY, LedgerModel.NanoS.name), version)

            val fixed = Ledger("2.2.10", model = LedgerModel.NanoS, preferences = store)
            fixed.use()
            assertNull(fixed.requiredVersion(TAPROOT_KEY, LedgerModel.NanoS.name), version)

            val downgraded = Ledger(version, model = LedgerModel.NanoS, preferences = store)
            assertEquals(RESULT, downgraded.use())
            assertEquals("2.2.10", downgraded.requiredVersion(TAPROOT_KEY, LedgerModel.NanoS.name), version)
        }
    }

    @Test
    fun refresh_malformedOrUnsupportedFormatAppInfo_invalidatesPreviousSafeRecord() = runTest {
        val ok = byteArrayOf((StatusWord.OK shr 8).toByte(), StatusWord.OK.toByte())
        val truncated = byteArrayOf(1, 7) + "Bitcoin".encodeToByteArray() + ok
        val unsupportedFormat = byteArrayOf(2, 7) + "Bitcoin".encodeToByteArray() +
            byteArrayOf(5) + "2.6.0".encodeToByteArray() + ok

        listOf(truncated, unsupportedFormat).forEach { payload ->
            val store = InMemoryPreferences()
            val fixed = Ledger("2.2.10", model = LedgerModel.NanoS, preferences = store)
            fixed.use()
            assertNull(fixed.requiredVersion(TAPROOT_KEY, LedgerModel.NanoS.name))

            val malformedTransport = object : LedgerTransport {
                override suspend fun exchange(apdu: ByteArray): ByteArray = payload
                override fun close() = Unit
            }
            fixed.safety.refresh(malformedTransport, bitcoinBip86, TAPROOT_KEY)

            assertEquals("2.2.10", fixed.requiredVersion(TAPROOT_KEY, LedgerModel.NanoS.name))
        }
    }

    @Test
    fun requiredVersion_replacementDeviceUsesObservedPhysicalModel() = runTest {
        val nanoXStore = InMemoryPreferences()
        Ledger("2.5.1", model = LedgerModel.NanoX, preferences = nanoXStore).use()
        assertEquals(
            "2.6.0",
            Ledger("2.5.1", model = LedgerModel.NanoX, preferences = nanoXStore)
                .requiredVersion(TAPROOT_KEY, LedgerModel.NanoS.name),
        )

        val nanoSStore = InMemoryPreferences()
        Ledger("2.2.10", model = LedgerModel.NanoS, preferences = nanoSStore).use()
        assertNull(
            Ledger("2.2.10", model = LedgerModel.NanoS, preferences = nanoSStore)
                .requiredVersion(TAPROOT_KEY, LedgerModel.NanoX.name),
        )
    }

    @Test
    fun requiredVersion_persistenceWriteFailsAfterSafeRecord_inMemoryObservationOverridesStaleRecord() = runTest {
        val store = InMemoryPreferences()
        var failWrites = false
        val flakyStore = object : DataStore<Preferences> by store {
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                if (failWrites) throw IOException("disk full")
                return store.updateData(transform)
            }
        }
        var currentModel = LedgerModel.NanoS
        var currentDevice = FakeLedgerDevice(installedApps = mapOf("Bitcoin" to "2.2.10"), model = currentModel)
        val connector = object : LedgerConnector {
            override val awaitingPermission = MutableStateFlow(false)
            override val isDevicePresent = true
            override val model: LedgerModel get() = currentModel
            override suspend fun open(): LedgerTransport = currentDevice.provider.open()
        }
        val safety = LedgerTaprootSafety(flakyStore, connector)
        val session = LedgerSession(connector)
        val userOperations = LedgerUserOperations()
        val storage = mockk<IHardwarePublicKeyStorage> {
            coEvery { getKey(ACCOUNT_ID, BlockchainType.Bitcoin, bitcoinBip86.tokenType) } returns
                storedKey(bitcoinBip86, ACCOUNT_ID, TAPROOT_KEY)
        }
        fun accessFor(device: FakeLedgerDevice) = LedgerAppAccess(
            session,
            LedgerAppKeyFetchers(listOf(FakeKeyFetcher("Bitcoin", device, mapOf(bitcoinBip86 to TAPROOT_KEY)))),
            storage,
            userOperations,
            safety,
        )

        assertEquals(RESULT, accessFor(currentDevice).withLedgerApp(account, bitcoinBip86) { RESULT })
        assertNull(safety.requiredVersion(TAPROOT_KEY, LedgerModel.NanoS.name).first())

        failWrites = true
        currentDevice.unplugged = true
        currentModel = LedgerModel.NanoX
        currentDevice = FakeLedgerDevice(installedApps = mapOf("Bitcoin" to "2.5.1"), model = currentModel)

        assertEquals(RESULT, accessFor(currentDevice).withLedgerApp(account, bitcoinBip86) { RESULT })
        assertTrue(currentDevice.opens > 0)
        assertEquals("2.6.0", safety.requiredVersion(TAPROOT_KEY, LedgerModel.NanoS.name).first())
    }

    @Test
    fun requiredVersion_legacySafeBooleanAlone_isIgnored() = runTest {
        val hash = Utils.sha256(TAPROOT_KEY.encodeToByteArray()).toHexString()
        val legacyKey = booleanPreferencesKey("taprootSafe:$hash")
        preferences.edit { it[legacyKey] = true }

        val safety = LedgerTaprootSafety(preferences, FakeLedgerDevice(emptyMap()).connector)
        assertEquals("2.6.0", safety.requiredVersion(TAPROOT_KEY, LedgerModel.NanoSPlus.name).first())
        assertEquals("2.2.10", safety.requiredVersion(TAPROOT_KEY, LedgerModel.NanoS.name).first())
    }

    @Test
    fun withLedgerApp_recordCannotBeSaved_operationRuns() = runTest {
        val readOnly = mockk<DataStore<Preferences>> { coEvery { updateData(any()) } throws IOException() }

        assertEquals(RESULT, Ledger("2.6.0", preferences = readOnly).use())
    }

    @Test
    fun withLedgerApp_anotherLedgerConnected_keepsLastSeen() = runTest {
        Ledger("2.6.0", model = LedgerModel.NanoSPlus).use()
        val another = Ledger("2.5.1", model = LedgerModel.NanoSPlus, taprootKey = "another-key")

        assertFailsWith<LedgerIdentityMismatchException> { another.use() }

        assertNull(another.requiredVersion(TAPROOT_KEY, LedgerModel.NanoSPlus.name))
    }

    @Test
    fun requiredVersion_unreadableRecord_returnsModelMinimum() = runTest {
        val unreadable = mockk<DataStore<Preferences>> { every { data } returns flow { throw IOException() } }
        val safety = LedgerTaprootSafety(unreadable, FakeLedgerDevice(emptyMap()).connector)

        assertEquals("2.2.10", safety.requiredVersion(TAPROOT_KEY, LedgerModel.NanoS.name).first())
        assertEquals("2.6.0", safety.requiredVersion(TAPROOT_KEY, LedgerModel.NanoSPlus.name).first())
    }

    @Test
    fun requiredVersion_neverSeenKey_returnsModelMinimum() = runTest {
        Ledger("2.6.0", model = LedgerModel.NanoSPlus).use()

        val unseen = Ledger("2.6.0", model = LedgerModel.NanoSPlus)
        assertEquals("2.2.10", unseen.requiredVersion("another-key", LedgerModel.NanoS.name))
        assertEquals("2.6.0", unseen.requiredVersion("another-key", LedgerModel.NanoSPlus.name))
    }

    private inner class Ledger(
        version: String,
        model: LedgerModel = LedgerModel.NanoX,
        taprootKey: String = TAPROOT_KEY,
        preferences: DataStore<Preferences> = this@LedgerTaprootSafetyTest.preferences,
    ) {
        private val device = FakeLedgerDevice(installedApps = mapOf("Bitcoin" to version), model = model)
        private val session = LedgerSession(device.connector)
        private val userOperations = LedgerUserOperations()
        private val fetchers = LedgerAppKeyFetchers(
            listOf(FakeKeyFetcher("Bitcoin", device, mapOf(bitcoinBip86 to taprootKey, bitcoinBip84 to SEGWIT_KEY))),
        )
        private val storage = mockk<IHardwarePublicKeyStorage> {
            coEvery { getKey(ACCOUNT_ID, BlockchainType.Bitcoin, bitcoinBip86.tokenType) } returns
                storedKey(bitcoinBip86, ACCOUNT_ID, TAPROOT_KEY)
        }
        val safety = LedgerTaprootSafety(preferences, device.connector)
        val reader = LedgerKeyReader(session, fetchers, userOperations, safety)
        private val access = LedgerAppAccess(session, fetchers, storage, userOperations, safety)

        suspend fun requiredVersion(accountKey: String, accountModel: String): String? =
            safety.requiredVersion(accountKey, accountModel).first()

        suspend fun use(): String = access.withLedgerApp(account, bitcoinBip86) { RESULT }
    }

    private companion object {
        const val ACCOUNT_ID = "account"
        const val TAPROOT_KEY = "taproot-key"
        const val SEGWIT_KEY = "segwit-key"
        const val RESULT = "signed"
    }
}

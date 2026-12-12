package cash.p.terminal.ledger.bitcoin

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import cash.p.terminal.ledger.FakeKeyFetcher
import cash.p.terminal.ledger.FakeLedgerDevice
import cash.p.terminal.ledger.bitcoin.BtcTxFixtures.bitcoinBip84
import cash.p.terminal.ledger.bitcoin.BtcTxFixtures.bitcoinBip86
import cash.p.terminal.ledger.bitcoin.BtcTxFixtures.storedKey
import cash.p.terminal.ledger.domain.LedgerAppAccess
import cash.p.terminal.ledger.domain.LedgerAppKeyFetchers
import cash.p.terminal.ledger.domain.LedgerIdentityMismatchException
import cash.p.terminal.ledger.domain.LedgerKeyReader
import cash.p.terminal.ledger.domain.LedgerUserOperations
import cash.p.terminal.ledger.ethereum.InMemoryPreferences
import cash.p.terminal.ledgerkit.LedgerSession
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class LedgerTaprootSafetyTest {

    private val preferences = InMemoryPreferences()
    private val account = mockk<Account> {
        every { id } returns ACCOUNT_ID
        every { isHardwareWalletAccount } returns true
    }

    @Test
    fun isSafe_coinAddedFromLedger_followsAppVersion() = runTest {
        mapOf("2.5.1" to false, "2.6.0" to true, "2.10.0" to true).forEach { (version, expected) ->
            val ledger = Ledger(version)

            ledger.reader.read(listOf(bitcoinBip86, bitcoinBip84), expectedConnection = null) {}

            assertEquals(expected, ledger.isSafe(TAPROOT_KEY), version)
            assertNull(ledger.isSafe(SEGWIT_KEY), version)
        }
    }

    @Test
    fun isSafe_appUpdatedBeforeNextOperation_becomesSafe() = runTest {
        Ledger("2.5.1").use()
        val updated = Ledger("2.6.0")
        assertEquals(false, updated.isSafe(TAPROOT_KEY))

        updated.use()

        assertEquals(true, updated.isSafe(TAPROOT_KEY))
    }

    @Test
    fun withLedgerApp_recordCannotBeSaved_operationRuns() = runTest {
        val readOnly = mockk<DataStore<Preferences>> { coEvery { updateData(any()) } throws IOException() }

        assertEquals(RESULT, Ledger("2.6.0", preferences = readOnly).use())
    }

    @Test
    fun withLedgerApp_anotherLedgerConnected_keepsLastSeen() = runTest {
        Ledger("2.5.1").use()
        val another = Ledger("2.6.0", taprootKey = "another-key")

        assertFailsWith<LedgerIdentityMismatchException> { another.use() }

        assertEquals(false, another.isSafe(TAPROOT_KEY))
    }

    @Test
    fun isSafe_unreadableRecord_isUnknown() = runTest {
        val unreadable = mockk<DataStore<Preferences>> { every { data } returns flow { throw IOException() } }

        assertNull(LedgerTaprootSafety(unreadable).isSafe(TAPROOT_KEY).first())
    }

    @Test
    fun isSafe_neverSeenKey_isUnknown() = runTest {
        Ledger("2.6.0").use()

        assertNull(Ledger("2.6.0").isSafe("another-key"))
    }

    private inner class Ledger(
        version: String,
        taprootKey: String = TAPROOT_KEY,
        preferences: DataStore<Preferences> = this@LedgerTaprootSafetyTest.preferences,
    ) {
        private val device = FakeLedgerDevice(installedApps = mapOf("Bitcoin" to version))
        private val session = LedgerSession(device.provider)
        private val userOperations = LedgerUserOperations()
        private val fetchers = LedgerAppKeyFetchers(
            listOf(FakeKeyFetcher("Bitcoin", device, mapOf(bitcoinBip86 to taprootKey, bitcoinBip84 to SEGWIT_KEY))),
        )
        private val storage = mockk<IHardwarePublicKeyStorage> {
            coEvery { getKey(ACCOUNT_ID, BlockchainType.Bitcoin, bitcoinBip86.tokenType) } returns
                storedKey(bitcoinBip86, ACCOUNT_ID, TAPROOT_KEY)
        }
        private val safety = LedgerTaprootSafety(preferences)
        val reader = LedgerKeyReader(session, fetchers, userOperations, safety)
        private val access = LedgerAppAccess(session, fetchers, storage, userOperations, safety)

        suspend fun isSafe(accountKey: String): Boolean? = safety.isSafe(accountKey).first()

        suspend fun use(): String = access.withLedgerApp(account, bitcoinBip86) { RESULT }
    }

    private companion object {
        const val ACCOUNT_ID = "account"
        const val TAPROOT_KEY = "taproot-key"
        const val SEGWIT_KEY = "segwit-key"
        const val RESULT = "signed"
    }
}

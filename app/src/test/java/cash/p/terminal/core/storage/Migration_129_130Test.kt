package cash.p.terminal.core.storage

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.test.core.app.ApplicationProvider
import cash.p.terminal.modules.walletconnect.storage.WCSessionDao
import cash.p.terminal.modules.walletconnect.storage.WalletConnectSentTransaction
import cash.p.terminal.modules.walletconnect.storage.WalletConnectV2Session
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Suppress("ClassName")
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class Migration_129_130Test {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @After
    fun tearDown() {
        context.deleteDatabase(APP_DATABASE_NAME)
    }

    @Test
    fun migrate129To130_tableAbsent_createsItAndKeepsOtherRows() {
        seedVersion129()

        withDao {
            assertEquals(listOf(SESSION), getAll())
            insertSentTransaction(TRANSACTION)
            assertEquals(TRANSACTION, getSentTransaction("topic", 1L))
        }
    }

    @Test
    fun insertSentTransaction_secondOneForTheSameRequest_isRefused() = withDao {
        insertSentTransaction(TRANSACTION)

        assertThrows(SQLiteConstraintException::class.java) {
            insertSentTransaction(TRANSACTION.copy(nonce = 8, txHash = "0xother"))
        }
        assertEquals(TRANSACTION, getSentTransaction("topic", 1L))
    }

    @Test
    fun setBroadcastAccepted_oneRequest_marksOnlyIt() = withDao {
        insertSentTransaction(TRANSACTION)
        insertSentTransaction(TRANSACTION.copy(requestId = 2))

        setBroadcastAccepted("topic", 1L)

        assertEquals(TRANSACTION.copy(broadcastAccepted = true), getSentTransaction("topic", 1L))
        assertEquals(TRANSACTION.copy(requestId = 2), getSentTransaction("topic", 2L))
    }

    @Test
    fun deleteSentTransactions_byAccount_keepsOtherAccounts() = withDao {
        insertSentTransaction(TRANSACTION)
        insertSentTransaction(TRANSACTION.copy(topic = "other", accountId = "other"))

        deleteSentTransactions("account")

        assertNull(getSentTransaction("topic", 1L))
        assertEquals("other", getSentTransaction("other", 1L)?.accountId)
    }

    private fun seedVersion129() = withDatabase { database ->
        database.wcSessionDao().insert(listOf(SESSION))
        database.openHelper.writableDatabase.run {
            execSQL("DROP TABLE WalletConnectSentTransaction")
            version = 129
        }
    }

    private fun withDao(block: WCSessionDao.() -> Unit) = withDatabase { it.wcSessionDao().block() }

    /** Room validates the schema against the entities when the database opens. */
    private fun withDatabase(block: (AppDatabase) -> Unit) {
        val database = buildAppDatabase(context)
        try {
            block(database)
        } finally {
            database.close()
        }
    }

    private companion object {
        val SESSION = WalletConnectV2Session("account", "topic")
        val TRANSACTION = WalletConnectSentTransaction(
            topic = "topic",
            requestId = 1,
            accountId = "account",
            chainId = "eip155:1",
            to = "0xto",
            value = "115792089237316195423570985008687907853269984665640564039457584007913129639935",
            data = "0x01",
            nonce = 7,
            gasLimit = 21_000,
            legacyGasPrice = null,
            maxFeePerGas = 2,
            maxPriorityFeePerGas = 1,
            txHash = "0xhash",
            broadcastAccepted = false,
        )
    }
}

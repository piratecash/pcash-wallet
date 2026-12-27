package cash.p.terminal.modules.walletconnect.storage

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface WCSessionDao {

    @Query("SELECT * FROM WalletConnectV2Session")
    fun getAll(): List<WalletConnectV2Session>

    @Query("SELECT * FROM WalletConnectV2Session WHERE accountId = :accountId")
    fun getByAccountId(accountId: String): List<WalletConnectV2Session>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(sessions: List<WalletConnectV2Session>)

    @Query("DELETE FROM WalletConnectV2Session WHERE topic IN (:topics)")
    fun deleteByTopics(topics: List<String>)

    /** Aborts when the request already has a transaction: a second one must never be broadcast. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    fun insertSentTransaction(transaction: WalletConnectSentTransaction)

    @Query("SELECT * FROM WalletConnectSentTransaction WHERE topic = :topic AND requestId = :requestId")
    fun getSentTransaction(topic: String, requestId: Long): WalletConnectSentTransaction?

    @Query("SELECT * FROM WalletConnectSentTransaction WHERE accountId = :accountId")
    fun getSentTransactions(accountId: String): List<WalletConnectSentTransaction>

    @Query(
        "UPDATE WalletConnectSentTransaction SET broadcastAccepted = 1 " +
            "WHERE topic = :topic AND requestId = :requestId"
    )
    fun setBroadcastAccepted(topic: String, requestId: Long)

    @Delete
    fun deleteSentTransactions(transactions: List<WalletConnectSentTransaction>)

    @Query("DELETE FROM WalletConnectSentTransaction WHERE accountId = :accountId")
    fun deleteSentTransactions(accountId: String)

}

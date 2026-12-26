package cash.p.terminal.core.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.network.swaprepository.SwapProvider
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal

// Rows saved before tokenQueryId existed fall back to the coin label + chain match.
private const val TOKEN_IN_MATCHES = "(tokenQueryIdIn = :tokenQueryId OR " +
        "(tokenQueryIdIn IS NULL AND coinUidIn = :coinUid AND blockchainTypeIn = :blockchainType))"
private const val TOKEN_OUT_MATCHES = "(tokenQueryIdOut = :tokenQueryId OR " +
        "(tokenQueryIdOut IS NULL AND coinUidOut = :coinUid AND blockchainTypeOut = :blockchainType))"
private const val TOKEN_AND_ADDRESS_MATCH =
    "(($TOKEN_IN_MATCHES AND addressIn = :address) OR ($TOKEN_OUT_MATCHES AND addressOut = :address))"

// Neither a linked transaction nor the provider shows a deposit, so the order may never have been paid.
private const val NO_DEPOSIT_SEEN = "(outgoingRecordUid IS NULL AND " +
        "status NOT IN ('confirming', 'verifying', 'exchanging', 'sending', 'finished'))"

@Dao
interface SwapProviderTransactionsDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(swapProviderTransaction: SwapProviderTransaction)

    /**
     * Links the sent deposit to the order saved under [orderDate] and dates the order by it. The other fields
     * stay: the status poll or a payout match may have updated them while the deposit was being sent.
     */
    @Transaction
    fun recordDeposit(orderDate: Long, paid: SwapProviderTransaction) {
        val linked = linkDeposit(orderDate, paid.date, paid.outgoingRecordUid, paid.depositTransactionHash)
        if (linked == 0) insert(paid)
    }

    @Query(
        "UPDATE OR REPLACE SwapProviderTransaction SET date = :date, " +
                "outgoingRecordUid = COALESCE(:outgoingRecordUid, outgoingRecordUid), " +
                "depositTransactionHash = COALESCE(:depositTransactionHash, depositTransactionHash) " +
                "WHERE date = :orderDate"
    )
    fun linkDeposit(orderDate: Long, date: Long, outgoingRecordUid: String?, depositTransactionHash: String?): Int

    @Query(
        "SELECT * FROM SwapProviderTransaction WHERE $TOKEN_AND_ADDRESS_MATCH AND " +
                "status not in (:statusesExcluded) AND provider NOT IN (:providersExcluded) " +
                "ORDER BY date DESC LIMIT :limit"
    )
    fun getAll(
        tokenQueryId: String,
        coinUid: String,
        blockchainType: String,
        address: String,
        statusesExcluded: List<String>,
        providersExcluded: List<SwapProvider>,
        limit: Int
    ): List<SwapProviderTransaction>

    // accountId IN ('', :accountId): '' covers legacy rows created before accountId existed
    @Query(
        "SELECT * FROM SwapProviderTransaction WHERE " +
                "accountId IN ('', :accountId) AND " +
                "status not in (:statusesExcluded) AND provider NOT IN (:providersExcluded) " +
                "ORDER BY date DESC LIMIT :limit"
    )
    fun getAllUnfinishedByAccount(
        accountId: String,
        statusesExcluded: List<String>,
        providersExcluded: List<SwapProvider>,
        limit: Int
    ): List<SwapProviderTransaction>

    @Query(
        "SELECT * FROM SwapProviderTransaction WHERE $TOKEN_AND_ADDRESS_MATCH ORDER BY date DESC LIMIT :limit"
    )
    fun observeByToken(
        tokenQueryId: String,
        coinUid: String,
        blockchainType: String,
        address: String,
        limit: Int
    ): Flow<List<SwapProviderTransaction>>

    @Query("SELECT * FROM SwapProviderTransaction WHERE transactionId = :transactionId")
    suspend fun getTransaction(transactionId: String): SwapProviderTransaction?

    @Query("SELECT * FROM SwapProviderTransaction WHERE date = :date")
    suspend fun getByDate(date: Long): SwapProviderTransaction?

    @Query("SELECT * FROM SwapProviderTransaction ORDER BY date DESC LIMIT 100")
    fun observeAll(): Flow<List<SwapProviderTransaction>>

    @Query("SELECT * FROM SwapProviderTransaction ORDER BY date")
    fun getAllRows(): List<SwapProviderTransaction>

    // accountId IN ('', :accountId): '' covers legacy rows created before accountId existed
    @Query("SELECT * FROM SwapProviderTransaction WHERE accountId IN ('', :accountId) ORDER BY date DESC LIMIT :limit")
    fun observeAllByAccount(
        accountId: String,
        limit: Int
    ): Flow<List<SwapProviderTransaction>>

    // A row that already has its own transaction must not take over another one.
    // Amounts are compared as numbers: they are stored as text, and a chain amount keeps its trailing zeros.
    @Query(
        "SELECT * FROM SwapProviderTransaction WHERE " +
                "($TOKEN_IN_MATCHES AND date >= :dateFrom AND date <= :dateTo) " +
                "AND (:amountIn is NULL OR CAST(amountIn AS REAL) = CAST(:amountIn AS REAL)) " +
                "ORDER BY outgoingRecordUid IS NOT NULL, ABS(date - :timestamp) LIMIT 1"
    )
    fun getByTokenIn(
        tokenQueryId: String,
        coinUid: String,
        amountIn: BigDecimal?,
        blockchainType: String,
        timestamp: Long,
        dateFrom: Long,
        dateTo: Long
    ): SwapProviderTransaction?

    @Query("SELECT * FROM SwapProviderTransaction WHERE outgoingRecordUid = :outgoingRecordUid")
    fun getByOutgoingRecordUid(
        outgoingRecordUid: String
    ): SwapProviderTransaction?

    @Query("SELECT * FROM SwapProviderTransaction WHERE incomingRecordUid = :incomingRecordUid")
    fun getByIncomingRecordUid(
        incomingRecordUid: String
    ): SwapProviderTransaction?

    @Query(
        "SELECT * FROM SwapProviderTransaction WHERE " +
                "($TOKEN_OUT_MATCHES AND accountId IN ('', :accountId) AND" +
                " date >= :dateFrom AND date <= :dateTo) ORDER BY date DESC LIMIT 1"
    )
    fun getByTokenOut(
        tokenQueryId: String,
        coinUid: String,
        blockchainType: String,
        accountId: String,
        dateFrom: Long,
        dateTo: Long
    ): SwapProviderTransaction?

    // COALESCE(amountOutReal, amountOut): match on the real out amount once known,
    // otherwise fall back to the quoted amount so the swap is recognized before its
    // status is polled (addressOut is the discriminating key, amount guards mismatches).
    @Query(
        """
        SELECT * FROM SwapProviderTransaction WHERE
        addressOut = :address
        AND $TOKEN_OUT_MATCHES
        AND accountId IN ('', :accountId)
        AND incomingRecordUid IS NULL
        AND CAST(COALESCE(amountOutReal, amountOut) AS REAL) != 0
        AND ABS(CAST(COALESCE(amountOutReal, amountOut) AS REAL) - :amount) / CAST(COALESCE(amountOutReal, amountOut) AS REAL) < :tolerance
        AND (
            (finishedAt IS NOT NULL AND :timestamp >= finishedAt - :timeWindowMs AND :timestamp <= finishedAt + :timeWindowMs)
            OR
            (finishedAt IS NULL AND date >= :dateFrom AND date <= :dateTo)
        )
        ORDER BY $NO_DEPOSIT_SEEN, ABS(CAST(COALESCE(amountOutReal, amountOut) AS REAL) - :amount) ASC, date ASC
        LIMIT 1
        """
    )
    fun getByAddressAndAmount(
        address: String,
        tokenQueryId: String,
        coinUid: String,
        blockchainType: String,
        accountId: String,
        amount: Double,
        tolerance: Double,
        timestamp: Long,
        timeWindowMs: Long,
        dateFrom: Long,
        dateTo: Long
    ): SwapProviderTransaction?

    @Query("SELECT * FROM SwapProviderTransaction WHERE date = :date")
    fun observeByDate(date: Long): Flow<SwapProviderTransaction?>

    @Query(
        "UPDATE SwapProviderTransaction SET incomingRecordUid = :incomingRecordUid, amountOutReal = :amountOutReal " +
                "WHERE date = :date"
    )
    fun setIncomingRecordUid(date: Long, incomingRecordUid: String, amountOutReal: BigDecimal)

    @Query(
        "UPDATE SwapProviderTransaction SET receivedAt = :receivedAt " +
                "WHERE date = :date AND incomingRecordUid = :incomingRecordUid AND receivedAt IS NOT :receivedAt"
    )
    fun syncReceivedAt(date: Long, incomingRecordUid: String, receivedAt: Long)

    @Query("UPDATE SwapProviderTransaction SET outgoingRecordUid = :outgoingRecordUid WHERE date = :date")
    fun setOutgoingRecordUid(date: Long, outgoingRecordUid: String)

    @Query(
        "UPDATE SwapProviderTransaction SET outgoingRecordUid = :outgoingRecordUid, " +
                "transactionId = :transactionId, depositTransactionHash = :depositTransactionHash WHERE date = :date"
    )
    fun relinkOutgoingRecord(
        date: Long,
        outgoingRecordUid: String,
        transactionId: String,
        depositTransactionHash: String?
    )

    // A matched row already holds the blockchain amount; the caller's snapshot may predate the match.
    @Query(
        "UPDATE SwapProviderTransaction SET status = :status, " +
                "amountOutReal = CASE WHEN incomingRecordUid IS NULL THEN :amountOutReal ELSE amountOutReal END, " +
                "finishedAt = :finishedAt WHERE date = :date"
    )
    fun updateStatusFields(date: Long, status: String, amountOutReal: BigDecimal?, finishedAt: Long?)

    @Query("UPDATE SwapProviderTransaction SET transactionId = :newTransactionId WHERE date = :date")
    fun updateTransactionId(date: Long, newTransactionId: String)

    @Query("DELETE FROM SwapProviderTransaction WHERE date = :date")
    fun deleteByDate(date: Long)

    @Query("DELETE FROM SwapProviderTransaction WHERE transactionId = :transactionId")
    fun deleteByTransactionId(transactionId: String)

    // COALESCE(amountOutReal, amountOut): match on the real out amount once known, same as
    // getByAddressAndAmount, so a provider-reported actual that drifted from the quote still matches.
    @Query(
        """
        SELECT * FROM SwapProviderTransaction
        WHERE $TOKEN_OUT_MATCHES
        AND accountId IN ('', :accountId)
        AND incomingRecordUid IS NULL
        AND date >= :dateFrom
        AND date <= :dateTo
        AND CAST(COALESCE(amountOutReal, amountOut) AS REAL) != 0
        AND ABS(CAST(COALESCE(amountOutReal, amountOut) AS REAL) - :amount) / CAST(COALESCE(amountOutReal, amountOut) AS REAL) < :tolerance
        ORDER BY $NO_DEPOSIT_SEEN, ABS(CAST(COALESCE(amountOutReal, amountOut) AS REAL) - :amount) ASC, date ASC
        LIMIT :limit
        """
    )
    fun getUnmatchedSwapsByTokenOut(
        tokenQueryId: String,
        coinUid: String,
        blockchainType: String,
        accountId: String,
        dateFrom: Long,
        dateTo: Long,
        amount: Double,
        tolerance: Double,
        limit: Int
    ): List<SwapProviderTransaction>

    @Query(
        """
        SELECT * FROM SwapProviderTransaction
        WHERE provider = :provider
        AND $TOKEN_OUT_MATCHES
        AND accountId IN ('', :accountId)
        AND addressOut = :addressOut
        AND CAST(amountOut AS REAL) != 0
        AND ABS(CAST(amountOut AS REAL) - :expectedAmount) / CAST(amountOut AS REAL) < :tolerance
        AND date >= :dateFrom
        AND date <= :dateTo
        ORDER BY ABS(CAST(amountOut AS REAL) - :expectedAmount) ASC
        LIMIT 1
    """
    )
    fun getByProviderAndTokenOut(
        provider: String,
        tokenQueryId: String,
        coinUid: String,
        blockchainType: String,
        accountId: String,
        addressOut: String,
        expectedAmount: Double,
        tolerance: Double,
        dateFrom: Long,
        dateTo: Long,
    ): SwapProviderTransaction?
}

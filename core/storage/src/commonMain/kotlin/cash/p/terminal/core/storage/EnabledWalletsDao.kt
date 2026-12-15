package cash.p.terminal.core.storage

import androidx.room.*
import cash.p.terminal.wallet.entities.EnabledWallet

@Dao
interface EnabledWalletsDao {

    @Query("SELECT * FROM EnabledWallet ORDER BY `walletOrder` ASC")
    fun enabledCoins(): List<EnabledWallet>

    @Query("SELECT * FROM EnabledWallet WHERE accountId = :accountId ORDER BY `walletOrder` ASC")
    fun enabledCoins(accountId: String): List<EnabledWallet>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(enabledWallet: EnabledWallet): Long

    @Query("DELETE FROM EnabledWallet")
    fun deleteAll()

    @Transaction
    fun insertWallets(enabledWallets: List<EnabledWallet>): List<Long>
        = enabledWallets.map { insert(it) }

    @Query("DELETE FROM EnabledWallet WHERE id IN (:ids)")
    fun deleteWallets(ids: List<Long>)

    @Query("DELETE FROM EnabledWallet WHERE accountId = :accountId AND tokenQueryId = :tokenQueryId")
    fun deleteByTokenQueryId(accountId: String, tokenQueryId: String)

    @Query("DELETE FROM ExcludedFromTotalWallet WHERE accountId = :accountId AND tokenQueryId = :tokenQueryId")
    fun deleteExcludedByTokenQueryId(accountId: String, tokenQueryId: String)

    @Query(
        "DELETE FROM ExcludedFromTotalWallet " +
            "WHERE accountId = :accountId " +
            "AND tokenQueryId IN (SELECT tokenQueryId FROM EnabledWallet WHERE id IN (:ids))"
    )
    fun deleteExcludedByWalletIds(accountId: String, ids: List<Long>)

    @Query("DELETE FROM ExcludedFromTotalWallet")
    fun deleteAllExcluded()

    @Transaction
    fun deleteByTokenQueryIdWithExclusion(accountId: String, tokenQueryId: String) {
        deleteByTokenQueryId(accountId, tokenQueryId)
        deleteExcludedByTokenQueryId(accountId, tokenQueryId)
    }

    @Transaction
    fun deleteWalletsWithExclusion(accountId: String, ids: List<Long>) {
        if (ids.isEmpty()) return
        for (chunk in ids.chunked(500)) {
            deleteExcludedByWalletIds(accountId, chunk)
            deleteWallets(chunk)
        }
    }

    @Transaction
    fun deleteAllWithExclusion() {
        deleteAll()
        deleteAllExcluded()
    }
}

package cash.p.terminal.core.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import cash.p.terminal.entities.ExcludedFromTotalWallet
import kotlinx.coroutines.flow.Flow

@Dao
interface ExcludedFromTotalWalletDao {

    @Query("SELECT tokenQueryId FROM ExcludedFromTotalWallet WHERE accountId = :accountId")
    fun observeTokenQueryIds(accountId: String): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(record: ExcludedFromTotalWallet)

    @Query("DELETE FROM ExcludedFromTotalWallet WHERE accountId IN (:accountIds)")
    suspend fun deleteByAccountIds(accountIds: List<String>)
}

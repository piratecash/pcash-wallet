package cash.p.terminal.core.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import cash.p.terminal.entities.EmergencyTransfer
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.EmergencyTransferWithDetails
import kotlinx.coroutines.flow.Flow

@Dao
interface EmergencyTransferDao {

    /** Room writes both in one transaction. */
    @Insert
    suspend fun insert(transfer: EmergencyTransfer, assets: List<EmergencyTransferAsset>)

    @Upsert
    suspend fun upsertAsset(asset: EmergencyTransferAsset)

    @Insert
    suspend fun insertAttempt(attempt: EmergencyTransferAttempt)

    @Update
    suspend fun updateAttempt(attempt: EmergencyTransferAttempt)

    /** False again while a retry sends: a restart must then normalise it like a first run. */
    @Query("UPDATE EmergencyTransfer SET engineFinished = :finished WHERE id = :id")
    suspend fun setEngineFinished(id: String, finished: Boolean)

    @Query("UPDATE EmergencyTransfer SET dismissedAt = :at WHERE id = :id")
    suspend fun setDismissedAt(id: String, at: Long)

    @Query("DELETE FROM EmergencyTransferAttempt WHERE transferId IN (:ids)")
    suspend fun deleteAttempts(ids: List<String>)

    @Query("DELETE FROM EmergencyTransferAsset WHERE transferId IN (:ids)")
    suspend fun deleteAssets(ids: List<String>)

    @Query("DELETE FROM EmergencyTransfer WHERE id IN (:ids)")
    suspend fun deleteTransfers(ids: List<String>)

    @Transaction
    suspend fun delete(ids: List<String>) {
        deleteAttempts(ids)
        deleteAssets(ids)
        deleteTransfers(ids)
    }

    @Transaction
    @Query("SELECT * FROM EmergencyTransfer WHERE accountId = :accountId ORDER BY createdAt DESC")
    fun observeByAccountId(accountId: String): Flow<List<EmergencyTransferWithDetails>>

    @Transaction
    @Query("SELECT * FROM EmergencyTransfer WHERE sourceAccountId = :sourceAccountId ORDER BY createdAt DESC")
    suspend fun getBySourceAccountId(sourceAccountId: String): List<EmergencyTransferWithDetails>

    @Transaction
    @Query("SELECT * FROM EmergencyTransfer WHERE sourceAccountId = :sourceAccountId ORDER BY createdAt DESC")
    fun observeBySourceAccountId(sourceAccountId: String): Flow<List<EmergencyTransferWithDetails>>

    @Transaction
    @Query("SELECT * FROM EmergencyTransfer WHERE engineFinished = 0 ORDER BY createdAt")
    suspend fun getUnfinished(): List<EmergencyTransferWithDetails>
}

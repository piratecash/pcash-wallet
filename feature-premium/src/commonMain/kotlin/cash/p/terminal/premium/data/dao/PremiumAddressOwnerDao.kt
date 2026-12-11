package cash.p.terminal.premium.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import cash.p.terminal.premium.data.model.PremiumAddressOwner

@Dao
internal interface PremiumAddressOwnerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(owner: PremiumAddressOwner)

    @Query("DELETE FROM premium_address_owner WHERE accountId NOT IN (:keepAccountIds)")
    suspend fun deleteExcept(keepAccountIds: List<String>)
}

package cash.p.terminal.premium.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import cash.p.terminal.premium.data.model.PremiumAddressStateEntity

@Dao
internal interface PremiumAddressStateDao {
    @Query("SELECT * FROM premium_address_state WHERE address = :address")
    suspend fun get(address: String): PremiumAddressStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PremiumAddressStateEntity)

    @Query("SELECT EXISTS(SELECT 1 FROM premium_address_owner WHERE address = :address)")
    suspend fun hasOwner(address: String): Boolean

    /** A wallet deleted while its scan ran leaves nothing behind. */
    @Transaction
    suspend fun upsertIfOwned(entity: PremiumAddressStateEntity) {
        if (hasOwner(entity.address)) upsert(entity)
    }

    @Query("DELETE FROM premium_address_state WHERE address NOT IN (SELECT address FROM premium_address_owner)")
    suspend fun deleteOrphans()
}

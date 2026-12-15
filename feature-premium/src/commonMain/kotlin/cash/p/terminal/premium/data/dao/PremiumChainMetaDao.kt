package cash.p.terminal.premium.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import cash.p.terminal.premium.data.model.PremiumChainMeta

@Dao
internal interface PremiumChainMetaDao {
    @Query("SELECT * FROM premium_chain_meta WHERE id = ${PremiumChainMeta.SINGLE_ROW_ID}")
    suspend fun get(): PremiumChainMeta?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(meta: PremiumChainMeta)
}

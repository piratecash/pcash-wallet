package cash.p.terminal.premium.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import cash.p.terminal.premium.data.model.PremiumDailyPrice
import cash.p.terminal.premium.domain.rule.PremiumCoin

@Dao
internal interface PremiumDailyPriceDao {
    @Query("SELECT * FROM premium_daily_price WHERE coin = :coin AND dayEpochSeconds = :dayEpochSeconds")
    suspend fun get(coin: PremiumCoin, dayEpochSeconds: Long): PremiumDailyPrice?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(price: PremiumDailyPrice)
}

package cash.p.terminal.premium.data.model

import androidx.room.Entity
import cash.p.terminal.premium.domain.rule.PremiumCoin
import java.math.BigDecimal

/** USD price of [coin] at 00:00 UTC of [dayEpochSeconds]; the first one stored is the only one used. */
@Entity(tableName = "premium_daily_price", primaryKeys = ["coin", "dayEpochSeconds"])
internal data class PremiumDailyPrice(
    val coin: PremiumCoin,
    val dayEpochSeconds: Long,
    val price: BigDecimal,
)

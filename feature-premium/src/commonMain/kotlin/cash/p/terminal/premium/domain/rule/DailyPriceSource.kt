package cash.p.terminal.premium.domain.rule

import java.math.BigDecimal

interface DailyPriceSource {
    /** USD price at 00:00 UTC of [dayEpochSeconds], positive, or null when unknown. */
    suspend fun price(coin: PremiumCoin, dayEpochSeconds: Long): BigDecimal?
}

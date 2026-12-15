package cash.p.terminal.premium.data.database

import androidx.room.TypeConverter
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import java.math.BigDecimal
import java.math.BigInteger

/** Exact amounts are stored as text: no integer column holds every balance, no real column is exact. */
internal class PremiumRuleConverters {
    @TypeConverter
    fun fromBigInteger(value: BigInteger): String = value.toString()

    @TypeConverter
    fun toBigInteger(value: String): BigInteger = BigInteger(value)

    @TypeConverter
    fun fromBigDecimal(value: BigDecimal): String = value.toPlainString()

    @TypeConverter
    fun toBigDecimal(value: String): BigDecimal = BigDecimal(value)

    @TypeConverter
    fun fromStatus(value: PremiumRuleStatus): String = value.name

    @TypeConverter
    fun toStatus(value: String): PremiumRuleStatus = PremiumRuleStatus.valueOf(value)

    @TypeConverter
    fun fromCoin(value: PremiumCoin): String = value.name

    @TypeConverter
    fun toCoin(value: String): PremiumCoin = PremiumCoin.valueOf(value)
}

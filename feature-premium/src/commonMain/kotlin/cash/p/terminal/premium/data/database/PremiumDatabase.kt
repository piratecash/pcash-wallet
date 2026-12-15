package cash.p.terminal.premium.data.database

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.TypeConverters
import cash.p.terminal.premium.data.dao.AccountPremiumCacheDao
import cash.p.terminal.premium.data.dao.BnbPremiumAddressDao
import cash.p.terminal.premium.data.dao.DemoPremiumUserDao
import cash.p.terminal.premium.data.dao.PremiumAddressOwnerDao
import cash.p.terminal.premium.data.dao.PremiumAddressStateDao
import cash.p.terminal.premium.data.dao.PremiumChainMetaDao
import cash.p.terminal.premium.data.dao.PremiumDailyPriceDao
import cash.p.terminal.premium.data.dao.PremiumUserDao
import cash.p.terminal.premium.data.model.AccountPremiumCacheEntity
import cash.p.terminal.premium.data.model.BnbPremiumAddress
import cash.p.terminal.premium.data.model.DemoPremiumUser
import cash.p.terminal.premium.data.model.PremiumAddressOwner
import cash.p.terminal.premium.data.model.PremiumAddressStateEntity
import cash.p.terminal.premium.data.model.PremiumChainMeta
import cash.p.terminal.premium.data.model.PremiumDailyPrice
import cash.p.terminal.premium.data.model.PremiumUser

@Database(
    entities = [
        PremiumUser::class,
        DemoPremiumUser::class,
        BnbPremiumAddress::class,
        AccountPremiumCacheEntity::class,
        PremiumAddressStateEntity::class,
        PremiumDailyPrice::class,
        PremiumChainMeta::class,
        PremiumAddressOwner::class,
    ],
    version = 10,
    exportSchema = false
)
@TypeConverters(PremiumTypeConverter::class, PremiumRuleConverters::class)
@ConstructedBy(PremiumDatabaseConstructor::class)
abstract class PremiumDatabase : RoomDatabase() {

    internal abstract fun premiumUserDao(): PremiumUserDao
    internal abstract fun demoPremiumUserDao(): DemoPremiumUserDao
    internal abstract fun bnbPremiumAddressDao(): BnbPremiumAddressDao
    internal abstract fun accountPremiumCacheDao(): AccountPremiumCacheDao
    internal abstract fun premiumAddressStateDao(): PremiumAddressStateDao
    internal abstract fun premiumDailyPriceDao(): PremiumDailyPriceDao
    internal abstract fun premiumChainMetaDao(): PremiumChainMetaDao
    internal abstract fun premiumAddressOwnerDao(): PremiumAddressOwnerDao
}

@Suppress("KotlinNoActualForExpect")
expect object PremiumDatabaseConstructor : RoomDatabaseConstructor<PremiumDatabase> {
    override fun initialize(): PremiumDatabase
}

package cash.p.terminal.premium.data.dao

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import cash.p.terminal.premium.data.database.PremiumDatabase
import cash.p.terminal.premium.data.database.PremiumDatabaseConstructor
import cash.p.terminal.premium.data.model.PremiumAddressOwner
import cash.p.terminal.premium.data.model.PremiumAddressStateEntity
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumAddressState
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PremiumAddressStateDaoTest {

    private val database: PremiumDatabase = Room.inMemoryDatabaseBuilder<PremiumDatabase>(
        factory = PremiumDatabaseConstructor::initialize,
    ).setDriver(BundledSQLiteDriver()).build()
    private val dao = database.premiumAddressStateDao()
    private val ownerDao = database.premiumAddressOwnerDao()

    @After
    fun tearDown() = database.close()

    @Test
    fun upsert_stateBeyondLongRange_readsBackExactlyUnderLowercaseAddress() = runTest {
        dao.upsert(PremiumAddressStateEntity.of("0xAbC", STATE, checkedAtEpochMillis = 5))

        assertEquals(STATE, dao.get("0xabc")?.toState())
    }

    @Test
    fun deleteOrphans_walletDeleted_removesOnlyItsAddressState() = runTest {
        listOf("0xa", "0xb").forEach { dao.upsert(PremiumAddressStateEntity.of(it, STATE, checkedAtEpochMillis = 5)) }
        ownerDao.upsert(PremiumAddressOwner("kept", "0xa"))
        ownerDao.upsert(PremiumAddressOwner("deleted", "0xb"))
        // The same seed in a second wallet keeps a shared address alive.
        ownerDao.upsert(PremiumAddressOwner("kept-twin", "0xb"))

        ownerDao.deleteExcept(listOf("kept", "kept-twin"))
        dao.deleteOrphans()
        assertEquals(STATE, dao.get("0xb")?.toState())

        ownerDao.deleteExcept(listOf("kept"))
        dao.deleteOrphans()

        assertEquals(STATE, dao.get("0xa")?.toState())
        assertNull(dao.get("0xb"))
    }

    private companion object {
        val STATE = PremiumAddressState(
            historyBlock = 70_000_000,
            historyDay = 1_765_238_400,
            historyStatus = PremiumRuleStatus.LEGACY,
            holdings = Holdings(BigInteger("123456789012345678901234567890"), BigInteger.ONE),
            lastScannedDay = 1_765_238_400,
            status = PremiumRuleStatus.ACTIVE,
            activatedDay = null,
            legacyLost = true,
        )
    }
}

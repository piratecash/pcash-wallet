package cash.p.terminal.network.pirate

import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.enity.MasternodeStatus
import cash.p.terminal.network.pirate.domain.enity.MasternodeType
import cash.p.terminal.network.pirate.domain.enity.StakingRoi
import cash.p.terminal.network.pirate.domain.enity.StakingRoiStatus
import cash.p.terminal.network.pirate.domain.enity.annualRoiPercent
import cash.p.terminal.network.pirate.domain.enity.roiFor
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertFailsWith
import kotlin.time.Instant

class PirateStakingApiTest {

    private val api = PirateApiFixture()
    private val repository get() = api.repository

    @Test
    fun getStakingRoi_mixedStatuses_mapsEachCoin() = runTest {
        api.body = """{"wdash":{"roi":5.758628473830574,"roi_status":"available","price":{}},
            "cosanta":{"roi":null,"roi_status":"not_calculated"},
            "piratecash":{"roi":3,"roi_status":"something_new"},
            "other":{"roi_status":"available"}}"""

        val roi = repository.getStakingRoi()

        assertEquals(StakingRoi(BigDecimal("5.758628473830574"), StakingRoiStatus.AVAILABLE), roi["wdash"])
        assertEquals(StakingRoi(null, StakingRoiStatus.NOT_CALCULATED), roi["cosanta"])
        assertEquals(StakingRoi(null, StakingRoiStatus.UNAVAILABLE), roi["piratecash"])
        assertEquals(StakingRoi(null, StakingRoiStatus.UNAVAILABLE), roi["other"])
        assertEquals(StakingRoiStatus.UNAVAILABLE, roi.roiFor("absent").status)
    }

    @Test
    fun getMasternodeReserves_siteFile_mapsNodesAndIgnoresAudit() = runTest {
        api.body = """{"totalBalance":6656.25,"audit":{"address":"X","balance":656.25},"nodes":[
            {"id":"a","name":"EVO Masternode #1","type":"evo","status":"enabled","collateral":4000,
             "nextPayment":"2026-12-22T17:23:04.137Z"},
            {"id":"b","name":"Regular Masternode #1","type":"regular","status":"banned","collateral":1000.00001,
             "nextPayment":"2026-12-21T15:55:01.553Z"},
            {"id":"c","name":"Regular Masternode #2","type":"regular","status":"strange","collateral":1000}]}"""

        val reserves = repository.getMasternodeReserves()

        assertEquals("https://p.cash/investing/reserves.json", api.requestedUrls.single())
        assertEquals(3, reserves.nodes.size)
        assertEquals(MasternodeType.EVO, reserves.nodes[0].type)
        assertEquals(Instant.parse("2026-12-22T17:23:04.137Z"), reserves.nodes[0].nextPayment)
        assertEquals(MasternodeStatus.BANNED, reserves.nodes[1].status)
        assertNull(reserves.nodes[1].nextPayment)
        assertEquals(MasternodeStatus.UNKNOWN, reserves.nodes[2].status)
        assertEquals(BigDecimal("6000.00001"), reserves.lockedTotal)
    }

    @Test
    fun getMasternodeReserves_nodeWithoutCollateral_lockedTotalIsNull() = runTest {
        api.body = """{"nodes":[{"id":"a","name":"n","type":"evo","status":"enabled"}]}"""

        assertNull(repository.getMasternodeReserves().lockedTotal)
    }

    @Test
    fun getMasternodeReserves_malformedNode_failsTheRequest() = runTest {
        api.body = """{"nodes":[
            {"id":"a","name":"n","type":"evo","status":"enabled","collateral":1},{"name":"broken"}]}"""

        assertFailsWith<Exception> { repository.getMasternodeReserves() }
    }

    @Test
    fun getInvestmentData_noUnpaidBalance_fallsBackToUnrealizedValue() = runTest {
        api.body = """{"balance":1,"unrealized_value":0.5,"mint":2,"staking_active":true}"""

        assertEquals("0.5", repository.getInvestmentData("pirate", "0x1")?.unpaidBalance)
    }

    @Test
    fun getInvestmentData_withUnpaidBalance_usesIt() = runTest {
        api.body = """{"balance":1,"unrealized_value":0.5,"unpaid_balance":0.06042786,"mint":2,"staking_active":true}"""

        assertEquals("0.06042786", repository.getInvestmentData("pirate", "0x1")?.unpaidBalance)
    }

    @Test
    fun getCalculatorData_decimalAmount_sentAsPlainString() = runTest {
        val item = """{"amount":0.00053692,"price":{"usd":0.0155}}"""
        api.body = """{"day":$item,"week":$item,"month":$item,"year":{"amount":100.5,"price":{}}}"""

        val data = repository.getCalculatorData("dash", BigDecimal("1E+3"))

        assertEquals("https://p.cash/api/invest/dash/calculator?amount=1000", api.requestedUrls.single())
        assertEquals(0, BigDecimal("10.05").compareTo(data.annualRoiPercent(BigDecimal(1000))))
    }

    @Test
    fun getInvestmentChart_eightDecimalValues_keepsPrecision() = runTest {
        api.body = """{"points":[{"value":3.58133047,"balance":274.94361196,"from":"2026-09-13T00:00:00Z",
            "to":"2026-09-13T23:59:59Z","price":{"usd":1},"balance_price":{"usd":2}}]}"""

        val point = repository.getInvestmentChart("dash", "0x1", ChartPeriod.DAY).points.single()

        assertEquals(BigDecimal("3.58133047"), point.value)
        assertEquals(BigDecimal("274.94361196"), point.balance)
    }

    @Test
    fun stakingRequests_addressUnknownToServer_returnNoData() = runTest {
        api.body = """{"message":"Not Found"}"""
        api.status = HttpStatusCode.NotFound

        val page = repository.getStakeData("pirate", "0xnew", 1, 50)

        assertEquals(emptyList<Any>(), page.items)
        assertNull(page.totalCount)
        assertNull(repository.getInvestmentData("pirate", "0xnew"))
        assertEquals(emptyList<Any>(), repository.getInvestmentChart("pirate", "0xnew", ChartPeriod.DAY).points)
    }

    @Test
    fun getStakeData_serverError_fails() = runTest {
        api.body = """{"message":"Internal Server Error"}"""
        api.status = HttpStatusCode.InternalServerError

        assertFailsWith<Exception> { repository.getStakeData("pirate", "0xnew", 1, 50) }
    }
}

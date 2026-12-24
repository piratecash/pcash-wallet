package cash.p.terminal.network.pirate

import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.data.mapper.PiratePlaceMapper
import cash.p.terminal.network.pirate.data.repository.PiratePlaceRepositoryImpl
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** Callers of the old repository keep getting zeros/empties where the server omits a value. */
class PiratePlaceMapperCompatibilityTest {

    private fun repository(body: String) =
        PiratePlaceRepositoryImpl(placeApi { json(body) }, PiratePlaceMapper(), mockk(relaxed = true))

    @Test
    fun getCoinInfo_missingPrice_mapsToEmptyPrices() = runTest {
        val body = """
            {"id":"wdash","name":"w","symbol":"W","price":null,
             "is_active":true,"is_currency":false,"is_real_currency":false,"updated_at":"x"}
        """.trimIndent()

        val coin = repository(body).getCoinInfo("wdash")

        assertTrue(coin.price.isEmpty())
    }

    @Test
    fun getMarketTickers_nullValues_mapsToLegacyEmptyStringsAndZeros() = runTest {
        val body = """[{"from_symbol":null,"market_url":null,"trade_url":null,"price":null,"volume_usd":null}]"""

        val ticker = repository(body).getMarketTickers("bitcoin").single()

        assertEquals("", ticker.marketUrl)
        assertEquals("", ticker.tradeUrl)
        assertEquals(BigDecimal.ZERO, ticker.price)
        assertEquals(BigDecimal.ZERO, ticker.volumeUsd)
    }

    @Test
    fun getCoinPriceChart_unchangedCall_stillReadsPoints() = runTest {
        val points = repository("""[[1000,1.5]]""").getCoinPriceChart("bitcoin", ChartPeriod.DAY)

        assertEquals(1000L, points.single().timestamp)
        assertEquals(BigDecimal("1.5"), points.single().price)
    }
}

package cash.p.terminal.network.pirate

import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinsQuery
import cash.p.terminal.network.pirate.domain.market.CoinsSort
import cash.p.terminal.network.pirate.domain.market.CoinsSortColumn
import cash.p.terminal.network.pirate.domain.market.PlaceNotFoundException
import cash.p.terminal.network.pirate.domain.market.PlaceRequestException
import cash.p.terminal.network.pirate.domain.market.SortDirection
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class PlaceMarketsCoinsTest : PlaceMarketsTestBase() {

    @Test
    fun coins_sortedFilteredFromTop_sendsAllQueryParameters() = runTest {
        val repository = repository { json(page(listOf(coinJson("bitcoin")), total = 41389)) }

        val result = repository.coins(
            CoinsQuery(
                currency = "rub",
                page = 3,
                perPage = 25,
                sort = CoinsSort(CoinsSortColumn.PriceChange30d, SortDirection.Desc),
                name = "bit",
                fromTop = 100,
            )
        )

        val params = requests.single().url.parameters
        assertEquals("3", params["page"])
        assertEquals("25", params["per_page"])
        assertEquals("rub", params["sort_currency"])
        assertEquals("price_change_month", params["_sort[column]"])
        assertEquals("desc", params["_sort[type]"])
        assertEquals("bit", params["filter[name]"])
        assertEquals("100", params["from_top"])
        assertEquals("false", params["allow_inactive"])
        assertEquals(41389, result.totalCount)
    }

    @Test
    fun coins_noSortNoFilter_omitsOptionalParameters() = runTest {
        val repository = repository { json(page(listOf(coinJson("bitcoin")))) }

        repository.coins(CoinsQuery(currency = "usd"))

        val params = requests.single().url.parameters
        listOf("_sort[column]", "_sort[type]", "filter[name]", "from_top").forEach {
            assertFalse("$it must be absent", params.contains(it))
        }
    }

    @Test
    fun coinsByIds_moreThanHundred_splitsRepeatedFilterIdAndKeepsRequestedOrder() = runTest {
        val repository = repository { request ->
            val ids = request.url.parameters.getAll("filter[id]").orEmpty()
            // the server answers in its own order and does not know "id120"
            json(page(ids.filter { it != "id120" }.reversed().map { coinJson(it) }))
        }
        val ids = (1..150).map { "id$it" }

        val result = repository.coinsByIds(ids, "usd")

        assertEquals(2, requests.size)
        assertEquals(100, requests[0].url.parameters.getAll("filter[id]")?.size)
        assertEquals(50, requests[1].url.parameters.getAll("filter[id]")?.size)
        assertEquals("true", requests[0].url.parameters["allow_inactive"])
        assertEquals(ids - "id120", result.map { it.id })
    }

    @Test
    fun coins_gapsInResponse_stayAbsentInsteadOfZero() = runTest {
        val body = page(
            listOf("""{"rank":-1,"id":"wdash","name":"w","symbol":"w","price":{"usd":3.0,"eur":0},"market_cap":{"usd":0},
               "volume_24h":null,
               "price_percentage_24h":{"usd":null,"eur":1.5}}""")
        )
        val repository = repository { json(body) }

        val coin = repository.coins(CoinsQuery(currency = "usd")).coins.single()

        assertNull(coin.rank)
        assertEquals(mapOf("usd" to BigDecimal("3.0")), coin.prices)
        assertTrue(coin.marketCaps.isEmpty())
        assertTrue(coin.volumes24h.isEmpty())
        assertEquals(mapOf("eur" to BigDecimal("1.5")), coin.priceChanges[ChartPeriod.DAY])
        assertNull(coin.priceChanges[ChartPeriod.HOUR])
    }

    @Test
    fun coins_tickerInLowerCase_isMappedToUpperCase() = runTest {
        val bitcoin = """{"rank":1,"id":"bitcoin","name":"Bitcoin","symbol":"btc"}"""
        val repository = repository { json(page(listOf(bitcoin))) }

        assertEquals("BTC", repository.coins(CoinsQuery(currency = "usd")).coins.single().symbol)
    }

    @Test
    fun coins_badRequest_throwsRequestExceptionWithStatus() = runTest {
        val body = """{"errors":{"_sort":{"column":"must be a valid value"}}}"""
        val repository = repository { json(body, HttpStatusCode.BadRequest) }

        val error = runCatching { repository.coins(CoinsQuery(currency = "usd")) }.exceptionOrNull()

        assertEquals(400, (error as PlaceRequestException).statusCode)
    }

    @Test
    fun converterQuote_fiatWithoutPriceMap_hasEmptyPrices() = runTest {
        val time = "2026-12-19T09:15:06.155Z"
        val body = """[{"id":"usd","price":null,"updated_at":"$time","server_time":"$time"}]"""
        val repository = repository { json(body) }

        val quote = repository.converterQuote("usd")

        assertTrue(quote.prices.isEmpty())
        assertEquals(1797671706155L, quote.serverTimeMs)
        assertEquals("usd", requests.single().url.parameters["id"])
    }

    @Test
    fun converterQuote_zeroPrice_isAGap() = runTest {
        val repository = repository { json("""[{"id":"tether","price":{"usd":0.99,"rub":0}}]""") }

        val quote = repository.converterQuote("tether")

        assertEquals(mapOf("usd" to BigDecimal("0.99")), quote.prices)
    }

    @Test
    fun converterQuote_unknownId_throwsNotFound() = runTest {
        val repository = repository { json("[]") }

        val failure = runCatching { repository.converterQuote("nope") }.exceptionOrNull()
        assertTrue(failure is PlaceNotFoundException)
    }

    @Test
    fun search_excludedIds_areRepeated() = runTest {
        val repository = repository { json("[${coinJson("bitcoin")}]") }

        val result = repository.search("bit", exclude = listOf("a", "b"))

        assertEquals(listOf("a", "b"), requests.single().url.parameters.getAll("exclude"))
        assertEquals("bit", requests.single().url.parameters["query"])
        assertEquals("bitcoin", result.single().id)
    }
}

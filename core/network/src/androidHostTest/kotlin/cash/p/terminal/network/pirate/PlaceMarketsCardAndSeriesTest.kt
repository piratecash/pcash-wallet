package cash.p.terminal.network.pirate

import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.PlaceNotFoundException
import cash.p.terminal.network.pirate.domain.market.PlaceRequestException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PlaceMarketsCardAndSeriesTest : PlaceMarketsTestBase() {

    @Test
    fun coinCard_unknownCoinWithErrorBody_throwsNotFound() = runTest {
        val repository = repository { json("""{"error":"coin not found"}""", HttpStatusCode.NotFound) }

        val error = runCatching { repository.coinCard("nope") }.exceptionOrNull()

        assertEquals("nope", (error as PlaceNotFoundException).coinId)
    }

    @Test
    fun coinCard_unknownCoinWithMessageBody_throwsNotFound() = runTest {
        val repository = repository { json("""{"message":"Not Found"}""", HttpStatusCode.NotFound) }

        val error = runCatching { repository.coinCard("nope") }.exceptionOrNull()

        assertTrue(error is PlaceNotFoundException)
    }

    @Test
    fun coinCard_serverError_throwsRequestExceptionNotNotFound() = runTest {
        val repository = repository { json("""{"error":"boom"}""", HttpStatusCode.InternalServerError) }

        val error = runCatching { repository.coinCard("bitcoin") }.exceptionOrNull()

        assertEquals(500, (error as PlaceRequestException).statusCode)
    }

    @Test
    fun coinCard_emptyLow24hArrayLinksAndNulls_parsesWithGaps() = runTest {
        val body = """
            {"rank":8384,"id":"wdash","name":"wrapped DASH","symbol":"WDASH","circulating_supply":4540.766,
             "total_supply":18900000,"max_supply":null,"image":null,"price":{"usd":29.1},"market_cap":{"usd":0},
             "categories":[{"name":"Wrapped"}],"description":null,
             "links":{"homepage":["https://wdash.org/"],"official_forum_url":["https://forum.test/"],"chat_url":null,
                      "repos_url":{"github":["https://github.com/w"],"bitbucket":null}},
             "ath":{"usd":40},"ath_date":{"usd":"2026-01-02T03:04:05Z","eur":"broken"},"atl":{"usd":1},"atl_date":{},
             "high_24h":{"usd":30},"low_24h":{},
             "community_data":{"twitter_followers":"347","reddit_average_posts_48h":0.5,"facebook_likes":null},
             "platforms":{"bsc":{"decimals":8,"contract":"0xabc","image_url":"","name":"BNB","symbol":"bnb"}},
             "neighbors":{"prev_id":"a","next_id":null},
             "is_active":true,"is_currency":false,"is_real_currency":false,"updated_at":"2026-12-19T09:55:01Z"}
        """.trimIndent()
        val repository = repository { json(body) }

        val card = repository.coinCard("wdash")

        assertEquals(8384, card.rank)
        assertNull(card.maxSupply)
        assertTrue(card.low24h.isEmpty())
        assertTrue(card.marketCaps.isEmpty())
        assertEquals(listOf("https://forum.test/"), card.links.officialForum)
        assertTrue(card.links.chat.isEmpty())
        assertEquals(listOf("https://github.com/w"), card.links.github)
        assertEquals(mapOf("usd" to 1767323045000L), card.athDates)
        assertEquals("BNB", card.networks.single().name)
        assertEquals("a", card.prevNeighborId)
        assertNull(card.nextNeighborId)
    }

    @Test
    fun coinCard_secondCallWithinTtl_usesCache() = runTest {
        val repository = repository { json(cardJson("bitcoin")) }

        repository.coinCard("bitcoin")
        repository.coinCard("bitcoin")

        assertEquals(1, requests.size)
    }

    @Test
    fun coinCard_failedRequest_isNotCached() = runTest {
        var attempt = 0
        val repository = repository {
            if (attempt++ == 0) json("{}", HttpStatusCode.InternalServerError) else json(cardJson("bitcoin"))
        }

        runCatching { repository.coinCard("bitcoin") }
        val card = repository.coinCard("bitcoin")

        assertEquals("bitcoin", card.id)
        assertEquals(2, requests.size)
    }

    @Test
    fun priceSeries_notFound_throwsRequestExceptionNotEmpty() = runTest {
        val body = """{"message":"The specified key does not exist."}"""
        val repository = repository { json(body, HttpStatusCode.NotFound) }

        try {
            repository.priceSeries("bitcoin", ChartPeriod.DAY)
            fail("an error must not look like an empty series")
        } catch (e: PlaceRequestException) {
            assertEquals(404, e.statusCode)
        }
    }

    @Test
    fun priceSeries_successfulEmptyArrayAndNull_areEmptySeries() = runTest {
        val bodies = ArrayDeque(listOf("[]", "null"))
        val repository = repository { json(bodies.removeFirst()) }

        assertTrue(repository.priceSeries("a", ChartPeriod.DAY).isEmpty())
        assertTrue(repository.priceSeries("b", ChartPeriod.DAY).isEmpty())
    }

    @Test
    fun priceSeries_nonNumericPoints_areDropped() = runTest {
        val repository = repository { json("""[[1000,1.5],[2000,null],["x",3],[3000,"4.5"],[4000]]""") }

        val points = repository.priceSeries("bitcoin", ChartPeriod.WEEK)

        assertEquals(listOf(1000L to 1.5, 3000L to 4.5), points.map { it.timeMs to it.value })
        assertEquals("https://p.cash/api/coins/bitcoin/graph/usd/week", requests.single().url.toString())
    }

    @Test
    fun rankSeries_minusOnePointHasNoRank_andErrorIsNotEmpty() = runTest {
        val repository = repository { request ->
            if (request.url.encodedPath.endsWith("/month")) json("{}", HttpStatusCode.NotFound)
            else json("[[1000,3],[2000,-1],[3000,null]]")
        }

        val points = repository.rankSeries("bitcoin", ChartPeriod.DAY)

        assertEquals(listOf(1000L to 3, 2000L to null), points.map { it.timeMs to it.rank })
        assertEquals("https://p.cash/api/coins/bitcoin/rank/day", requests.single().url.toString())
        val failure = runCatching { repository.rankSeries("bitcoin", ChartPeriod.MONTH) }.exceptionOrNull()
        assertTrue(failure is PlaceRequestException)
    }
}

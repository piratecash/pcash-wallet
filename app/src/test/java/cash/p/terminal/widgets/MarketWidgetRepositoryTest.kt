package cash.p.terminal.widgets

import cash.p.terminal.modules.market.SortingField
import cash.p.terminal.modules.market.TimeDuration
import cash.p.terminal.modules.market.favorites.MarketFavoritesMenuService
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinsPage
import cash.p.terminal.network.pirate.domain.market.CoinsQuery
import cash.p.terminal.network.pirate.domain.market.CoinsSort
import cash.p.terminal.network.pirate.domain.market.CoinsSortColumn
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import cash.p.terminal.network.pirate.domain.market.PlaceRequestException
import cash.p.terminal.network.pirate.domain.market.SortDirection
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository
import cash.p.terminal.wallet.favorites.MarketFavoritesManager
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class MarketWidgetRepositoryTest {
    private val places = mockk<PlaceMarketsRepository>()
    private val favorites = mockk<MarketFavoritesManager>()
    private val menu = mockk<MarketFavoritesMenuService> {
        every { sorting } returns SortingField.HighestPrice
        every { timeDuration } returns TimeDuration.SevenDay
    }
    private val currencyManager = mockk<CurrencyManager> {
        every { baseCurrency } returns Currency("EUR", "€", 2)
    }
    private val formatter = mockk<IAppNumberFormatter> {
        every { formatFiatFull(any(), "€") } answers { "€${firstArg<BigDecimal>()}" }
        every { formatFiatShort(any(), "€", 2) } answers { "€${firstArg<BigDecimal>()}" }
    }
    private val repository = MarketWidgetRepository(places, favorites, menu, currencyManager, formatter)

    @Test
    fun topGainers_requestsFiveFromTop100_andUsesReturned24hChange() = runBlocking {
        val query = CoinsQuery(
            currency = "eur", perPage = 5, fromTop = 100,
            sort = CoinsSort(CoinsSortColumn.PriceChange24h, SortDirection.Desc),
        )
        coEvery { places.coins(query) } returns CoinsPage(listOf(coin("bitcoin", "9")), 100)

        val item = repository.getMarketItems(MarketWidgetType.TopGainers).single()

        assertEquals("bitcoin", item.uid)
        assertEquals("BTC", item.title)
        assertEquals("1", item.label)
        assertEquals("€9", item.value)
        assertEquals("€500", item.subtitle)
        assertEquals(BigDecimal("2.75"), item.diff)
        assertEquals("https://p.cash/storage/coins/bitcoin/image.png", item.imageRemoteUrl)
        coVerify(exactly = 1) { places.coins(query) }
    }

    @Test
    fun watchlist_sortsBySelectedCurrency_skipsCustomIdsAndKeepsMissingPricesLast() = runBlocking {
        val ids = listOf("cheap", "unpriced", "dear")
        coEvery { favorites.getAll() } returns ids + "custom-token"
        coEvery { places.coinsByIds(ids, "eur") } returns listOf(
            coin("cheap", "1"), coin("unpriced", null), coin("dear", "9")
        )

        val items = repository.getMarketItems(MarketWidgetType.Watchlist)

        assertEquals(listOf("dear", "cheap", "unpriced"), items.map { it.uid })
        assertEquals(BigDecimal("-4"), items.first().diff)
        assertEquals("—", items.last().value)
    }

    @Test
    fun watchlist_usesSelectedPeriodForSortingAndDisplay() = runBlocking {
        every { menu.sorting } returns SortingField.TopGainers
        every { menu.timeDuration } returns TimeDuration.ThirtyDay
        val ids = listOf("missing", "loser", "winner")
        coEvery { favorites.getAll() } returns ids
        coEvery { places.coinsByIds(ids, "eur") } returns listOf(
            coin("missing", "1"), coin("loser", "9", "-2"), coin("winner", "5", "8"),
        )

        val items = repository.getMarketItems(MarketWidgetType.Watchlist)

        assertEquals(listOf("winner", "loser", "missing"), items.map { it.uid })
        assertEquals(BigDecimal("8"), items.first().diff)
        assertNull(items.last().diff)
    }

    @Test
    fun watchlist_noPublicIds_makesNoRequest() = runBlocking {
        coEvery { favorites.getAll() } returns listOf("custom-token")
        assertEquals(emptyList<MarketWidgetItem>(), repository.getMarketItems(MarketWidgetType.Watchlist))
        coVerify(exactly = 0) { places.coinsByIds(any(), any()) }
    }

    @Test
    fun bothWidgets_propagatePcashFailureToWidgetManagerWithoutFallback() = runBlocking {
        val error = PlaceRequestException(503)
        val ids = listOf("bitcoin")
        coEvery { favorites.getAll() } returns ids
        coEvery { places.coinsByIds(ids, "eur") } throws error
        coEvery { places.coins(any()) } throws error

        for (type in MarketWidgetType.entries) {
            assertSame(error, assertFailsWith<PlaceRequestException> { repository.getMarketItems(type) })
        }
        coVerify(exactly = 1) { places.coinsByIds(ids, "eur") }
        coVerify(exactly = 1) { places.coins(any()) }
    }

    private fun coin(id: String, price: String?, month: String? = null) = MarketCoin(
        id = id, name = id, symbol = "BTC", image = null, rank = 1,
        prices = price?.let { mapOf("eur" to BigDecimal(it)) }.orEmpty(),
        marketCaps = mapOf("eur" to BigDecimal("500")),
        volumes24h = emptyMap(),
        priceChanges = mapOf(
            ChartPeriod.DAY to mapOf("eur" to BigDecimal("2.75")),
            ChartPeriod.WEEK to mapOf("eur" to BigDecimal("-4")),
            ChartPeriod.MONTH to month?.let { mapOf("eur" to BigDecimal(it)) }.orEmpty(),
        ),
        isActive = true, isCurrency = false, isRealCurrency = false,
    )
}

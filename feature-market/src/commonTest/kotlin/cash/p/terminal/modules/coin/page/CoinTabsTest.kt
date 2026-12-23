package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.data.ExchangeListing
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.PlaceRequestException
import cash.p.terminal.network.pirate.domain.market.PricePoint
import cash.p.terminal.ui_compose.CoinFragmentInput
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.coVerify
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal

class CoinTabsTest : CoinPageTest() {

    private val analyticsKey = CoinPageKey("a", tab = CoinPageTab.Analytics)
    private val marketsKey = CoinPageKey("a", tab = CoinPageTab.Markets)

    @Before
    fun setUpTabs() {
        prices["bitcoin"] = listOf(PricePoint(0, 100.0), PricePoint(4_000, 100.0))
        prices["ethereum"] = prices.getValue("bitcoin")
        coEvery { extras.exchangeListings(any()) } returns
            listOf(ExchangeListing("Binance", null, isVerified = true, base = "A", tradeUrl = null))
        coEvery { extras.currencies() } returns emptyList()
    }

    // region analytics

    @Test
    fun comparePurpose_sideBOfAnExistingPair_hidesThePageCoinAndMarksTheReplacedOne() {
        val key = CoinPageKey("bitcoin", "ethereum", tab = CoinPageTab.Analytics)

        val purpose = key.comparePurpose(PairSide.B)

        assertEquals("bitcoin", purpose.opposite)
        assertEquals("ethereum", purpose.current)
    }

    @Test
    fun withSeries_failedReload_keepsTheFormerSeriesOnlyForALonePriceLine() {
        val seriesKey = SeriesKey("a", ChartPeriod.DAY)
        fun reloaded(key: CoinPageKey) = CoinPageModel(key, Currency("USD", "$", 2))
            .withSeries(seriesKey, Result.success(LoadedSeries(emptyList(), loadedAt = 0)), generation = 0)
            .retried()
            .let { it.withSeries(seriesKey, Result.failure(PlaceRequestException(500)), it.seriesGeneration) }
            .chartAnswer(seriesKey)

        assertTrue(reloaded(CoinPageKey("a"))?.isSuccess == true)
        assertTrue(reloaded(CoinPageKey("a", mode = ChartMode.Hybrid))?.isFailure == true)
        assertTrue(reloaded(CoinPageKey("a", "b"))?.isFailure == true)
    }

    @Test
    fun pairs_reenteredWhileOneSideIsLate_showNoRatioOfAnOldAndANewSeries() {
        prices["a"] = listOf(PricePoint(0, 100.0), PricePoint(4_000, 200.0))
        val viewModel = createViewModel(analyticsKey)
        fun bitcoinDay() =
            viewModel.state.analytics?.pairs?.single { it.coinId == "bitcoin" }?.changes?.get(ChartPeriod.DAY)
        assertEquals("+100.0%", bitcoinDay()?.text)
        viewModel.tabs.onSelectTab(CoinPageTab.Overview)
        settle()

        prices["a"] = listOf(PricePoint(0, 100.0), PricePoint(4_000, 150.0))
        prices["bitcoin"] = listOf(PricePoint(0, 100.0), PricePoint(4_000, 200.0))
        val lateA = CompletableDeferred<Unit>()
        places.seriesHandler = { id, period ->
            if (id == "a" && period == ChartPeriod.DAY) lateA.await()
            prices.getValue(id)
        }
        viewModel.tabs.onSelectTab(CoinPageTab.Analytics)
        settle()

        assertEquals(GAP, bitcoinDay()?.text)

        lateA.complete(Unit)
        settle()

        assertEquals("-25.0%", bitcoinDay()?.text)
    }

    @Test
    fun pairs_sameSeriesAskedForInAnotherOrder_showNoRatioOfAnOldAndANewSeries() {
        prices["bitcoin"] = listOf(PricePoint(0, 100.0), PricePoint(4_000, 120.0))
        prices["ethereum"] = listOf(PricePoint(0, 10.0), PricePoint(4_000, 10.0))
        val viewModel = createViewModel(CoinPageKey("bitcoin", "ethereum"))
        fun ethereumDay() =
            viewModel.state.analytics?.pairs?.single { it.coinId == "ethereum" }?.changes?.get(ChartPeriod.DAY)

        prices["bitcoin"] = listOf(PricePoint(0, 100.0), PricePoint(4_000, 150.0))
        prices["ethereum"] = listOf(PricePoint(0, 10.0), PricePoint(4_000, 20.0))
        val lateBitcoin = CompletableDeferred<Unit>()
        places.seriesHandler = { id, period ->
            if (id == "bitcoin" && period == ChartPeriod.DAY) lateBitcoin.await()
            prices.getValue(id)
        }
        viewModel.tabs.onSelectTab(CoinPageTab.Analytics)
        settle()

        assertEquals(GAP, ethereumDay()?.text)

        lateBitcoin.complete(Unit)
        settle()

        assertEquals("-25.0%", ethereumDay()?.text)
    }

    @Test
    fun rangePosition_edges_areKeptBetweenZeroAndOne() {
        assertEquals(0.25f, rangePosition(price = 12.5, low = 10.0, high = 20.0))
        assertEquals(1f, rangePosition(price = 25.0, low = 10.0, high = 20.0))
        assertEquals(0f, rangePosition(price = 5.0, low = 10.0, high = 20.0))
        assertEquals(0.5f, rangePosition(price = 10.0, low = 10.0, high = 10.0))
    }

    @Test
    fun range_ownPeriod_doesNotChangeTheChart() {
        places.cardHandler = { coinCard(it, price = "15", changes = mapOf(ChartPeriod.YEAR to "8")) }
        places.seriesHandler = { _, period ->
            val low = if (period == ChartPeriod.YEAR) 10.0 else 14.0
            listOf(PricePoint(0, low), PricePoint(1_000, 20.0))
        }
        val viewModel = createViewModel(analyticsKey)

        viewModel.tabs.onSelectAnalysisPeriod(ChartPeriod.YEAR)
        settle()

        val range = checkNotNull(viewModel.state.analytics).range
        assertEquals(listOf("$10.0", "$20.0"), listOf(range.low, range.high))
        assertEquals(0.5f, range.position)
        assertEquals(listOf(10.0, 20.0), range.trend)
        assertEquals("+8%", viewModel.state.coin.change.text)
        assertEquals(ChartPeriod.DAY, viewModel.state.key.period)
    }

    @Test
    fun range_zeroPrice_isNotTheLowest() {
        prices["a"] = listOf(PricePoint(0, 10.0), PricePoint(2_000, 0.0), PricePoint(4_000, 20.0))

        val range = checkNotNull(createViewModel(analyticsKey).state.analytics).range

        assertEquals("$10.0", range.low)
        assertEquals(listOf(10.0, 20.0), range.trend)
    }

    @Test
    fun range_seriesFails_isAnErrorAndRetryHelps() {
        places.seriesHandler = { _, _ -> throw PlaceRequestException(500) }
        val viewModel = createViewModel(analyticsKey)
        assertEquals(LoadStatus.Error, viewModel.state.analytics?.range?.status)
        assertNull(viewModel.state.analytics?.range?.position)

        places.seriesHandler = { id, _ -> prices.getValue(id) }
        viewModel.onRetry()
        settle()

        assertEquals(LoadStatus.Content, viewModel.state.analytics?.range?.status)
    }

    @Test
    fun pairs_addedCoin_comesBeforeBitcoinAndNothingRepeats() {
        fun pairsOf(key: CoinPageKey) = createViewModel(key).state.analytics?.pairs?.map { it.coinId }

        assertEquals(listOf(null, "b", "bitcoin", "ethereum"), pairsOf(analyticsKey.copy(coinB = "b")))
        assertEquals(listOf(null, "bitcoin", "ethereum"), pairsOf(analyticsKey.copy(coinB = "bitcoin")))
        assertEquals(listOf(null, "ethereum"), pairsOf(analyticsKey.copy(coinA = "bitcoin")))
    }

    @Test
    fun pairs_percent_isTheOneOfTheChartItOpens() {
        prices["a"] = listOf(PricePoint(0, 10.0), PricePoint(4_000, 20.0))
        val viewModel = createViewModel(analyticsKey.copy(coinB = "bitcoin"))
        val pair = viewModel.state.analytics?.pairs?.single { it.coinId == "bitcoin" }
        assertEquals("+100.0%", pair?.changes?.get(ChartPeriod.WEEK)?.text)

        viewModel.onToggleLine(ChartLineKind.Ratio)
        viewModel.tabs.onOpenChart("bitcoin", ChartPeriod.WEEK)
        settle()

        assertEquals(CoinPageKey("a", "bitcoin", ChartPeriod.WEEK), viewModel.state.key)
        assertEquals(setOf(ChartLineKind.Ratio), viewModel.lineValues().keys)
        assertEquals(pair?.changes?.get(ChartPeriod.WEEK), viewModel.state.comparison?.change)
    }

    @Test
    fun onOpenRankChart_hourOfTheAnalytics_becomesADay() {
        val viewModel = createViewModel(analyticsKey.copy(coinB = "b", analysisPeriod = ChartPeriod.HOUR))

        viewModel.tabs.onOpenRankChart(ChartPeriod.HOUR)
        settle()

        val expected = CoinPageKey("a", null, ChartPeriod.DAY, ChartMode.Rank, analysisPeriod = ChartPeriod.HOUR)
        assertEquals(expected, viewModel.state.key)
    }

    @Test
    fun extremesAndSupply_maximumIsUnknown_shareIsOfTheTotal() {
        val card = coinCard("a", price = "5").copy(
            ath = mapOf("usd" to BigDecimal("20")), athDates = mapOf("usd" to 7L),
            atl = mapOf("usd" to BigDecimal("4")),
            circulatingSupply = BigDecimal("25"), totalSupply = BigDecimal("100"),
        )
        places.cardHandler = { card }
        fun analytics() = checkNotNull(createViewModel(analyticsKey).state.analytics)

        val analytics = analytics()
        assertEquals("-75", analytics.ath.distance.text.substringBefore('.'))
        assertEquals("+25", analytics.atl.distance.text.substringBefore('.'))
        assertEquals(7L, analytics.ath.dateMs)
        assertEquals(GAP, analytics.supply.max)
        assertEquals(SupplyBasis.Total to 0.25f, analytics.supply.basis to analytics.supply.fraction)

        places.cardHandler = { card.copy(maxSupply = BigDecimal("250")) }
        assertEquals(SupplyBasis.Max to 0.1f, analytics().supply.let { it.basis to it.fraction })

        places.cardHandler = { card.copy(totalSupply = null) }
        assertEquals(CoinSupply("25 A", GAP, GAP, GAP, null, null), analytics().supply)
    }

    // endregion

    // region loading

    @Test
    fun tabs_notOpened_requestNothingForThem() {
        val viewModel = createViewModel()

        assertEquals(listOf("a" to ChartPeriod.DAY), places.seriesRequests)
        coVerify(exactly = 0) { extras.exchangeListings(any()) }
        assertNull(viewModel.state.analytics)
        assertNull(viewModel.state.markets)

        viewModel.tabs.onSelectTab(CoinPageTab.Markets)
        settle()

        assertTrue(places.seriesRequests.none { (id, _) -> id == "bitcoin" })
        coVerify(exactly = 1) { extras.exchangeListings("a") }
    }

    @Test
    fun onOpenCoin_choicesOfTheTabs_startOverAndTheTabStays() {
        places.tickersHandler = { listOf(ticker(quote = "btc"), ticker(quote = "usdt")) }
        val viewModel = createViewModel(marketsKey.copy(analysisPeriod = ChartPeriod.YEAR))
        viewModel.tabs.onToggleQuote("BTC")
        settle()
        assertEquals(1, viewModel.state.markets?.foundCount)

        viewModel.onOpenCoin("b")
        settle()

        assertEquals(CoinPageKey("b", tab = CoinPageTab.Markets), viewModel.state.key)
        assertEquals(MarketsSettings(), viewModel.state.markets?.settings)
        assertEquals(2, viewModel.state.markets?.foundCount)
    }

    /** The hybrid chart needs the same series with and without the pair, so closing it loads nothing anew. */
    @Test
    fun onCloseComparison_coinIsStillInTheAnalytics_itsPairStays() {
        val viewModel = createViewModel(analyticsKey.copy(coinB = "bitcoin", mode = ChartMode.Hybrid))

        viewModel.onCloseComparison()
        settle()

        val pair = viewModel.state.analytics?.pairs?.single { it.coinId == "bitcoin" }
        assertTrue(pair?.changes.orEmpty().values.none { it.text == GAP })
    }

    // endregion

    // region markets

    @Test
    fun markets_requestFails_isAnErrorAndRetryHelps() {
        places.tickersHandler = { throw PlaceRequestException(500) }
        val viewModel = createViewModel(marketsKey)
        assertEquals(LoadStatus.Error, viewModel.state.markets?.status)

        places.tickersHandler = { listOf(ticker()) }
        viewModel.onRetry()
        settle()

        assertEquals(1, viewModel.state.markets?.foundCount)
    }

    @Test
    fun markets_listingsFail_listStaysWithoutMarks() {
        places.tickersHandler = { listOf(ticker()) }
        coEvery { extras.exchangeListings(any()) } throws PlaceRequestException(500)

        val markets = checkNotNull(createViewModel(marketsKey).state.markets)

        assertEquals(LoadStatus.Content, markets.status)
        assertEquals(false, markets.canFilterVerified)
        assertNull(markets.rows.single().isVerified)
    }

    @Test
    fun onToggleQuote_sameQuoteAgain_showsAllFromTheFirstPortion() {
        places.tickersHandler = { List(25) { ticker(quote = "btc") } }
        val viewModel = createViewModel(marketsKey)
        viewModel.tabs.onShowMoreMarkets()
        settle()
        assertEquals(20, viewModel.state.markets?.rows?.size)

        viewModel.tabs.onToggleQuote("BTC")
        settle()
        assertEquals("BTC", viewModel.state.markets?.settings?.quote)
        assertEquals(10, viewModel.state.markets?.rows?.size)

        viewModel.tabs.onToggleQuote("BTC")
        settle()
        assertNull(viewModel.state.markets?.settings?.quote)
    }

    @Test
    fun onOpenConverter_market_keepsItsPairInTheConverter() {
        places.tickersHandler = { listOf(ticker(quote = "btc", targetId = "bitcoin")) }
        val viewModel = createViewModel(marketsKey)
        val unit = viewModel.state.markets?.rows?.single()?.converterUnit

        viewModel.tabs.onOpenConverter(checkNotNull(unit))
        settle()

        val converter = viewModel.converter.uiState.value?.converter
        assertEquals(listOf("coin:a", "coin:bitcoin"), listOf(converter?.top?.key, converter?.bottom?.key))
        assertEquals(CoinPageTab.Overview, viewModel.state.key.tab)
        assertEquals(ConverterUnit.Coin("bitcoin", "BTC"), unit)
    }

    // endregion

    @Test
    fun toPageKey_namesOfTheInput_fillTheKeyAndUnknownOnesAreIgnored() {
        val full = CoinFragmentInput("a", compareUid = "b", period = "WEEK", mode = "Rank", tab = "Markets")

        assertEquals(
            CoinPageKey("a", "b", ChartPeriod.WEEK, ChartMode.Rank, CoinPageTab.Markets),
            full.toPageKey(),
        )
        assertEquals(CoinPageKey("a"), CoinFragmentInput("a", period = "century", mode = "", tab = "?").toPageKey())
    }
}

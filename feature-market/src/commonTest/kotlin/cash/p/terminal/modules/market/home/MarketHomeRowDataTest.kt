package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.modules.market.data.CexVolumeUsd
import cash.p.terminal.modules.market.data.RankChangeWindow
import cash.p.terminal.modules.market.settings.MarketMetric
import cash.p.terminal.modules.market.settings.MetricsDraft
import cash.p.terminal.modules.market.settings.MetricsPreset
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinsPage
import cash.p.terminal.network.pirate.domain.market.PlaceRequestException
import cash.p.terminal.network.pirate.domain.market.PricePoint
import cash.p.terminal.network.pirate.domain.market.RankPoint
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class MarketHomeRowDataTest : MarketHomeViewModelFixture() {

    private val noon = clock.now()
    private var rowRank: Int? = null
    private var journalRequests = 0

    @Test
    fun onSelectMetric_changeOfAFixedPeriod_sparklineAndCoinPageFollowIt() {
        places.seriesHandler = { _, period ->
            if (period == ChartPeriod.WEEK) listOf(PricePoint(0, 1.0), PricePoint(1, 2.0)) else emptyList()
        }
        settings.apply(MetricsDraft(preset = MetricsPreset.PriceChange))
        val viewModel = createViewModel()

        viewModel.onSelectMetric(MarketMetric.Change7d)
        settle()

        assertEquals(ChartPeriod.DAY, viewModel.state.period)
        assertEquals(ChartPeriod.WEEK, viewModel.state.rowPeriod)
        assertEquals(listOf(1.0, 2.0), viewModel.state.list.rows.first().sparkline)

        viewModel.onSelectTab(Tab.Wallet)
        settle()
        assertEquals(ChartPeriod.DAY, viewModel.state.rowPeriod)
    }

    @Test
    fun onRefresh_sameRows_getTheirSparklinesAgain() {
        places.seriesHandler = { _, _ -> listOf(PricePoint(0, 1.0), PricePoint(1, 2.0)) }
        val viewModel = createViewModel()

        viewModel.onRefresh()
        settle()

        assertNotNull(viewModel.state.list.rows.first().sparkline)
    }

    @Test
    fun onSelectTab_currentTabAgain_refreshStillAsksForTheReportedRows() {
        store.launchPage = "Watchlist"
        favoriteIds.value = (10..24).map { "f$it" }.toSet()
        every { marketKit.fullCoins(any<List<String>>()) } returns emptyList()
        val viewModel = createViewModel()
        viewModel.onVisibleRows(listOf("f24"))
        settle()

        viewModel.onSelectTab(Tab.Watchlist)
        places.seriesRequests.clear()
        viewModel.onRefresh()
        settle()

        assertTrue(places.seriesRequests.any { it.first == "f24" })
    }

    @Test
    fun onSelectTab_currentTabWhileSearching_keepsTheSearchAndRefreshAsksForTheReportedRows() {
        store.launchPage = "Watchlist"
        favoriteIds.value = (10..24).map { "f$it" }.toSet()
        every { marketKit.fullCoins(any<List<String>>()) } returns emptyList()
        val viewModel = createViewModel()
        viewModel.onVisibleRows(listOf("f24"))
        viewModel.onSearchQueryChange("")
        settle()

        viewModel.onSelectTab(Tab.Watchlist)
        places.seriesRequests.clear()
        viewModel.onRefresh()
        settle()

        assertEquals("", viewModel.state.search?.query)
        assertTrue(places.seriesRequests.any { it.first == "f24" })
    }

    @Test
    fun onRefresh_rowRequestStartedBeforeIt_doesNotOverwriteTheNewAnswer() {
        val viewModel = createViewModel()
        places.seriesHandler = { id, _ ->
            if (id == P_CASH_PICKS.first()) delay(60_000)
            listOf(PricePoint(0, 9.0), PricePoint(1, 8.0))
        }
        viewModel.onRefresh()
        scheduler.advanceTimeBy(1_000)

        places.seriesHandler = { _, _ -> listOf(PricePoint(0, 1.0), PricePoint(1, 2.0)) }
        viewModel.onRefresh()
        settle()

        assertEquals(listOf(1.0, 2.0), viewModel.state.picks.items.first().sparkline)
    }

    @Test
    fun sparkline_nextListAnswer_isAskedAgainAndAFailureKeepsTheShownOne() {
        var series: () -> List<PricePoint> = { listOf(PricePoint(0, 1.0), PricePoint(1, 2.0)) }
        places.seriesHandler = { _, _ -> series() }
        store.launchPage = "Watchlist"
        favoriteIds.value = setOf("c1")
        every { marketKit.fullCoins(any<List<String>>()) } returns emptyList()
        val viewModel = createViewModel()

        series = { throw PlaceRequestException(500) }
        viewModel.awayAndBack(1.hours)
        val afterFailure = viewModel.state.list.rows.single().sparkline
        series = { listOf(PricePoint(0, 3.0), PricePoint(1, 4.0)) }
        viewModel.awayAndBack(1.hours)

        assertEquals(listOf(1.0, 2.0), afterFailure)
        assertEquals(listOf(3.0, 4.0), viewModel.state.list.rows.single().sparkline)
    }

    @Test
    fun onVisibleRows_rowScrolledBackAfterItsCacheExpired_isAskedAgainAndShowsTheNewValue() {
        var series = listOf(PricePoint(0, 1.0), PricePoint(1, 2.0))
        places.seriesHandler = { _, _ -> series }
        val viewModel = createViewModel()
        viewModel.onVisibleRows(listOf("c1"))
        settle()
        viewModel.onVisibleRows(listOf("c20"))
        settle()

        series = listOf(PricePoint(0, 3.0), PricePoint(1, 4.0))
        places.seriesRequests.clear()
        viewModel.onVisibleRows(listOf("c1"))
        settle()

        assertTrue(places.seriesRequests.any { it.first == "c1" })
        assertEquals(listOf(3.0, 4.0), viewModel.state.list.rows.single { it.id == "c1" }.sparkline)
    }

    @Test
    fun sparkline_zeroPrice_isLeftOut() {
        places.seriesHandler = { _, _ -> listOf(PricePoint(0, 1.0), PricePoint(1, 0.0), PricePoint(2, 2.0)) }

        assertEquals(listOf(1.0, 2.0), createViewModel().state.list.rows.first().sparkline)
    }

    @Test
    fun onVisibleRows_sparklines_neverMoreThanFourRequestsAtOnce() {
        var active = 0
        var peak = 0
        places.seriesHandler = { id, _ ->
            active++
            peak = maxOf(peak, active)
            delay(1_000)
            active--
            if (id == "c3") error("no series") else listOf(PricePoint(0, 1.0), PricePoint(1, 2.0))
        }
        val viewModel = createViewModel()

        viewModel.onVisibleRows(catalog.take(10).map { it.id })
        settle()

        assertEquals(4, peak)
        assertNull(viewModel.state.list.rows.single { it.id == "c3" }.sparkline)
        assertNotNull(viewModel.state.list.rows.single { it.id == "c4" }.sparkline)
    }

    @Test
    fun rankChange_notAskedUntilTheMetricIsShownAndThenOnlyForVisibleRows() {
        coEvery { extras.rankJournal(any(), any()) } returns listOf(RankPoint(0, 3), RankPoint(now(), 1))
        settings.apply(MetricsDraft().add(MarketMetric.RankChange24h))
        val viewModel = createViewModel()
        viewModel.onVisibleRows(listOf("c1", "c2"))
        settle()
        coVerify(exactly = 0) { extras.rankJournal(any(), any()) }

        viewModel.onSelectMetric(MarketMetric.RankChange24h)
        settle()

        coVerify(exactly = 1) { extras.rankJournal("c1", RankChangeWindow.Day) }
        coVerify(exactly = 1) { extras.rankJournal("c2", RankChangeWindow.Day) }
        coVerify(exactly = 0) { extras.rankJournal("c3", any()) }
        val cell = viewModel.state.list.rows.first { it.id == "c1" }.cells.getValue(MarketMetric.RankChange24h)
        assertEquals("#1", cell.primary)
        assertEquals("2", cell.secondary)
        assertTrue(viewModel.state.list.rows.first { it.id == "c3" }.cells[MarketMetric.RankChange24h] == null)
    }

    @Test
    fun rankChange_windowMovedAndRankChangedWhileAway_isCountedFromTheJournalAtTheShownTime() {
        val journal = listOf(at(-25.hours, 50), at(-(23.hours + 55.minutes), 54), at(-1.hours, 49))
        rowRank = 49
        val viewModel = watchlistWithRankChange { journal }
        assertEquals(MetricCell("#49", "1", Trend.Up), viewModel.rankCell())

        rowRank = 53
        viewModel.awayAndBack(15.minutes)

        assertEquals(MetricCell("#53", "1", Trend.Up), viewModel.rankCell())
    }

    @Test
    fun rankChange_journalCachedBeforeTheListAskedForIt_isAskedForAgainAfterTheNextListAnswer() {
        var journal = listOf(at(-48.hours, 3))
        rowRank = 3
        scheduler.advanceTimeBy(9.minutes)
        val viewModel = watchlistWithRankChange { journal }
        assertEquals(MetricCell("#3", "0", Trend.Neutral), viewModel.rankCell())
        val requests = journalRequests

        journal = listOf(at(-48.hours, 3), at(10.minutes, null))
        rowRank = null
        viewModel.awayAndBack(6.minutes)

        assertTrue(journalRequests > requests)
        assertEquals(MetricCell(GAP), viewModel.rankCell())
    }

    @Test
    fun onRefresh_rankRequestFails_keepsTheShownJournalAndALaterTabReturnRenewsIt() {
        var journal: () -> List<RankPoint> = { listOf(at(-25.hours, 50)) }
        rowRank = 48
        val viewModel = watchlistWithRankChange { journal() }
        assertEquals(MetricCell("#48", "2", Trend.Up), viewModel.rankCell())

        journal = { throw PlaceRequestException(500) }
        viewModel.onRefresh()
        settle()
        assertEquals(MetricCell("#48", "2", Trend.Up), viewModel.rankCell())

        journal = { listOf(at(-25.hours, 47)) }
        viewModel.awayAndBack(15.minutes)

        assertEquals(MetricCell("#48", "1", Trend.Down), viewModel.rankCell())
    }

    @Test
    fun rankChange_firstRequestFailed_isAskedForAgainAfterTheNextListAnswer() {
        var journal: () -> List<RankPoint> = { throw PlaceRequestException(500) }
        rowRank = 48
        val viewModel = watchlistWithRankChange { journal() }
        assertEquals(MetricCell(GAP), viewModel.rankCell())

        journal = { listOf(at(-25.hours, 50)) }
        viewModel.awayAndBack(1.minutes)

        assertEquals(MetricCell("#48", "2", Trend.Up), viewModel.rankCell())
    }

    @Test
    fun rankChange_watchlistSearchMatchesNothing_asksForNoJournal() {
        store.launchPage = "Watchlist"
        favoriteIds.value = (10..24).map { "f$it" }.toSet()
        every { marketKit.fullCoins(any<List<String>>()) } returns emptyList()
        coEvery { extras.rankJournal(any(), any()) } returns emptyList()
        settings.apply(MetricsDraft().add(MarketMetric.RankChange24h))
        val viewModel = createViewModel()
        viewModel.onSearchQueryChange("")
        viewModel.onSearchQueryChange("zzz")
        viewModel.onVisibleRows(emptyList())
        settle()

        viewModel.onSelectMetric(MarketMetric.RankChange24h)
        settle()

        coVerify(exactly = 0) { extras.rankJournal(any(), any()) }
    }

    private fun at(offset: Duration, rank: Int?) = RankPoint((noon + offset).toEpochMilliseconds(), rank)

    /** Watchlist of c1 with Rank change 24h shown; c1 has [rowRank] in the list. */
    private fun watchlistWithRankChange(journal: () -> List<RankPoint>): MarketHomeViewModel {
        store.launchPage = "Watchlist"
        favoriteIds.value = setOf("c1")
        places.byIdsHandler = { ids -> ids.map { marketCoin(it, rank = rowRank) } }
        every { marketKit.fullCoins(any<List<String>>()) } returns emptyList()
        coEvery { extras.rankJournal(any(), any()) } returns emptyList()
        coEvery { extras.rankJournal("c1", RankChangeWindow.Day) } answers {
            journalRequests++
            journal()
        }
        settings.apply(MetricsDraft().add(MarketMetric.RankChange24h))
        val viewModel = createViewModel()
        viewModel.onSelectMetric(MarketMetric.RankChange24h)
        settle()
        return viewModel
    }

    private fun MarketHomeViewModel.rankCell() = state.list.rows.single().cells.getValue(MarketMetric.RankChange24h)

    private fun MarketHomeViewModel.awayAndBack(away: Duration) {
        onSelectTab(Tab.Coins)
        settle()
        scheduler.advanceTimeBy(away)
        onSelectTab(Tab.Watchlist)
        settle()
    }

    @Test
    fun volume7d_oneRequestForAllRowsAndGapForMissingCoin() {
        coEvery { extras.cexVolumes() } returns mapOf("c1" to CexVolumeUsd(BigDecimal("70"), null))
        settings.apply(MetricsDraft().add(MarketMetric.Volume7d))
        val viewModel = createViewModel()
        viewModel.onSelectMetric(MarketMetric.Volume7d)

        viewModel.onVisibleRows(catalog.take(5).map { it.id })
        settle()

        coVerify(exactly = 1) { extras.cexVolumes() }
        val rows = viewModel.state.list.rows
        assertEquals("$70", rows.first { it.id == "c1" }.cells.getValue(MarketMetric.Volume7d).primary)
        assertEquals(GAP, rows.first { it.id == "c2" }.cells.getValue(MarketMetric.Volume7d).primary)
    }

    @Test
    fun volume7d_noRateForTheCurrency_isGapNotUsdUnderAnotherCurrency() {
        baseCurrency = Currency("RUB", "₽", 2)
        coEvery { extras.usdRate("RUB") } returns null
        coEvery { extras.cexVolumes() } returns mapOf("c1" to CexVolumeUsd(BigDecimal("70"), null))
        settings.apply(MetricsDraft().add(MarketMetric.Volume7d))
        val viewModel = createViewModel()

        viewModel.onSelectMetric(MarketMetric.Volume7d)
        settle()

        val cell = viewModel.state.list.rows.first { it.id == "c1" }.cells.getValue(MarketMetric.Volume7d)
        assertEquals(GAP, cell.primary)
    }

    @Test
    fun cells_classicSet_areReadyTextsWithGapsForMissingValues() {
        val coin = marketCoin("a", price = "2", changes = mapOf(ChartPeriod.DAY to "-1.5"))
        places.coinsHandler = { CoinsPage(listOf(coin), 1) }
        val viewModel = createViewModel()

        val cells = viewModel.state.list.rows.single().cells

        assertEquals(MetricCell("$2", "-1.5%", Trend.Down), cells[MarketMetric.PriceWithChange])
        assertEquals(GAP, cells.getValue(MarketMetric.Volume24h).primary)
        assertEquals(GAP, cells.getValue(MarketMetric.MarketCap).primary)
        assertEquals(GAP, cells.getValue(MarketMetric.PriceBtc).primary)
    }
}

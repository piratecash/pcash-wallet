package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.market.converter.ConverterEvent
import cash.p.terminal.modules.market.converter.ConverterSide
import cash.p.terminal.modules.market.data.HoldingWallet
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.marketCoin
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.PlaceNotFoundException
import cash.p.terminal.network.pirate.domain.market.PlaceRequestException
import cash.p.terminal.network.pirate.domain.market.PricePoint
import cash.p.terminal.network.pirate.domain.market.RankPoint
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.every
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours

class CoinPageViewModelTest : CoinPageTest() {

    // region coin

    @Test
    fun start_cardAndListEntry_volumeComesFromTheListEntry() {
        places.cardHandler = { coinCard(it, price = "7") }

        val state = createViewModel().state

        assertEquals(CoinStatus.Content, state.coin.status)
        assertEquals("$7", state.coin.price)
        assertEquals("$70", state.facts.volume24h)
        assertEquals(GAP, state.facts.marketCap)
    }

    @Test
    fun start_coinUnknownToBothSources_isNotFound() {
        places.cardHandler = { throw PlaceNotFoundException(it) }
        places.byIdsHandler = { emptyList() }

        assertEquals(CoinStatus.NotFound, createViewModel().state.coin.status)
    }

    @Test
    fun start_coinNotLoaded_titleShowsNoUid() {
        places.cardHandler = { throw PlaceRequestException(500) }
        places.byIdsHandler = { throw PlaceRequestException(500) }

        val coin = createViewModel().state.coin

        assertEquals(listOf(CoinStatus.Error, ""), listOf(coin.status, coin.symbol))
    }

    @Test
    fun start_coinBNotLoaded_comparisonStillNamesItByUid() {
        places.cardHandler = { if (it == "b") throw PlaceRequestException(500) else coinCard(it) }
        places.byIdsHandler = { ids -> ids.filter { it != "b" }.map { marketCoin(it) } }

        val coinB = createViewModel(CoinPageKey("a", "b")).state.comparison?.coinB

        assertEquals("b", coinB?.symbol)
    }

    @Test
    fun start_cardNotFoundButTheListRequestFailed_isAnErrorAndRetryHelps() {
        places.cardHandler = { throw PlaceNotFoundException(it) }
        places.byIdsHandler = { throw PlaceRequestException(500) }
        val viewModel = createViewModel()
        assertEquals(CoinStatus.Error, viewModel.state.coin.status)

        places.byIdsHandler = { listOf(marketCoin("a")) }
        viewModel.onRetry()
        settle()

        assertEquals(CoinStatus.Content, viewModel.state.coin.status)
    }

    @Test
    fun onOpenCoin_neighbour_keepsPeriodAndMode() {
        val viewModel = createViewModel(CoinPageKey("a", period = ChartPeriod.WEEK, mode = ChartMode.Rank))

        viewModel.onOpenCoin(checkNotNull(viewModel.state.nextCoinId))
        settle()

        assertEquals(CoinPageKey("after-a", null, ChartPeriod.WEEK, ChartMode.Rank), viewModel.state.key)
        assertEquals("after-after-a", viewModel.state.nextCoinId)
    }

    @Test
    fun onSelectMode_hourAndRank_switchesToDayAndHourStaysUnavailable() {
        val viewModel = createViewModel(CoinPageKey("a", period = ChartPeriod.HOUR))

        viewModel.onSelectMode(ChartMode.Rank)
        viewModel.onSelectPeriod(ChartPeriod.HOUR)
        settle()

        assertEquals(ChartPeriod.DAY, viewModel.state.key.period)
        assertEquals(listOf(ChartPeriod.HOUR), viewModel.state.changes.filterNot { it.canSelect }.map { it.period })
    }

    @Test
    fun onSelectPeriod_formerPeriodAnswersLate_showsOnlyTheNewOne() {
        val gate = CompletableDeferred<Unit>()
        places.seriesHandler = { _, period ->
            if (period == ChartPeriod.DAY) withContext(NonCancellable) { gate.await() }
            listOf(PricePoint(0, 1.0), PricePoint(1_000, if (period == ChartPeriod.DAY) 111.0 else 222.0))
        }
        val viewModel = createViewModel()

        viewModel.onSelectPeriod(ChartPeriod.WEEK)
        gate.complete(Unit)
        settle()

        assertEquals(mapOf(ChartLineKind.PriceA to 222.0), viewModel.lineValues())
    }

    @Test
    fun chart_rankWithoutChanges_isAFlatLineOfTheCurrentRank() {
        val viewModel = createViewModel(CoinPageKey("a", mode = ChartMode.Rank))

        val points = viewModel.state.chart.lines.single().series.points

        assertEquals(setOf(5.0), points.map { it.value }.toSet())
        assertEquals(86_400L, points.last().time - points.first().time)
    }

    @Test
    fun chart_rankPointsWithoutAPlace_areNotDrawnAsZero() {
        places.rankHandler = { _, _ -> listOf(RankPoint(1_000, 9), RankPoint(2_000, null)) }

        val viewModel = createViewModel(CoinPageKey("a", mode = ChartMode.Rank, period = ChartPeriod.MAX))

        assertTrue(viewModel.state.chart.lines.isEmpty())
    }

    @Test
    fun chart_rankBecameUnknownInThePeriod_hasNoRankLineAndSaysThereIsNoData() {
        rankJournal(-48 to 3, -12 to null)

        val chart = createViewModel(CoinPageKey("a", mode = ChartMode.Rank)).state.chart

        assertTrue(chart.lines.isEmpty())
        assertEquals(ChartNotice.NoData, chart.notice)
    }

    @Test
    fun chart_rankKnownAgainAfterAGap_hasNoRankLine() {
        rankJournal(-48 to 3, -12 to null, -6 to 8)

        val chart = createViewModel(CoinPageKey("a", mode = ChartMode.Rank)).state.chart

        assertTrue(chart.lines.isEmpty())
        assertEquals(ChartNotice.NoData, chart.notice)
    }

    @Test
    fun chart_hybridWithAnUnknownRank_keepsOnlyThePriceLine() {
        val now = Clock.System.now().epochSeconds
        prices["a"] = listOf(PricePoint((now - 20 * 3_600) * 1_000, 10.0), PricePoint(now * 1_000, 12.0))
        rankJournal(-48 to 3, -12 to null)

        val chart = createViewModel(CoinPageKey("a", mode = ChartMode.Hybrid)).state.chart

        assertEquals(listOf(ChartLineKind.PriceA), chart.lines.map { it.kind })
        assertEquals(listOf(10.0, 12.0), chart.lines.single().series.points.map { it.value })
    }

    /** Records [hours] before now; a null rank is the server's -1. */
    private fun rankJournal(vararg hours: Pair<Int, Int?>) {
        val now = Clock.System.now()
        val journal = hours.map { (h, rank) -> RankPoint((now + h.hours).toEpochMilliseconds(), rank) }
        places.rankHandler = { _, _ -> journal }
    }

    @Test
    fun chart_zeroPrice_isNotDrawn() {
        prices["a"] = listOf(PricePoint(0, 10.0), PricePoint(2_000, 0.0), PricePoint(4_000, 12.0))

        val line = createViewModel().state.chart.lines.single()

        assertEquals(listOf(10.0, 12.0), line.series.points.map { it.value })
    }

    @Test
    fun chart_reloadOfALonePriceLineFails_keepsItsLine() {
        val viewModel = createViewModel()
        viewModel.onSelectPeriod(ChartPeriod.WEEK)
        settle()
        places.seriesHandler = { _, _ -> throw PlaceRequestException(500) }

        viewModel.onSelectPeriod(ChartPeriod.DAY)
        settle()

        assertEquals(mapOf(ChartLineKind.PriceA to 10.0), viewModel.lineValues())
        assertEquals(LoadStatus.Content, viewModel.state.chart.status)
    }

    @Test
    fun chart_hybridAfterAnEmptyRankJournal_rankFailureIsAnErrorAndNotAFlatLine() {
        val viewModel = createViewModel(CoinPageKey("a", mode = ChartMode.Rank))
        assertEquals(setOf(ChartLineKind.RankA), viewModel.lineValues().keys)
        places.rankHandler = { _, _ -> throw PlaceRequestException(404) }

        viewModel.onSelectMode(ChartMode.Hybrid)
        settle()

        assertEquals(setOf(ChartLineKind.PriceA), viewModel.lineValues().keys)
        assertEquals(LoadStatus.Error, viewModel.state.chart.status)

        places.rankHandler = { _, _ -> emptyList() }
        viewModel.onRetry()
        settle()

        assertEquals(setOf(ChartLineKind.PriceA, ChartLineKind.RankA), viewModel.lineValues().keys)
        assertEquals(LoadStatus.Content, viewModel.state.chart.status)
    }

    @Test
    fun chart_noRateForTheCurrency_hidesPricesInsteadOfShowingDollars() {
        coEvery { extras.usdRate("RUB") } returns null
        val viewModel = createViewModel(CoinPageKey("a", "b"))
        viewModel.onToggleLine(ChartLineKind.PriceA)
        settle()
        assertEquals(setOf(ChartLineKind.PriceA, ChartLineKind.Ratio), viewModel.lineValues().keys)

        baseCurrency = Currency("RUB", "₽", 2)
        currencyUpdates.tryEmit(Unit)
        settle()

        assertEquals(mapOf(ChartLineKind.Ratio to 2.0), viewModel.lineValues())
        assertEquals(LoadStatus.Error, viewModel.state.chart.status)
    }

    // endregion

    // region comparison

    @Test
    fun onSelectSide_pairReplacedWhileTheFormerIsLoading_showsOnlyTheNewPair() {
        val gate = CompletableDeferred<Unit>()
        places.seriesHandler = { id, _ ->
            if (id == "b") withContext(NonCancellable) { gate.await() }
            prices.getValue(id)
        }
        val viewModel = createViewModel(CoinPageKey("a", "b"))

        viewModel.onSelectSide(PairSide.B, "c")
        gate.complete(Unit)
        settle()

        assertEquals("c", viewModel.state.comparison?.coinB?.id)
        assertEquals("5.0", viewModel.state.comparison?.rate)
        assertEquals(mapOf(ChartLineKind.Ratio to 5.0), viewModel.lineValues())
    }

    @Test
    fun onSelectSide_coinOfTheOtherSide_isIgnored() {
        val viewModel = createViewModel(CoinPageKey("a", "b"))

        viewModel.onSelectSide(PairSide.B, "a")
        viewModel.onSelectSide(PairSide.A, "b")
        settle()

        assertEquals(listOf("a", "b"), viewModel.state.key.coins)
    }

    @Test
    fun onSwapSides_thenClose_leavesTheCoinOnTheLeft() {
        val viewModel = createViewModel(CoinPageKey("a", "b"))

        viewModel.onSwapSides()
        settle()
        assertEquals(mapOf(ChartLineKind.Ratio to 0.5), viewModel.lineValues())

        viewModel.onCloseComparison()
        settle()
        assertEquals(CoinPageKey("b"), viewModel.state.key)
        assertNull(viewModel.state.comparison)
        assertEquals(mapOf(ChartLineKind.PriceA to 5.0), viewModel.lineValues())
    }

    @Test
    fun onToggleLine_allLinesOff_asksToSelectLinesAndANewCoinBringsTheRatioBack() {
        val viewModel = createViewModel(CoinPageKey("a", "b"))

        viewModel.onToggleLine(ChartLineKind.Ratio)
        settle()
        assertEquals(ChartNotice.SelectLines, viewModel.state.chart.notice)
        assertTrue(viewModel.state.chart.lines.isEmpty())

        viewModel.onSelectSide(PairSide.B, "c")
        settle()
        assertEquals(setOf(ChartLineKind.Ratio), viewModel.lineValues().keys)
    }

    @Test
    fun onSelectMode_hybrid_hidesThePairAndRestoresItAfterwards() {
        val viewModel = createViewModel(CoinPageKey("a", "b"))

        viewModel.onSelectMode(ChartMode.Hybrid)
        settle()
        assertNull(viewModel.state.comparison)
        assertEquals(setOf(ChartLineKind.PriceA, ChartLineKind.RankA), viewModel.lineValues().keys)
        assertTrue(viewModel.state.changes.all { it.ratio == null })

        viewModel.onSelectMode(ChartMode.Price)
        settle()
        assertEquals("b", viewModel.state.comparison?.coinB?.id)
        assertEquals(setOf(ChartLineKind.Ratio), viewModel.lineValues().keys)
    }

    /** Vector 3 of the reference: the histories differ, so the percents of the cards would give +10%. */
    @Test
    fun changes_ratio_equalsTheChartAndNotThePercentsOfTheCards() {
        prices["a"] = listOf(PricePoint(0, 100.0), PricePoint(2_000, 120.0), PricePoint(4_000, 132.0))
        prices["b"] = listOf(PricePoint(1_000, 10.0), PricePoint(3_000, 12.0))
        val dayChanges = mapOf("a" to "32", "b" to "20")
        places.cardHandler = { coinCard(it, changes = mapOf(ChartPeriod.DAY to dayChanges.getValue(it))) }
        val viewModel = createViewModel(CoinPageKey("a", "b"))

        val ratio = viewModel.state.chart.lines.single().series.points
        val row = viewModel.state.changes.single { it.period == ChartPeriod.DAY }
        val inTable = checkNotNull(row.ratio).text.removeSuffix("%").toDouble()

        assertEquals("+32%", row.coinA.text)
        assertEquals("+20%", row.coinB?.text)
        assertEquals(-4.545454545454546, inTable, 1e-8)
        assertEquals(100 * (ratio.last().value / ratio.first().value - 1), inTable, 1e-8)
        assertEquals(row.ratio, viewModel.state.comparison?.change)
    }

    @Test
    fun changes_otherPeriodsFail_areGapsAndTheChartStays() {
        places.seriesHandler = { id, period ->
            if (period == ChartPeriod.YEAR) throw PlaceRequestException(500)
            prices.getValue(id)
        }

        val viewModel = createViewModel(CoinPageKey("a", "b"))

        assertEquals(GAP, viewModel.state.changes.single { it.period == ChartPeriod.YEAR }.ratio?.text)
        assertEquals("0.0%", viewModel.state.changes.single { it.period == ChartPeriod.WEEK }.ratio?.text)
        assertEquals(LoadStatus.Content, viewModel.state.chart.status)
    }

    @Test
    fun changes_comparison_neverMoreThanFourRequestsAtOnce() {
        var active = 0
        var peak = 0
        places.seriesHandler = { id, _ ->
            active++
            peak = maxOf(peak, active)
            delay(1_000)
            active--
            prices.getValue(id)
        }

        createViewModel(CoinPageKey("a", "b"))

        assertEquals(4, peak)
    }

    @Test
    fun chart_oneSideFails_keepsTheOtherAndRetryBringsTheRatio() {
        places.seriesHandler = { id, _ -> if (id == "b") throw PlaceRequestException(500) else prices.getValue(id) }
        val viewModel = createViewModel(CoinPageKey("a", "b"))

        assertEquals(mapOf(ChartLineKind.PriceA to 10.0), viewModel.lineValues())
        assertEquals(LoadStatus.Error, viewModel.state.chart.status)
        assertEquals(GAP, viewModel.state.comparison?.rate)

        places.seriesHandler = { id, _ -> prices.getValue(id) }
        viewModel.onRetry()
        settle()

        assertEquals(mapOf(ChartLineKind.Ratio to 2.0), viewModel.lineValues())
        assertEquals(LoadStatus.Content, viewModel.state.chart.status)
    }

    @Test
    fun chart_sideLoadedBeforeFailsInThePair_failureIsShownUntilRetry() {
        val viewModel = createViewModel()
        places.seriesHandler = { id, _ -> if (id == "a") throw PlaceRequestException(500) else prices.getValue(id) }

        viewModel.onSelectSide(PairSide.B, "b")
        settle()

        assertEquals(mapOf(ChartLineKind.PriceB to 5.0), viewModel.lineValues())
        assertEquals(LoadStatus.Error, viewModel.state.chart.status)
        assertEquals(GAP, viewModel.state.comparison?.rate)

        places.seriesHandler = { id, _ -> prices.getValue(id) }
        viewModel.onRetry()
        settle()

        assertEquals(mapOf(ChartLineKind.Ratio to 2.0), viewModel.lineValues())
    }

    @Test
    fun chart_zeroPriceInThePair_isAGapOfTheRatioAndNotAnInterpolatedPoint() {
        prices["a"] = listOf(PricePoint(0, 10.0), PricePoint(2_000, 0.0), PricePoint(4_000, 12.0))
        prices["b"] = listOf(PricePoint(0, 5.0), PricePoint(2_000, 5.0), PricePoint(4_000, 5.0))

        val ratio = createViewModel(CoinPageKey("a", "b")).state.chart.lines.single()

        assertEquals(listOf(0L, 4L), ratio.series.points.map { it.time })
    }

    @Test
    fun chart_historiesDoNotOverlap_drawsBothPricesWithANotice() {
        prices["b"] = listOf(PricePoint(9_000, 5.0), PricePoint(10_000, 6.0))

        val chart = createViewModel(CoinPageKey("a", "b")).state.chart

        assertEquals(ChartNotice.NoCommonData, chart.notice)
        assertEquals(listOf(ChartLineKind.PriceA, ChartLineKind.PriceB), chart.lines.map { it.kind })
    }

    // endregion

    // region wallet and converter

    @Test
    fun holdings_coinChanges_balanceServiceIsNotStartedAgain() {
        val viewModel = createViewModel()

        viewModel.onOpenCoin("b")
        settle()

        assertEquals(1, holdingsSubscriptions)
    }

    @Test
    fun holding_hiddenCoin_hasNoTextsAndNoBalanceForTheConverter() {
        val viewModel = createViewModel()
        setHoldings(holding())
        assertEquals("3 A", viewModel.state.holding?.amount)
        viewModel.converter.insertBalance(ConverterSide.Top)
        settle()
        assertEquals("3", viewModel.converter.uiState.value?.converter?.input)

        setHoldings(holding(isHidden = true))

        assertEquals(true, viewModel.state.holding?.isHidden)
        assertNull(viewModel.state.holding?.amount)
        assertEquals("", viewModel.converter.uiState.value?.converter?.input)
        assertNull(viewModel.converter.uiState.value?.balanceAt(ConverterSide.Top))
    }

    @Test
    fun holdings_accountSwitched_takesBackTheInsertedBalanceAndOffersNoneWhileLoading() {
        val viewModel = createViewModel()
        setHoldings(holding())
        viewModel.converter.insertBalance(ConverterSide.Top)
        settle()

        holdings.value = MarketHoldings("second", "USD", false, listOf(holding().copy(amount = BigDecimal("5"))))
        settle()
        val afterSwitch = viewModel.converter.uiState.value?.converter?.input
        holdings.value = MarketHoldings("third", "USD", false, emptyList(), isLoading = true)
        settle()

        assertEquals("", afterSwitch)
        assertNull(viewModel.converter.uiState.value?.balanceAt(ConverterSide.Top))
    }

    @Test
    fun onConvertBalance_pairWasTurnedOver_startsAgainFromTheBalanceOfTheCoin() {
        val viewModel = createViewModel()
        setHoldings(holding())
        viewModel.converter.onEvent(ConverterEvent.SwapSides)

        viewModel.tabs.onConvertBalance()
        settle()

        val converter = viewModel.converter.uiState.value?.converter
        assertEquals("coin:a" to "3", converter?.top?.key to converter?.input)
    }

    @Test
    fun converter_coinChanges_startsWithTheNewCoinAndClosesWithoutAPrice() {
        val viewModel = createViewModel()
        assertNotNull(viewModel.converter.uiState.value)

        viewModel.onOpenCoin("b")
        settle()
        assertEquals("coin:b", viewModel.converter.uiState.value?.converter?.top?.key)

        places.cardHandler = { coinCard(it, price = null) }
        viewModel.onOpenCoin("c")
        settle()
        assertNull(viewModel.converter.uiState.value)
    }

    @Test
    fun hideNetwork_balanceArrivedMeanwhile_walletIsNotTouched() {
        val viewModel = createViewModel()
        setHoldings(holding(wallets = listOf(syncedWallet(isEmpty = true))))
        val network = viewModel.state.networks.single()
        assertEquals(NetworkWalletState.CanHide, network.walletState)

        setHoldings(holding(wallets = listOf(syncedWallet(isEmpty = false))))
        viewModel.hideNetwork(network.id)

        verify(exactly = 0) { walletActions.disable(any()) }
    }

    @Test
    fun hideNetwork_onlyWalletOfAMoneroAccount_isNotOfferedAndStays() {
        every { walletActions.canChangeWallets() } returns false
        val viewModel = createViewModel()
        setHoldings(holding(wallets = listOf(syncedWallet(isEmpty = true))))
        val network = viewModel.state.networks.single()

        viewModel.hideNetwork(network.id)

        assertEquals(NetworkWalletState.InWallet, network.walletState)
        verify(exactly = 0) { walletActions.disable(any()) }
    }

    @Test
    fun hideNetwork_emptyWallet_isRemoved() {
        val viewModel = createViewModel()
        setHoldings(holding(wallets = listOf(syncedWallet(isEmpty = true))))

        viewModel.hideNetwork(viewModel.state.networks.single().id)

        verify(exactly = 1) { walletActions.disable(native) }
    }

    @Test
    fun addNetwork_needsAScan_isLeftToTheCoinManager() {
        every { walletActions.needsScan(native) } returns true
        val viewModel = createViewModel()

        assertTrue(viewModel.needsScan(viewModel.state.networks.single().id))
        assertTrue(viewModel.addNetwork(viewModel.state.networks.single().id))

        verify(exactly = 0) { walletActions.enable(any()) }
    }

    @Test
    fun addNetwork_supported_enablesItsToken() {
        val viewModel = createViewModel()

        assertFalse(viewModel.needsScan(viewModel.state.networks.single().id))
        assertFalse(viewModel.addNetwork(viewModel.state.networks.single().id))

        verify(exactly = 1) { walletActions.enable(native) }
    }

    // endregion

    private fun syncedWallet(isEmpty: Boolean) =
        HoldingWallet(nativeWallet, isSynced = true, isEmpty = isEmpty, amount = BigDecimal.ZERO, isHidden = false)
}

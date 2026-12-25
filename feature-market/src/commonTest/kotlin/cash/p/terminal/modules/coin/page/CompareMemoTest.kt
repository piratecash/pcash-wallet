package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.market.chart.SeriesPoint
import cash.p.terminal.network.data.entity.ChartPeriod
import io.horizontalsystems.core.entities.Currency
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class CompareMemoTest {

    private val day = ChartPeriod.DAY
    private val series = listOf("a", "b", "c").associateWith {
        Result.success(LoadedSeries(listOf(SeriesPoint(0, 1.0), SeriesPoint(1, 2.0)), loadedAt = 0))
    }

    private fun pageComparedWith(coinB: String) = CoinPageModel(
        key = CoinPageKey("a", coinB = coinB),
        currency = Currency("USD", "$", 2),
        series = listOf("a", coinB).associate { SeriesKey(it, day) to series.getValue(it) },
    )

    @Test
    fun compare_sameSeriesAgain_reusesTheResult() {
        val memo = CompareMemo()
        val withB = pageComparedWith("b")

        assertSame(memo.compare(withB, "b", day), memo.compare(withB, "b", day))
    }

    @Test
    fun compare_comparisonCoinReplaced_forgetsTheFormerCoin() {
        val memo = CompareMemo()
        val withB = pageComparedWith("b")
        val first = memo.compare(withB, "b", day)

        memo.compare(pageComparedWith("c"), "c", day)

        assertNotSame(first, memo.compare(withB, "b", day))
    }
}

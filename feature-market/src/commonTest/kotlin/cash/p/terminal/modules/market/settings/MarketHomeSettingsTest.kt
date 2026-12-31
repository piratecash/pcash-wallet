package cash.p.terminal.modules.market.settings

import cash.p.terminal.modules.market.SortingField
import cash.p.terminal.modules.market.TimeDuration
import cash.p.terminal.modules.market.favorites.MarketFavoritesMenuService
import cash.p.terminal.modules.market.home.FakeMarketSettingsStore
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.wallet.favorites.MarketFavoritesChangeListener
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketHomeSettingsTest {

    private val store = FakeMarketSettingsStore()
    private val menu = MarketFavoritesMenuService(store, mockk<MarketFavoritesChangeListener>(relaxed = true))

    private fun settings() = MarketHomeSettings(store, menu)

    @Test
    fun values_unknownSavedNames_fallBackToDefaults() {
        store.marketCoinsSorting = "Removed"
        store.marketPeriod = "Forever"
        store.marketMetricsPreset = "Removed"
        store.marketCustomMetrics = listOf("Gone", "Volume7d")
        store.marketPageSize = 7

        val values = settings().values.value

        assertEquals(SortingField.HighestCap, values.coinsSorting)
        assertEquals(ChartPeriod.DAY, values.period)
        assertEquals(MetricsPreset.Classic, values.preset)
        assertEquals(listOf(MarketMetric.Volume7d), values.customMetrics)
        assertEquals(10, values.pageSize)
    }

    @Test
    fun values_customPresetWithoutMetrics_isClassic() {
        store.marketMetricsPreset = "Custom"

        assertEquals(MetricsPreset.Classic, settings().values.value.preset)
    }

    @Test
    fun values_savedMaxPeriodWithChangeSorting_readsAsDay() {
        store.marketPeriod = "MAX"
        store.marketCoinsSorting = "TopGainers"

        assertEquals(ChartPeriod.DAY, settings().values.value.period)
    }

    @Test
    fun values_savedMaxPeriodWithCapSorting_staysMax() {
        store.marketPeriod = "MAX"

        assertEquals(ChartPeriod.MAX, settings().values.value.period)
    }

    @Test
    fun values_noSavedPeriod_followsTheFavouritesPeriodOfTheOldVersion() {
        store.marketFavoritesPeriod = TimeDuration.SevenDay.name

        assertEquals(ChartPeriod.WEEK, settings().values.value.period)
    }

    @Test
    fun reload_storeClearedUnderIt_showsDefaults() {
        store.marketPeriod = "WEEK"
        store.marketPageSize = 50
        val settings = settings()

        store.marketPeriod = null
        store.marketPageSize = 10
        settings.reload()

        assertEquals(MarketListSettings(), settings.values.value)
    }

    @Test
    fun setPeriod_weekAndMonth_arePassedToTheWidgetPeriod() {
        val settings = settings()

        settings.setPeriod(ChartPeriod.WEEK)
        assertEquals(TimeDuration.SevenDay.name, store.marketFavoritesPeriod)
        settings.setPeriod(ChartPeriod.MONTH)
        assertEquals(TimeDuration.ThirtyDay.name, store.marketFavoritesPeriod)
        settings.setPeriod(ChartPeriod.DAY)
        assertEquals(TimeDuration.OneDay.name, store.marketFavoritesPeriod)
    }

    @Test
    fun setPeriod_hourYearAndMax_leaveTheWidgetOnTheLastSuitableOne() {
        val settings = settings()
        settings.setPeriod(ChartPeriod.WEEK)

        listOf(ChartPeriod.HOUR, ChartPeriod.YEAR, ChartPeriod.MAX).forEach(settings::setPeriod)

        assertEquals(TimeDuration.SevenDay.name, store.marketFavoritesPeriod)
        assertEquals(ChartPeriod.MAX.name, store.marketPeriod)
    }

    @Test
    fun setCoinsSorting_changeSortingWhilePeriodIsMax_switchesToDay() {
        val settings = settings()
        settings.setPeriod(ChartPeriod.MAX)

        settings.setCoinsSorting(SortingField.TopLosers)

        assertEquals(ChartPeriod.DAY, settings.values.value.period)
        assertEquals(TimeDuration.OneDay.name, store.marketFavoritesPeriod)
    }

    @Test
    fun setCoinsSorting_priceSortingWhilePeriodIsMax_keepsMax() {
        val settings = settings()
        settings.setPeriod(ChartPeriod.MAX)

        settings.setCoinsSorting(SortingField.HighestPrice)

        assertEquals(ChartPeriod.MAX, settings.values.value.period)
    }

    @Test
    fun apply_draft_isSavedAndPublished() {
        val settings = settings()

        settings.apply(MetricsDraft(pageSize = 50).add(MarketMetric.Volume30d))

        assertEquals(50, settings.values.value.pageSize)
        assertEquals(MetricsPreset.Custom, settings.values.value.preset)
        assertEquals(MetricsPreset.Classic.metrics + MarketMetric.Volume30d, settings.values.value.metrics)
    }

    @Test
    fun maxPeriodAvailable_onlyWithoutMoversAndChangeSorting() {
        assertTrue(maxPeriodAvailable(false, SortingField.HighestCap))
        assertFalse(maxPeriodAvailable(true, SortingField.HighestCap))
        assertFalse(maxPeriodAvailable(false, SortingField.TopGainers))
        assertFalse(maxPeriodAvailable(false, SortingField.TopLosers))
    }
}

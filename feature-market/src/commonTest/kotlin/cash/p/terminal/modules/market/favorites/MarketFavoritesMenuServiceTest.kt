package cash.p.terminal.modules.market.favorites

import cash.p.terminal.modules.market.TimeDuration
import cash.p.terminal.modules.market.SortingField
import cash.p.terminal.wallet.favorites.MarketFavoritesChangeListener
import io.horizontalsystems.core.MarketSettingsStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Test

class MarketFavoritesMenuServiceTest {

    private val settings = mockk<MarketSettingsStore>(relaxed = true)
    private val changeListener = mockk<MarketFavoritesChangeListener>(relaxed = true)
    private val service = MarketFavoritesMenuService(settings, changeListener)

    @Test
    fun sorting_set_writesNameAndNotifiesTheWidgetOnce() {
        service.sorting = SortingField.TopGainers

        verify(exactly = 1) { settings.marketCoinsSorting = "TopGainers" }
        verify(exactly = 1) { changeListener.onFavoritesChanged() }
    }

    @Test
    fun timeDuration_set_writesNameAndNotifiesOnce() {
        service.timeDuration = TimeDuration.ThirtyDay

        verify(exactly = 1) { settings.marketFavoritesPeriod = "ThirtyDay" }
        verify(exactly = 1) { changeListener.onFavoritesChanged() }
    }

    @Test
    fun sorting_storedName_returnsMatchingSorting() {
        every { settings.marketCoinsSorting } returns "LowestCap"

        assertEquals(SortingField.LowestCap, service.sorting)
    }

    @Test
    fun sorting_nullOrUnknownName_returnsHighestCap() {
        every { settings.marketCoinsSorting } returns null
        assertEquals(SortingField.HighestCap, service.sorting)

        every { settings.marketCoinsSorting } returns "Removed"
        assertEquals(SortingField.HighestCap, service.sorting)
    }

    @Test
    fun timeDuration_storedName_returnsMatchingDuration() {
        every { settings.marketFavoritesPeriod } returns "SevenDay"

        assertEquals(TimeDuration.SevenDay, service.timeDuration)
    }

    @Test
    fun timeDuration_nullOrUnknownName_returnsOneDay() {
        every { settings.marketFavoritesPeriod } returns null
        assertEquals(TimeDuration.OneDay, service.timeDuration)

        every { settings.marketFavoritesPeriod } returns "Removed"
        assertEquals(TimeDuration.OneDay, service.timeDuration)
    }
}

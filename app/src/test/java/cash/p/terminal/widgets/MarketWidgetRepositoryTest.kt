package cash.p.terminal.widgets

import cash.p.terminal.modules.market.TimeDuration
import cash.p.terminal.modules.market.SortingField
import cash.p.terminal.modules.market.favorites.MarketFavoritesMenuService
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.FullCoin
import cash.p.terminal.wallet.favorites.MarketFavoritesManager
import cash.p.terminal.wallet.models.MarketInfo
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Single
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.math.BigDecimal

class MarketWidgetRepositoryTest {

    /** `CurrencyValue` takes its formatter from the global Koin. */
    @Before
    fun setUp() {
        startKoin { modules(module { single<IAppNumberFormatter> { mockk(relaxed = true) } }) }
    }

    @After
    fun tearDown() = stopKoin()

    @Test
    fun getMarketItems_watchlist_followsTheSortingOfTheMarketsScreen() = runBlocking {
        val prices = mapOf("cheap" to "1", "unpriced" to null, "dear" to "9")
        val marketKit = mockk<MarketKitWrapper> {
            every { marketInfosSingle(prices.keys.toList(), "USD") } returns
                Single.just(prices.map { (id, price) -> marketInfo(id, price) })
        }
        val favorites = mockk<MarketFavoritesManager> {
            coEvery { getAll() } returns prices.keys.toList()
        }
        val menu = mockk<MarketFavoritesMenuService> {
            every { sorting } returns SortingField.HighestPrice
            every { timeDuration } returns TimeDuration.SevenDay
        }
        val currencyManager = mockk<CurrencyManager> { every { baseCurrency } returns Currency("USD", "$", 2) }
        val repository = MarketWidgetRepository(marketKit, favorites, menu, currencyManager, mockk(relaxed = true))

        val items = repository.getMarketItems(MarketWidgetType.Watchlist)

        assertEquals(listOf("dear", "cheap", "unpriced"), items.map { it.uid })
    }

    private fun marketInfo(id: String, price: String?) = MarketInfo(
        FullCoin(Coin(id, id, id), emptyList()), price?.let(::BigDecimal), null, null, null, null, null, null,
    )
}

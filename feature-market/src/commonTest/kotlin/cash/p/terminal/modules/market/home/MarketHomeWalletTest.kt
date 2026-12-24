package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.modules.market.data.MarketHolding
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.Coin
import io.horizontalsystems.core.entities.Currency
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
class MarketHomeWalletTest : MarketHomeViewModelFixture() {

    private fun holding(uid: String, value: String?, hidden: Boolean = false, price: String? = "1") = MarketHolding(
        coinUid = uid, symbol = uid.uppercase(), name = uid, imageUrl = null, isCustom = false,
        amount = BigDecimal.ONE, price = price?.let(::BigDecimal), value = value?.let(::BigDecimal),
        countedValue = value?.let(::BigDecimal), isPartlyExcluded = false, isHidden = hidden,
    )

    @Test
    fun watchlist_walletOfAFavouriteUnknownToPlaceAppearsLater_showsItsRow() {
        store.launchPage = "Watchlist"
        favoriteIds.value = setOf("mine")
        places.byIdsHandler = { emptyList() }
        every { marketKit.fullCoins(listOf("mine")) } returns emptyList()
        val viewModel = createViewModel()
        assertTrue(viewModel.state.list.rows.isEmpty())

        wallets.value = listOf(mockk<Wallet> { every { coin } returns Coin("mine", "Mine", "MN") })
        settle()

        assertEquals("Mine", viewModel.state.list.rows.single().name)
    }

    @Test
    fun wallet_balancesHiddenOnAnotherTab_oldAmountsAreNotShownOnReturn() {
        holdings.value = MarketHoldings("account", "USD", false, listOf(holding("btc", "250")))
        val viewModel = createViewModel()
        viewModel.onSelectTab(Tab.Wallet)
        settle()
        assertEquals("$250", viewModel.state.walletSummary?.total)
        viewModel.onSelectTab(Tab.Coins)
        settle()

        holdings.value = MarketHoldings("account", "USD", true, listOf(holding("btc", "250", hidden = true)))
        holdingsDelayMs = 1_000
        viewModel.onSelectTab(Tab.Wallet)
        scheduler.runCurrent()

        assertEquals(LoadStatus.Loading, viewModel.state.list.status)
        assertTrue(viewModel.state.list.rows.isEmpty())
        assertNull(viewModel.state.walletSummary)
        settle()
        assertTrue(viewModel.state.list.rows.single().holding?.isHidden == true)
    }

    @Test
    fun wallet_returnWhileTheMarketIsOffline_keepsTheMarketDataOfItsCoins() {
        holdings.value = MarketHoldings("account", "USD", false, listOf(holding("btc", "250")))
        places.byIdsHandler = { ids -> ids.map { marketCoin(it, rank = 7) } }
        val viewModel = createViewModel()
        viewModel.onSelectTab(Tab.Wallet)
        settle()
        viewModel.onSelectTab(Tab.Coins)
        settle()
        places.byIdsHandler = { error("offline") }
        holdingsDelayMs = 1_000

        viewModel.onSelectTab(Tab.Wallet)
        settle()

        assertEquals(7, viewModel.state.list.rows.single().rank)
    }

    @Test
    fun wallet_hiddenCoin_hasNoTextOfItsBalance() {
        holdings.value = MarketHoldings(
            accountId = "account", currencyCode = "USD", isTotalHidden = false,
            items = listOf(holding("eth", "100", hidden = true), holding("btc", "250")),
        )
        val viewModel = createViewModel()

        viewModel.onSelectTab(Tab.Wallet)
        settle()

        val rows = viewModel.state.list.rows
        assertEquals(listOf("btc", "eth"), rows.map { it.id })
        val hidden = rows.single { it.id == "eth" }.holding
        assertTrue(hidden?.isHidden == true)
        assertNull(hidden?.value)
        assertNull(hidden?.amount)
        assertNull(hidden?.share)
        assertEquals("$250", rows.first().holding?.value)
    }

    @Test
    fun wallet_hiddenTotal_hasNoSummaryTotal() {
        holdings.value = MarketHoldings("account", "USD", isTotalHidden = true, items = listOf(holding("btc", "250")))
        val viewModel = createViewModel()

        viewModel.onSelectTab(Tab.Wallet)
        settle()

        assertNull(viewModel.state.walletSummary?.total)
    }

    @Test
    fun wallet_currencySwitchedButPricesAreOld_keepsTheirSymbol() {
        holdings.value = MarketHoldings("account", "USD", false, listOf(holding("btc", "250")))
        val viewModel = createViewModel()
        viewModel.onSelectTab(Tab.Wallet)
        settle()

        baseCurrency = Currency("EUR", "€", 2)
        currencyUpdates.tryEmit(Unit)
        settle()

        assertEquals("$250", viewModel.state.list.rows.single().holding?.value)
        assertEquals("$250", viewModel.state.walletSummary?.total)
    }

    @Test
    fun wallet_coinWithoutRate_isShownAsGapAndSortedLast() {
        holdings.value = MarketHoldings(
            "account", "USD", false, listOf(holding("a", "5", price = "0"), holding("b", "3")),
        )
        val viewModel = createViewModel()

        viewModel.onSelectTab(Tab.Wallet)
        settle()

        assertEquals(listOf("b", "a"), viewModel.rowIds())
        assertEquals(GAP, viewModel.state.list.rows.last().holding?.value)
    }

    @Test
    fun wallet_accountsStillLoading_isLoadingNotEmpty() {
        val viewModel = createViewModel()

        viewModel.onSelectTab(Tab.Wallet)
        settle()

        assertEquals(LoadStatus.Loading, viewModel.state.list.status)
        assertNull(viewModel.state.list.emptyReason)
    }

    @Test
    fun wallet_emptyStates_areTold() {
        val viewModel = createViewModel()
        viewModel.onSelectTab(Tab.Wallet)

        holdings.value = MarketHoldings(null, "USD", false, emptyList())
        settle()
        assertEquals(EmptyReason.NoWalletAccount, viewModel.state.list.emptyReason)

        holdings.value = MarketHoldings("account", "USD", false, emptyList())
        settle()
        assertEquals(EmptyReason.NoWalletCoins, viewModel.state.list.emptyReason)
    }

    @Test
    fun wallet_customToken_isNotClickable() {
        val custom = holding("mine", "1").copy(isCustom = true)
        holdings.value = MarketHoldings("account", "USD", false, listOf(custom, holding("btc", "2")))
        val viewModel = createViewModel()

        viewModel.onSelectTab(Tab.Wallet)
        settle()

        assertFalse(viewModel.state.list.rows.single { it.id == "mine" }.canOpen)
        assertTrue(viewModel.state.list.rows.single { it.id == "btc" }.canOpen)
    }
}

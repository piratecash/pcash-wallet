package cash.p.terminal.modules.balance

import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.BalanceSortType
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.balance.BalanceItem
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.models.CoinPrice
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class BalanceSorterValueTest {

    private val sorter = BalanceSorter()

    @Test
    fun sort_valueSortsByDisplayedTotalBalance() {
        val unconfirmedVisibleBalance = balanceItem(
            uid = "mweb",
            available = BigDecimal.ZERO,
            notRelayed = BigDecimal.TEN,
        )
        val smallerSpendableBalance = balanceItem(
            uid = "public",
            available = BigDecimal("5"),
        )

        val sorted = sorter.sort(
            listOf(smallerSpendableBalance, unconfirmedVisibleBalance),
            BalanceSortType.Value
        )

        assertEquals(listOf("mweb", "public"), sorted.map { it.wallet.coin.uid })
    }

    @Test
    fun sort_manualWithSavedOrder_followsTheSavedOrder() {
        val items = listOf(
            balanceItem("a", BigDecimal("3")),
            balanceItem("b", BigDecimal("2")),
            balanceItem("c", BigDecimal.ONE),
        )

        val sorted = sorter.sort(items, BalanceSortType.Manual, manualOrder = listOf("c", "a", "b"))

        assertEquals(listOf("c", "a", "b"), sorted.map { it.wallet.coin.uid })
    }

    @Test
    fun sort_manualWithNewItems_putsThemAfterSavedOnesByBalance() {
        val items = listOf(
            balanceItem("small-new", BigDecimal.ONE),
            balanceItem("saved", BigDecimal.ONE),
            balanceItem("big-new", BigDecimal.TEN),
        )

        val sorted = sorter.sort(items, BalanceSortType.Manual, manualOrder = listOf("gone", "saved"))

        assertEquals(listOf("saved", "big-new", "small-new"), sorted.map { it.wallet.coin.uid })
    }

    @Test
    fun sort_manualWithoutSavedOrder_matchesValue() {
        val items = listOf(balanceItem("a", BigDecimal.ONE), balanceItem("b", BigDecimal.TEN))

        assertEquals(
            sorter.sort(items, BalanceSortType.Value),
            sorter.sort(items, BalanceSortType.Manual),
        )
    }

    private fun balanceItem(
        uid: String,
        available: BigDecimal,
        notRelayed: BigDecimal = BigDecimal.ZERO,
    ): BalanceItem {
        val coin = Coin(uid = uid, name = uid, code = uid)
        val token = mockk<Token> {
            every { blockchainType } returns BlockchainType.Litecoin
            every { tokenQuery } returns mockk { every { id } returns uid }
        }
        val wallet = mockk<Wallet> {
            every { this@mockk.coin } returns coin
            every { this@mockk.token } returns token
        }

        return BalanceItem(
            wallet = wallet,
            balanceData = BalanceData(
                available = available,
                notRelayed = notRelayed,
            ),
            state = AdapterState.Synced,
            sendAllowed = true,
            coinPrice = CoinPrice(
                coinUid = uid,
                currencyCode = "USD",
                value = BigDecimal.ONE,
                diff1h = null,
                diff24h = null,
                diff7d = null,
                diff30d = null,
                diff1y = null,
                diffAll = null,
                timestamp = 0,
            )
        )
    }
}

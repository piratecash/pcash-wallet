package cash.p.terminal.modules.balance

import cash.p.terminal.core.diffPercentage
import cash.p.terminal.core.order
import cash.p.terminal.wallet.BalanceSortType
import cash.p.terminal.wallet.balance.BalanceItem
import cash.p.terminal.wallet.tokenQueryId
import java.math.BigDecimal

class BalanceSorter {

    fun sort(
        items: Iterable<BalanceItem>,
        sortType: BalanceSortType,
        manualOrder: List<String> = emptyList(),
    ): List<BalanceItem> {
        return when (sortType) {
            BalanceSortType.Value -> sortByBalance(items)
            BalanceSortType.Name -> items.sortedBy { it.wallet.coin.code }
            BalanceSortType.PercentGrowth -> items.sortedByDescending { it.coinPrice?.diffPercentage }
            BalanceSortType.Manual -> items.arrangedBy(manualOrder, { it.wallet.tokenQueryId }, ::sortByBalance)
        }
    }

    private fun sortByBalance(items: Iterable<BalanceItem>): List<BalanceItem> {
        val comparator =
                compareByDescending<BalanceItem> {
                    it.balanceData.total > BigDecimal.ZERO
                }.thenByDescending {
                    (it.balanceFiatTotal ?: BigDecimal.ZERO) > BigDecimal.ZERO
                }.thenByDescending {
                    it.balanceFiatTotal
                }.thenByDescending {
                    it.balanceData.total
                }.thenBy {
                    it.wallet.token.blockchainType.order
                }.thenBy {
                    it.wallet.coin.name
                }

        return items.sortedWith(comparator)
    }
}

/** Items whose id is in [order] come first, in that order; [arrangeRest] orders the others after them. */
internal fun <T> Iterable<T>.arrangedBy(
    order: List<String>,
    idOf: (T) -> String,
    arrangeRest: (List<T>) -> List<T>,
): List<T> {
    val positions = order.withIndex().associate { (index, id) -> id to index }
    val (listed, rest) = partition { idOf(it) in positions }
    return listed.sortedBy { positions[idOf(it)] } + arrangeRest(rest)
}

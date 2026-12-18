package cash.p.terminal.wallet

import cash.p.terminal.resources.Balance_Sort_24hPriceChange
import cash.p.terminal.resources.Balance_Sort_Az
import cash.p.terminal.resources.Balance_Sort_Balance
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.balance_sort_manual
import org.jetbrains.compose.resources.StringResource

sealed class BalanceSortType {
    object Name : BalanceSortType()
    object Value : BalanceSortType()
    object PercentGrowth : BalanceSortType()
    object Manual : BalanceSortType()

    fun getTitleRes(): StringResource = when (this) {
        Value -> Res.string.Balance_Sort_Balance
        Name -> Res.string.Balance_Sort_Az
        PercentGrowth -> Res.string.Balance_Sort_24hPriceChange
        Manual -> Res.string.balance_sort_manual
    }

    fun getAsString(): String = when (this) {
        Value -> "value"
        Name -> "name"
        PercentGrowth -> "percent_growth"
        Manual -> "manual"
    }

    /** Manual order is a Premium feature: without Premium the list falls back to balance order. */
    fun effective(isPremium: Boolean): BalanceSortType = if (this == Manual && !isPremium) Value else this

    companion object {
        fun getTypeFromString(value: String): BalanceSortType = when (value) {
            "value" -> Value
            "percent_growth" -> PercentGrowth
            "manual" -> Manual
            else -> Name
        }
    }
}

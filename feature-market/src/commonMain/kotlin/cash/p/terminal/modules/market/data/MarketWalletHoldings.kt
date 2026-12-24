package cash.p.terminal.modules.market.data

import cash.p.terminal.wallet.Wallet
import java.math.BigDecimal
import kotlinx.coroutines.flow.Flow

/** Balances of the active account grouped by coin. Implemented next to the wallet storage. */
interface MarketWalletHoldings {
    /** Cold: every collector owns its subscription, cancelling it releases the balance service. */
    fun observe(): Flow<MarketHoldings>
}

data class MarketHoldings(
    /** Null without an active account. */
    val accountId: String?,
    val currencyCode: String,
    /** The balance screen hides its total. */
    val isTotalHidden: Boolean,
    /** Every added coin, zero balances included, in the order of the balance screen. */
    val items: List<MarketHolding>,
    /** The accounts or the wallets of the active account are not loaded yet, so [items] is empty for now. */
    val isLoading: Boolean = false,
) {
    val hasAccount get() = accountId != null
}

/** One coin over all its networks; [price] and the values are in the app currency, `null` when there is no rate. */
data class MarketHolding(
    val coinUid: String,
    val symbol: String,
    val name: String,
    val imageUrl: String?,
    /** A token added by the user has no page on p.cash. */
    val isCustom: Boolean,
    val amount: BigDecimal,
    val price: BigDecimal?,
    val value: BigDecimal?,
    /** Part of [value] that the balance screen counts in its total, zero when the whole coin is excluded. */
    val countedValue: BigDecimal?,
    /** At least one network of the coin is excluded from the total. */
    val isPartlyExcluded: Boolean,
    /** At least one wallet of the coin is hidden on the balance screen. */
    val isHidden: Boolean,
    val wallets: List<HoldingWallet> = emptyList(),
)

/** [isEmpty] means something only for a synced one; [amount] is what the balance screen counts for this wallet. */
data class HoldingWallet(
    val wallet: Wallet,
    val isSynced: Boolean,
    val isEmpty: Boolean,
    val amount: BigDecimal,
    val isHidden: Boolean,
)

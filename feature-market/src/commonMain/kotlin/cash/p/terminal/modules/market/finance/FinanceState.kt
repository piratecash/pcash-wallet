package cash.p.terminal.modules.market.finance

import cash.p.terminal.modules.coin.page.ChangeCell
import cash.p.terminal.modules.coin.page.MarketFacts
import cash.p.terminal.modules.market.home.EmptyReason
import cash.p.terminal.modules.market.home.HoldingCell
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.WalletSummary
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.enity.PeriodType
import cash.p.terminal.wallet.StackingType

enum class FinanceTab { Staking, Portfolio, PCash }

data class PortfolioRow(
    val id: String,
    val symbol: String,
    val imageUrl: String?,
    /** `false` for a token added by the user: it has no page. */
    val canOpen: Boolean,
    val holding: HoldingCell,
    /** Null when the balance is hidden. */
    val shareText: String?,
    val change: ChangeCell,
)

data class PortfolioState(
    val isLoading: Boolean,
    val period: ChartPeriod,
    /** Null while there is nothing to sum. */
    val summary: WalletSummary?,
    val rows: List<PortfolioRow>,
    val emptyReason: EmptyReason?,
)

data class EcosystemCoin(
    val id: String,
    val symbol: String,
    val name: String,
    val imageUrl: String?,
    val price: String,
    /** For 24 hours. */
    val change: ChangeCell,
    val facts: MarketFacts,
    /** The coin its price is compared with; null when it is not. */
    val compareWith: String?,
    /** Null for a coin without a staking calculator. */
    val stakingCoin: StackingType?,
)

sealed interface StakingRate {
    data class Percent(val text: String) : StakingRate
    data object Calculating : StakingRate
    data object Unknown : StakingRate

    /** The request failed: shown as unknown, with a retry. */
    data object Failed : StakingRate
}

data class StakingRow(val period: PeriodType, val coin: String, val fiat: String)

data class StakingState(
    val coin: StackingType,
    /** Of the coin page the tab links to. */
    val name: String,
    val input: String,
    val isInvalid: Boolean,
    /** Of [input] in the app currency. */
    val worth: String,
    /** Null when the coin is not in the wallet or has nothing on it. */
    val balance: String?,
    val canInsertBalance: Boolean,
    val rate: StakingRate,
    val currencyCode: String,
    val rows: List<StakingRow>,
    /** Of the calculation; nothing is asked for an empty or a wrong amount. */
    val status: LoadStatus,
    /** The price behind [worth] could not be loaded. */
    val isPriceFailed: Boolean,
) {
    val canRetry get() = status == LoadStatus.Error || rate == StakingRate.Failed || isPriceFailed
}

data class FinanceState(
    val tab: FinanceTab,
    val staking: StakingState,
    val portfolio: PortfolioState,
    val ecosystem: List<EcosystemCoin>,
    /** Of the market data; the balances do not depend on it. */
    val status: LoadStatus,
)

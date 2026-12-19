package cash.p.terminal.modules.emergencytransfer.ui

import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.modules.balance.BalanceViewItemFactory
import cash.p.terminal.modules.emergencytransfer.AssetState
import cash.p.terminal.modules.emergencytransfer.FeeLevel
import cash.p.terminal.modules.emergencytransfer.ManualAction
import cash.p.terminal.modules.emergencytransfer.PlanProgress
import cash.p.terminal.modules.emergencytransfer.PlannedAsset
import cash.p.terminal.modules.emergencytransfer.SkipReason
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.entities.Currency
import java.math.BigDecimal

/** Opens the flow for [sourceAccountId]; with [retry] it sends what is left of an earlier transfer. */
data class EmergencyTransferInput(val sourceAccountId: String, val retry: EmergencyTransferRetry? = null)

/** An earlier transfer: its destination and the addresses its assets were sent to. */
data class EmergencyTransferRetry(
    val transferId: String,
    val destinationAccountId: String,
    val storedAssets: Map<String, EmergencyTransferAsset>,
    val feeLevel: FeeLevel,
)

/** [stepsTotal] is null when the report is opened outside the flow, which then shows no step bar. */
data class EmergencyReportInput(val destinationAccountId: String, val transferId: String, val stepsTotal: Int? = null)

enum class EmergencyTransferStep { Destination, Terms, Confirm, Progress, Report }

/** 1-based position in the step bar: without the terms step the later steps move one up. */
fun EmergencyTransferStep.number(stepsTotal: Int): Int = when (this) {
    EmergencyTransferStep.Destination -> 1
    EmergencyTransferStep.Terms -> 2
    else -> stepsTotal - (EmergencyTransferStep.Report.ordinal - ordinal)
}

data class DestinationItem(val id: String, val name: String, val description: String)

sealed interface AssetStatus {
    /** On the confirm screen: the row names the network. */
    data object Network : AssetStatus
    data object Pending : AssetStatus
    data object Sending : AssetStatus
    data object Sent : AssetStatus
    data object Unacknowledged : AssetStatus
    data object NotSent : AssetStatus
    data object Waiting : AssetStatus
    data object Confirmed : AssetStatus
    data object NotConfirmed : AssetStatus
    data object Replaced : AssetStatus
    data class Skipped(val reason: SkipReason, val detail: String?) : AssetStatus

    /** The fee is being asked for; [retrying] once the network has failed to answer. */
    data class Quoting(val retrying: Boolean) : AssetStatus
}

data class TransferAssetItem(
    val token: Token,
    val amount: BigDecimal?,
    val fiat: BigDecimal?,
    val status: AssetStatus,
    /** The ids a report row's transaction goes by, newest attempt first. */
    val txHashes: List<String> = emptyList(),
)

/** The fee one network takes: tokens and the native coin of a network pay in the same [token]. */
data class FeeLine(val token: Token, val amount: BigDecimal, val fiat: BigDecimal?)

data class FeeSummary(val lines: List<FeeLine> = emptyList()) {
    val totalFiat: BigDecimal? = lines.fiatTotal()
    val networks: Int get() = lines.size
}

/** Null when a paid fee has no price: a sum without it would pass for the whole. */
private fun List<FeeLine>.fiatTotal(): BigDecimal? {
    val paid = filter { it.amount.signum() != 0 }
    if (isEmpty() || paid.any { it.fiat == null }) return null
    return paid.mapNotNull { it.fiat }.fold(BigDecimal.ZERO, BigDecimal::add)
}

/** One line of the "transfer manually" card. */
data class ManualTransferHint(val token: Token, val reason: SkipReason, val detail: String?, val action: ManualAction)

/** Turns plans and stored attempts into rows: prices, balances, fee sums. */
class EmergencyTransferItemFactory(
    private val marketKit: MarketKitWrapper,
    private val currencyManager: CurrencyManager,
    private val adapterManager: IAdapterManager,
    private val balanceViewItemFactory: BalanceViewItemFactory,
) {
    val currency: Currency
        get() = currencyManager.baseCurrency

    fun item(token: Token, amount: BigDecimal?, status: AssetStatus) =
        TransferAssetItem(token, amount, amount?.let { fiat(token, it) }, status)

    /** What is on the wallet now, when its adapter is running; a Stellar account's reserve included. */
    fun balance(wallet: Wallet): BigDecimal? =
        adapterManager.getBalanceAdapterForWallet(wallet)?.balanceData?.let { it.total + it.minimumBalance }

    fun quoting(progress: PlanProgress): List<TransferAssetItem> = progress.quoting.map { (wallet, retrying) ->
        item(wallet.token, balance(wallet), AssetStatus.Quoting(retrying))
    }

    fun planned(assets: List<PlannedAsset>): List<TransferAssetItem> = assets.mapNotNull { asset ->
        val planned = asset.state as? AssetState.Planned ?: return@mapNotNull null
        item(asset.wallet.token, planned.amount, AssetStatus.Network)
    }

    /** A planned asset with a locked part is listed here too, with the locked amount. */
    fun skipped(assets: List<PlannedAsset>): List<TransferAssetItem> = assets.mapNotNull { asset ->
        val token = asset.wallet.token
        when {
            asset.state is AssetState.Skipped -> item(
                token,
                balance(asset.wallet),
                AssetStatus.Skipped(asset.state.reason, asset.skipDetail(asset.state)),
            )

            asset.holdsPart -> item(
                token,
                asset.lockedAmount.takeIf { it.signum() > 0 },
                AssetStatus.Skipped(asset.lockedReason, null),
            )

            else -> null
        }
    }

    /** Only the sync line of [items] is renewed: amounts and prices stay as quoted until the next plan. */
    fun withSyncProgress(items: List<TransferAssetItem>, assets: List<PlannedAsset>): List<TransferAssetItem> {
        val syncing = assets.filter { (it.state as? AssetState.Skipped)?.reason == SkipReason.Syncing }
            .associateBy { it.wallet.token }
        return items.map { item ->
            val asset = syncing[item.token]
            val state = asset?.state as? AssetState.Skipped ?: return@map item
            item.copy(status = AssetStatus.Skipped(state.reason, asset.skipDetail(state)))
        }
    }

    // A syncing wallet shows how far it is, as in the balance list: blocks left, peers, progress.
    private fun PlannedAsset.skipDetail(state: AssetState.Skipped): String? {
        if (state.reason != SkipReason.Syncing) return state.detail
        val adapterState = adapterManager.getBalanceAdapterForWallet(wallet)?.balanceState
        return balanceViewItemFactory.syncingText(adapterState) ?: state.detail
    }

    fun fee(assets: List<PlannedAsset>): FeeSummary = feeSummary(
        assets.mapNotNull { (it.state as? AssetState.Planned)?.let { p -> FeeLine(p.feeToken, p.fee, p.feeFiat) } }
    )

    fun feeSummary(fees: List<FeeLine>): FeeSummary = FeeSummary(
        fees.groupBy { it.token }.map { (token, lines) ->
            FeeLine(
                token = token,
                amount = lines.map { it.amount }.reduce(BigDecimal::add),
                fiat = lines.fiatTotal(),
            )
        }
    )

    private fun fiat(token: Token, amount: BigDecimal): BigDecimal? =
        marketKit.coinPrice(token.coin.uid, currency.code)?.value?.multiply(amount)
}

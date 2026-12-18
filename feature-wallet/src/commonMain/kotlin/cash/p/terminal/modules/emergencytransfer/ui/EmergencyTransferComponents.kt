package cash.p.terminal.modules.emergencytransfer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.iconPlaceholder
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.modules.emergencytransfer.SkipReason
import cash.p.terminal.modules.emergencytransfer.busyWait
import cash.p.terminal.modules.fee.DataFieldFee
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_Confirmation_To
import cash.p.terminal.resources.Send_Sending
import cash.p.terminal.resources.emergency_transfer_networks
import cash.p.terminal.resources.emergency_transfer_reason_address_check_failed
import cash.p.terminal.resources.emergency_transfer_reason_address_unavailable
import cash.p.terminal.resources.emergency_transfer_reason_below_fee
import cash.p.terminal.resources.emergency_transfer_reason_busy
import cash.p.terminal.resources.emergency_transfer_reason_busy_minutes
import cash.p.terminal.resources.emergency_transfer_reason_error
import cash.p.terminal.resources.emergency_transfer_reason_fee_increased
import cash.p.terminal.resources.emergency_transfer_reason_insufficient_funds
import cash.p.terminal.resources.emergency_transfer_reason_interrupted
import cash.p.terminal.resources.emergency_transfer_reason_locked
import cash.p.terminal.resources.emergency_transfer_reason_no_fee_balance
import cash.p.terminal.resources.emergency_transfer_reason_no_response
import cash.p.terminal.resources.emergency_transfer_reason_reserve
import cash.p.terminal.resources.emergency_transfer_reason_not_controlled
import cash.p.terminal.resources.emergency_transfer_reason_not_synced
import cash.p.terminal.resources.emergency_transfer_reason_nothing_left
import cash.p.terminal.resources.emergency_transfer_reason_offline
import cash.p.terminal.resources.emergency_transfer_reason_same_address
import cash.p.terminal.resources.emergency_transfer_reason_stale_sequence
import cash.p.terminal.resources.emergency_transfer_reason_syncing
import cash.p.terminal.resources.emergency_transfer_reason_too_many_coins
import cash.p.terminal.resources.emergency_transfer_reason_unsupported
import cash.p.terminal.resources.emergency_transfer_status_confirmed
import cash.p.terminal.resources.emergency_transfer_status_failed
import cash.p.terminal.resources.emergency_transfer_status_no_response
import cash.p.terminal.resources.emergency_transfer_status_not_sent
import cash.p.terminal.resources.emergency_transfer_status_pending
import cash.p.terminal.resources.emergency_transfer_status_quoting
import cash.p.terminal.resources.emergency_transfer_status_replaced
import cash.p.terminal.resources.emergency_transfer_status_sent
import cash.p.terminal.resources.emergency_transfer_status_unacknowledged
import cash.p.terminal.resources.emergency_transfer_status_waiting
import cash.p.terminal.ui.compose.components.CardsSwapInfo
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.StepProgressBar
import cash.p.terminal.ui_compose.components.TitleAndValueCell
import cash.p.terminal.ui_compose.components.TransferAssetRow
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.alternativeImageUrl
import cash.p.terminal.wallet.badge
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.imageUrl
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.entities.CurrencyValue
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import java.math.BigDecimal
import kotlin.time.Duration

/** A page of the flow: app bar, step bar, scrolling body and the buttons under a shade. */
@Composable
internal fun EmergencyStepScaffold(
    title: String,
    step: EmergencyTransferStep,
    stepsTotal: Int?,
    onBack: () -> Unit,
    buttons: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = { AppBar(title = title, navigationIcon = { HsBackButton(onClick = onBack) }) },
    ) { paddingValues ->
        Column(Modifier.padding(paddingValues).fillMaxSize()) {
            stepsTotal?.let { StepProgressBar(total = it, current = step.number(it)) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                content()
                VSpacer(32.dp)
            }
            ButtonsGroupWithShade {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = buttons,
                )
            }
        }
    }
}

/** A header and a card of asset rows; [recipient] adds the "To" row at the end of the card. */
@Composable
internal fun AssetSection(
    header: String,
    items: List<TransferAssetItem>,
    currency: Currency,
    recipient: String? = null,
    onTransaction: ((TransferAssetItem) -> Unit)? = null,
) {
    if (items.isEmpty()) return
    val toTitle = stringResource(Res.string.Send_Confirmation_To)
    HeaderText(header)
    CellUniversalLawrenceSection(
        buildList<@Composable () -> Unit> {
            items.forEach { item -> add { AssetRow(item, currency, onTransaction) } }
            recipient?.let { name -> add { TitleAndValueCell(title = toTitle, value = name, minHeight = 48.dp) } }
        }
    )
}

@Composable
private fun AssetRow(item: TransferAssetItem, currency: Currency, onTransaction: ((TransferAssetItem) -> Unit)?) {
    val token = item.token
    TransferAssetRow(
        modifier = if (item.txHashes.isNotEmpty() && onTransaction != null) {
            Modifier.clickable { onTransaction(item) }
        } else {
            Modifier
        },
        title = token.coin.code,
        badge = token.badge,
        subtitle = item.status.text(token),
        imageUrl = token.coin.imageUrl,
        alternativeImageUrl = token.coin.alternativeImageUrl,
        imagePlaceholder = token.iconPlaceholder,
        amountFormatted = item.amount?.let { CoinValue(token, it).getFormattedFull() },
        fiatFormatted = item.fiat?.let { CurrencyValue(currency, it).getFormattedFull() },
        subtitleColor = item.status.color(),
        subtitleLoading = item.status == AssetStatus.Sending || item.status == AssetStatus.Quoting(retrying = false),
        borderTop = false,
    )
}

/** The fee card: total in fiat and how many networks it is paid in; [onInfoClick] lists them. */
@Composable
internal fun FeeCard(fee: FeeSummary, currency: Currency, loading: Boolean, onInfoClick: () -> Unit) {
    CardsSwapInfo {
        DataFieldFee(
            primary = fee.totalFiat?.let { CurrencyValue(currency, it).getFormattedFull() } ?: "---",
            secondary = pluralStringResource(Res.plurals.emergency_transfer_networks, fee.networks, fee.networks),
            loading = loading,
            onInfoClick = onInfoClick,
        )
    }
}

/** "USDT (TRC20)": the coin and, for a token, its standard. */
internal fun Token.label(): String = badge?.let { "${coin.code} ($it)" } ?: coin.code

@Composable
private fun AssetStatus.text(token: Token): String = when (this) {
    AssetStatus.Network -> token.blockchain.name
    is AssetStatus.Skipped -> reasonText(reason, detail)
    AssetStatus.Pending -> stringResource(Res.string.emergency_transfer_status_pending)
    AssetStatus.Sending -> stringResource(Res.string.Send_Sending)
    AssetStatus.Sent -> stringResource(Res.string.emergency_transfer_status_sent)
    AssetStatus.Unacknowledged -> stringResource(Res.string.emergency_transfer_status_unacknowledged)
    AssetStatus.NotSent -> stringResource(Res.string.emergency_transfer_status_not_sent)
    AssetStatus.Waiting -> stringResource(Res.string.emergency_transfer_status_waiting)
    AssetStatus.Confirmed -> stringResource(Res.string.emergency_transfer_status_confirmed)
    AssetStatus.NotConfirmed -> stringResource(Res.string.emergency_transfer_status_failed)
    AssetStatus.Replaced -> stringResource(Res.string.emergency_transfer_status_replaced)
    is AssetStatus.Quoting -> stringResource(
        if (retrying) Res.string.emergency_transfer_status_no_response else Res.string.emergency_transfer_status_quoting
    )
}

@Composable
private fun AssetStatus.color(): Color = when (this) {
    AssetStatus.Confirmed -> ComposeAppTheme.colors.statusSuccess
    AssetStatus.Unacknowledged -> ComposeAppTheme.colors.statusWarning
    AssetStatus.NotSent, AssetStatus.NotConfirmed -> ComposeAppTheme.colors.statusError
    else -> ComposeAppTheme.colors.textSecondary
}

/** [detail] is the coin that pays the fee, the wait of a busy network, or how far a wallet has synced. */
@Composable
internal fun reasonText(reason: SkipReason, detail: String?): String {
    val text = REASON_TEXTS.getValue(reason)
    val wait = busyWait(reason, detail)
    return when {
        reason == SkipReason.NotEnoughForFee -> stringResource(text, detail.orEmpty())
        wait != null -> stringResource(Res.string.emergency_transfer_reason_busy_minutes, wait.wholeMinutesUp())
        reason == SkipReason.Syncing && detail != null -> detail
        else -> stringResource(text)
    }
}

internal fun Duration.wholeMinutesUp(): Long = (inWholeSeconds + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE

private const val SECONDS_PER_MINUTE = 60

internal val REASON_TEXTS: Map<SkipReason, StringResource> = mapOf(
    SkipReason.NotEnoughForFee to Res.string.emergency_transfer_reason_no_fee_balance,
    SkipReason.BelowFee to Res.string.emergency_transfer_reason_below_fee,
    SkipReason.Syncing to Res.string.emergency_transfer_reason_syncing,
    SkipReason.NotSynced to Res.string.emergency_transfer_reason_not_synced,
    SkipReason.Unsupported to Res.string.emergency_transfer_reason_unsupported,
    SkipReason.AddressCheckFailed to Res.string.emergency_transfer_reason_address_check_failed,
    SkipReason.Locked to Res.string.emergency_transfer_reason_locked,
    SkipReason.Offline to Res.string.emergency_transfer_reason_offline,
    SkipReason.Error to Res.string.emergency_transfer_reason_error,
    SkipReason.SameAddress to Res.string.emergency_transfer_reason_same_address,
    SkipReason.Interrupted to Res.string.emergency_transfer_reason_interrupted,
    SkipReason.AddressUnavailable to Res.string.emergency_transfer_reason_address_unavailable,
    SkipReason.Busy to Res.string.emergency_transfer_reason_busy,
    SkipReason.DestinationNotControlled to Res.string.emergency_transfer_reason_not_controlled,
    SkipReason.InsufficientFunds to Res.string.emergency_transfer_reason_insufficient_funds,
    SkipReason.StaleSequence to Res.string.emergency_transfer_reason_stale_sequence,
    SkipReason.FeeIncreased to Res.string.emergency_transfer_reason_fee_increased,
    SkipReason.NothingLeft to Res.string.emergency_transfer_reason_nothing_left,
    SkipReason.NoResponse to Res.string.emergency_transfer_reason_no_response,
    SkipReason.NetworkReserve to Res.string.emergency_transfer_reason_reserve,
    SkipReason.TooManyCoins to Res.string.emergency_transfer_reason_too_many_coins,
)

internal object EmergencyPreviewData {
    val currency = Currency("USD", "$", 2)
    private val bsc = Blockchain(BlockchainType.BinanceSmartChain, "BNB Smart Chain", null)
    private val tron = Blockchain(BlockchainType.Tron, "Tron", null)
    private val tether = Coin("tether", "Tether USD", "USDT")
    val usdt = Token(tether, bsc, TokenType.Eip20("0x55d398326f99059ff775485246999027b3197955"), 18)
    val usdtTron = Token(tether, tron, TokenType.Eip20("TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t"), 6)
    val bnb = Token(Coin("binancecoin", "BNB", "BNB"), bsc, TokenType.Native, 18)
    val btc = Token(
        Coin("bitcoin", "Bitcoin", "BTC"),
        Blockchain(BlockchainType.Bitcoin, "Bitcoin", null),
        TokenType.Derived(TokenType.Derivation.Bip84),
        8,
    )

    fun item(token: Token, amount: String, fiat: String, status: AssetStatus) =
        TransferAssetItem(token, BigDecimal(amount), BigDecimal(fiat), status)

    val fee = FeeSummary(
        listOf(
            FeeLine(bnb, BigDecimal("0.00084"), BigDecimal("0.51")),
            FeeLine(btc, BigDecimal("0.0000312"), BigDecimal("2.03")),
        )
    )
}

@Preview
@Composable
private fun AssetSectionPreview() {
    val data = EmergencyPreviewData
    ComposeAppTheme {
        Column(Modifier.padding(vertical = 12.dp)) {
            AssetSection(
                header = "Transfer · 3",
                items = listOf(
                    data.item(data.usdt, "1250", "1250", AssetStatus.Sent),
                    data.item(data.btc, "0.0381", "2480", AssetStatus.Sending),
                    data.item(data.bnb, "0.412", "248", AssetStatus.Pending),
                ),
                currency = data.currency,
                recipient = "Wallet 5",
            )
            VSpacer(12.dp)
            FeeCard(fee = data.fee, currency = data.currency, loading = false, onInfoClick = {})
        }
    }
}

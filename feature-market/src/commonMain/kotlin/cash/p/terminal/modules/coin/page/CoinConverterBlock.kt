package cash.p.terminal.modules.coin.page

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import cash.p.terminal.core.managers.Currencies
import cash.p.terminal.modules.market.converter.ConverterEvent
import cash.p.terminal.modules.market.converter.ConverterSide
import cash.p.terminal.modules.market.converter.ConverterState
import cash.p.terminal.modules.market.converter.ConverterUiState
import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.converter.amountDecimals
import cash.p.terminal.modules.market.converter.toInputText
import cash.p.terminal.modules.market.home.HIDDEN_BALANCE
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.MarketIcon
import cash.p.terminal.modules.market.home.MarketIconButton
import cash.p.terminal.modules.market.home.MarketText
import cash.p.terminal.modules.market.home.textActionClickable
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.coin_converter_error
import cash.p.terminal.resources.coin_converter_from
import cash.p.terminal.resources.coin_converter_invalid
import cash.p.terminal.resources.coin_converter_no_rate
import cash.p.terminal.resources.coin_converter_stale
import cash.p.terminal.resources.coin_converter_title
import cash.p.terminal.resources.coin_converter_to
import cash.p.terminal.resources.coin_flip_currencies
import cash.p.terminal.resources.coin_pair_rate
import cash.p.terminal.resources.coin_unit_price
import cash.p.terminal.resources.ic_market_arrow_down_up
import cash.p.terminal.resources.ic_market_chevron_down
import cash.p.terminal.resources.ic_market_wallet
import cash.p.terminal.ui_compose.components.HSCircularProgressIndicator
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.coinImageUrl
import io.horizontalsystems.core.helpers.currencyName
import org.jetbrains.compose.resources.stringResource
import java.math.RoundingMode

internal val ConverterUnit.symbol: String
    get() = when (this) {
        is ConverterUnit.Coin -> symbol
        is ConverterUnit.Fiat -> code.uppercase()
    }

@Composable
internal fun ConverterPanel(
    ui: ConverterUiState,
    texts: CoinPageTexts,
    actions: CoinPageActions,
) {
    Panel("convert") {
        Spacer(Modifier.height(14.dp))
        MarketText(
            text = stringResource(Res.string.coin_converter_title),
            style = ComposeAppTheme.typography.headline2,
            color = ComposeAppTheme.colors.textPrimary,
            lineHeight = 21,
            modifier = Modifier.padding(horizontal = 3.dp).fillMaxWidth().testTag("subheading"),
        )
        Spacer(Modifier.height(12.dp))
        MoneyBlock(ConverterSide.Top, ui, texts, actions)
        // Above the second block, which is drawn later and would cover the button.
        Box(Modifier.zIndex(1f).fillMaxWidth().height(8.dp), contentAlignment = Alignment.Center) {
            FlipButton(actions)
        }
        MoneyBlock(ConverterSide.Bottom, ui, texts, actions)
        RateLine(ui, texts, actions)
        Spacer(Modifier.height(15.dp))
    }
}

@Composable
private fun FlipButton(actions: CoinPageActions) {
    val colors = ComposeAppTheme.colors
    Box(
        Modifier.requiredSize(46.dp).testTag("flipfx").background(colors.surfacePrimary, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(38.dp).background(colors.brandDefault15, CircleShape))
        MarketIconButton(
            icon = Res.drawable.ic_market_arrow_down_up,
            label = stringResource(Res.string.coin_flip_currencies),
            tint = colors.brandDefault,
            size = 46.dp, iconSize = 21.dp,
            onClick = { actions.onConverterEvent(ConverterEvent.SwapSides) },
        )
    }
}

@Composable
private fun MoneyBlock(
    side: ConverterSide,
    ui: ConverterUiState,
    texts: CoinPageTexts,
    actions: CoinPageActions,
) {
    val state = ui.converter
    val unit = state.unitAt(side)
    Column(
        Modifier.fillMaxWidth().height(120.dp).testTag("money").clip(RoundedCornerShape(12.dp))
            .background(ComposeAppTheme.colors.backgroundBase).padding(horizontal = 12.dp),
    ) {
        val isHidden = ui.isBalanceHidden(side)
        val balance = ui.balanceAt(side)?.takeIf { it.signum() > 0 }?.let { texts.amountText(it, unit) }
        MoneyHead(side, unit, if (isHidden) HIDDEN_BALANCE else balance, isHidden, actions)
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            AmountField(side, state, texts, actions, Modifier.weight(1f))
            Spacer(Modifier.width(6.dp))
            UnitButton(side, state, actions)
        }
        MarketText(
            text = ui.hint(side, texts),
            style = ComposeAppTheme.typography.caption,
            color = if (state.isInputInvalid && state.activeSide == side) {
                ComposeAppTheme.colors.statusError
            } else {
                ComposeAppTheme.colors.textSecondary
            },
            lineHeight = 18,
            modifier = Modifier.fillMaxWidth().testTag("hint:${side.ordinal}"),
        )
    }
}

@Composable
private fun MoneyHead(
    side: ConverterSide,
    unit: ConverterUnit,
    balance: String?,
    isHidden: Boolean,
    actions: CoinPageActions,
) {
    val isTop = side == ConverterSide.Top
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        MarketText(
            text = stringResource(if (isTop) Res.string.coin_converter_from else Res.string.coin_converter_to),
            style = ComposeAppTheme.typography.subhead2,
            color = ComposeAppTheme.colors.textSecondary,
            lineHeight = 17,
            modifier = Modifier.testTag("moneyLabel"),
        )
        Spacer(Modifier.weight(1f))
        if (balance != null) {
            BalanceButton(
                text = "$balance ${unit.symbol}",
                enabled = !isHidden,
                onClick = { actions.onInsertBalance(side) },
                modifier = Modifier.testTag("fillfx:${side.ordinal}").height(44.dp),
                textModifier = Modifier.testTag("fillText:${side.ordinal}"),
            )
        }
    }
}

/** The wallet balance that a tap puts into the amount field. */
@Composable
internal fun BalanceButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    textModifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MarketIcon(Res.drawable.ic_market_wallet, ComposeAppTheme.colors.brandDefault, 15.dp)
        MarketText(
            text = text,
            style = ComposeAppTheme.typography.subhead2,
            color = ComposeAppTheme.colors.brandDefault,
            lineHeight = 17,
            modifier = textModifier,
        )
    }
}

@Composable
private fun AmountField(
    side: ConverterSide,
    state: ConverterState,
    texts: CoinPageTexts,
    actions: CoinPageActions,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val text = state.amountAt(side, texts, isEditing = isFocused)
    AmountTextField(
        text = text,
        isInvalid = state.isInputInvalid && state.activeSide == side,
        onValueChange = { actions.onConverterEvent(ConverterEvent.Input(side, it)) },
        modifier = modifier.testTag("amount:${side.ordinal}").onFocusChanged { isFocused = it.isFocused },
    )
}

/** A decimal amount in large type; [onValueChange] gets only a changed text. */
@Composable
internal fun AmountTextField(
    text: String,
    isInvalid: Boolean,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BasicTextField(
        value = text,
        onValueChange = { if (it != text) onValueChange(it) },
        modifier = modifier,
        textStyle = amountStyle(text).copy(
            color = if (isInvalid) ComposeAppTheme.colors.statusError else ComposeAppTheme.colors.textPrimary,
        ),
        singleLine = true,
        cursorBrush = SolidColor(ComposeAppTheme.colors.brandDefault),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        decorationBox = { field ->
            Box(Modifier.height(44.dp), contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) {
                    MarketText("0", ComposeAppTheme.typography.title3, ComposeAppTheme.colors.textSecondary, 32)
                }
                field()
            }
        },
    )
}

/** While it is edited the counted amount is plain: thousands separators of some languages would be read as a point. */
private fun ConverterState.amountAt(side: ConverterSide, texts: CoinPageTexts, isEditing: Boolean): String {
    if (activeSide == side) return input
    val amount = output ?: return ""
    val unit = unitAt(side)
    return if (isEditing) {
        amount.setScale(amount.amountDecimals(unit), RoundingMode.HALF_UP).toInputText()
    } else {
        texts.amountText(amount, unit)
    }
}

private const val LONG_AMOUNT = 12

@Composable
private fun amountStyle(text: String) = with(ComposeAppTheme.typography) {
    if (text.length > LONG_AMOUNT) headline2 else title3
}

@Composable
private fun UnitButton(side: ConverterSide, state: ConverterState, actions: CoinPageActions) {
    val unit = state.unitAt(side)
    val isEnabled = state.canSelectUnit(side)
    Row(
        modifier = Modifier.testTag("pickfx:${side.ordinal}").widthIn(min = 100.dp).height(44.dp)
            .clip(RoundedCornerShape(22.dp)).background(ComposeAppTheme.colors.surfacePrimary)
            .clickable(enabled = isEnabled) { actions.onPickConverterUnit(side) }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        UnitToken(unit)
        MarketText(
            text = unit.symbol,
            style = ComposeAppTheme.typography.headline2,
            color = ComposeAppTheme.colors.textPrimary,
            lineHeight = 20,
        )
        MarketIcon(Res.drawable.ic_market_chevron_down, ComposeAppTheme.colors.brandDefault, 16.dp)
    }
}

@Composable
internal fun UnitToken(unit: ConverterUnit, size: Int = 26) = when (unit) {
    is ConverterUnit.Coin -> CoinAvatar(coinImageUrl(unit.id), size)
    is ConverterUnit.Fiat -> Box(
        Modifier.size(size.dp).background(ComposeAppTheme.colors.borderDivider, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        MarketText(unit.sign(), ComposeAppTheme.typography.headline2, ComposeAppTheme.colors.textPrimary, 20)
    }
}

private fun ConverterUnit.Fiat.sign() =
    Currencies.all.firstOrNull { it.code.equals(code, ignoreCase = true) }?.symbol
        ?: EXTRA_SIGNS[code.uppercase()]
        ?: symbol.take(1)

/** Currencies of the converter that the app itself cannot be switched to. */
private val EXTRA_SIGNS = mapOf("UAH" to "₴", "PLN" to "zł")

@Composable
private fun RateLine(ui: ConverterUiState, texts: CoinPageTexts, actions: CoinPageActions) {
    val state = ui.converter
    Column(Modifier.fillMaxWidth().padding(top = 15.dp, start = 3.dp).testTag("rate")) {
        when {
            ui.status == LoadStatus.Error && state.quote == null -> Row(
                modifier = Modifier.height(18.dp).textActionClickable(onClick = actions.onRefreshConverter),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MarketText(
                    stringResource(Res.string.coin_converter_error), ComposeAppTheme.typography.subhead2,
                    ComposeAppTheme.colors.statusError, 18,
                )
                RetryText()
            }

            state.quote == null -> Box(Modifier.height(18.dp)) { HSCircularProgressIndicator(Modifier.size(16.dp)) }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RateText(state, texts, Modifier.weight(1f, fill = false))
                if (ui.canRetry) RetryText(Modifier.textActionClickable(onClick = actions.onRefreshConverter))
            }
        }
    }
}

@Composable
private fun RetryText(modifier: Modifier = Modifier) = MarketText(
    stringResource(Res.string.Button_Retry), ComposeAppTheme.typography.subhead1,
    ComposeAppTheme.colors.brandDefault, 18, modifier.testTag("retryfx"),
)

@Composable
private fun RateText(state: ConverterState, texts: CoinPageTexts, modifier: Modifier = Modifier) = Column(modifier) {
    MarketText(
        text = state.unitRate?.let {
            val rate = texts.amountText(it, state.bottom)
            stringResource(Res.string.coin_pair_rate, state.top.symbol, rate, state.bottom.symbol)
        } ?: stringResource(Res.string.coin_converter_no_rate, state.unitWithoutRate().symbol),
        style = ComposeAppTheme.typography.subhead1,
        color = ComposeAppTheme.colors.textPrimary,
        lineHeight = 18,
        modifier = Modifier.testTag("rateText"),
    )
    val quote = state.quote
    if (state.isRateStale && quote != null) {
        MarketText(
            text = stringResource(
                Res.string.coin_converter_stale, chartTimeText(ChartPeriod.DAY, quote.updatedAt / MILLIS),
            ),
            style = ComposeAppTheme.typography.caption,
            color = ComposeAppTheme.colors.textSecondary,
            lineHeight = 16,
            modifier = Modifier.testTag("staleRate"),
        )
    }
}

private fun ConverterState.unitWithoutRate() = if (hasNoRate(ConverterSide.Top)) top else bottom

private const val MILLIS = 1000L

@Composable
private fun ConverterUiState.hint(side: ConverterSide, texts: CoinPageTexts): String {
    val unit = converter.unitAt(side)
    val price = converter.quote?.basePrices?.get(unit.key)
    return when {
        converter.isInputInvalid && converter.activeSide == side -> stringResource(Res.string.coin_converter_invalid)
        converter.hasNoRate(side) -> stringResource(Res.string.coin_converter_no_rate, unit.symbol)
        unit.key == base.key -> currencyName(unit.symbol).orEmpty()
        price != null -> stringResource(Res.string.coin_unit_price, unit.symbol, texts.priceText(price))
        else -> ""
    }
}

@Preview
@Composable
private fun ConverterPanelPreview() {
    ComposeAppTheme {
        ConverterPanel(CoinPageSamples.converter, CoinPageSamples.texts, CoinPageActions())
    }
}

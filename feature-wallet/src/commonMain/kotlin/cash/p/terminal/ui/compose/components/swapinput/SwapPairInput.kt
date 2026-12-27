package cash.p.terminal.ui.compose.components.swapinput

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.amount.SatsVisualTransformation
import cash.p.terminal.modules.amount.previewSatsTransformation
import cash.p.terminal.modules.multiswap.FixedRateOffer
import cash.p.terminal.modules.multiswap.FixedRateRowState
import cash.p.terminal.modules.multiswap.PriceImpactLevel
import cash.p.terminal.modules.multiswap.SwapInputMode
import cash.p.terminal.modules.multiswap.getPriceImpactColor
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_Button_Max
import cash.p.terminal.resources.Swap_FiatPriceImpact
import cash.p.terminal.resources.Swap_TokenSelectorTitle
import cash.p.terminal.resources.ic_arrow_big_down_20
import cash.p.terminal.resources.ic_arrow_down_up_20
import cash.p.terminal.resources.ic_circle_x_20
import cash.p.terminal.resources.ic_info_20
import cash.p.terminal.resources.swap_amount_field_description
import cash.p.terminal.resources.swap_clear_amounts
import cash.p.terminal.resources.swap_fixed_rate
import cash.p.terminal.resources.swap_fixed_rate_info
import cash.p.terminal.resources.swap_fixed_rate_unavailable_amount
import cash.p.terminal.resources.swap_fixed_rate_unavailable_pair
import cash.p.terminal.resources.swap_fixed_rate_unavailable_provider
import cash.p.terminal.resources.swap_switch_pair
import cash.p.terminal.resources.swap_through
import cash.p.terminal.ui.compose.components.CoinImage
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsSwitch
import cash.p.terminal.ui_compose.components.InfoBottomSheet
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ColoredTextStyle
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import java.math.BigDecimal

enum class PairSide { Top, Bottom }

data class PairInputSide(
    val label: String,
    val token: Token?,
    val coinText: String,
    val fiatText: String,
    val fiatSymbol: String,
    /** Currency code: the spoken unit of the fiat field. */
    val fiatCode: String,
    val fiatEditable: Boolean,
    val priceText: String?,
    val badge: String?,
    val coinError: Boolean,
    val fiatError: Boolean,
    val blockError: Boolean,
    val pending: Boolean,
    val unavailable: Boolean = false,
    val fiatPriceImpact: BigDecimal? = null,
    val fiatPriceImpactLevel: PriceImpactLevel? = null,
    /** Set when [coinText] is in sats. */
    val sats: SatsVisualTransformation? = null,
) {
    val shownCoinText: String
        get() = sats?.filter(AnnotatedString(coinText))?.text?.text ?: coinText
}

data class SwapPairInputCallbacks(
    val onText: (PairSide, SwapInputMode, String) -> Unit,
    val onSelectToken: (PairSide) -> Unit,
    val onFocusChange: (PairSide, SwapInputMode, Boolean) -> Unit,
    val onSwitch: () -> Unit,
    val onMax: () -> Unit,
    val onClear: () -> Unit,
)

@Composable
fun SwapPairInput(
    top: PairInputSide,
    bottom: PairInputSide,
    maxEnabled: Boolean,
    clearVisible: Boolean,
    intermediateToken: Token?,
    callbacks: SwapPairInputCallbacks,
    modifier: Modifier = Modifier,
    topFocusRequester: FocusRequester = remember { FocusRequester() },
    bottomFooter: @Composable () -> Unit = {},
) {
    Layout(
        content = {
            PairBlock(
                side = PairSide.Top,
                model = top,
                callbacks = callbacks,
                focusRequester = topFocusRequester,
                bottomPadding = TOP_BLOCK_BOTTOM_PADDING,
                headerAction = { MaxButton(enabled = maxEnabled, onClick = callbacks.onMax) },
            )
            PairBlock(
                side = PairSide.Bottom,
                model = bottom,
                callbacks = callbacks,
                focusRequester = remember { FocusRequester() },
                bottomPadding = 12.dp,
                footer = bottomFooter,
                headerAction = {
                    if (clearVisible) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_circle_x_20),
                            contentDescription = stringResource(Res.string.swap_clear_amounts),
                            tint = ComposeAppTheme.colors.brandDefault,
                            modifier = Modifier
                                .testTag(CLEAR_TEST_TAG)
                                .size(20.dp)
                                .clickable(role = Role.Button, onClick = callbacks.onClear),
                        )
                    }
                },
            )
            SwitchButton(intermediateToken = intermediateToken, onClick = callbacks.onSwitch)
        },
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(ComposeAppTheme.colors.surfacePrimary)
            .padding(12.dp),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val gap = BLOCK_GAP.roundToPx()
        val topBlock = measurables[0].measure(Constraints.fixedWidth(width))
        val bottomBlock = measurables[1].measure(Constraints.fixedWidth(width))
        val switch = measurables[2].measure(Constraints(maxWidth = width))
        layout(width, topBlock.height + gap + bottomBlock.height) {
            topBlock.place(0, 0)
            bottomBlock.place(0, topBlock.height + gap)
            // The switch is centred on the seam between the blocks, not on the card
            switch.place((width - switch.width) / 2, topBlock.height + gap / 2 - switch.height / 2)
        }
    }
}

@Composable
private fun MaxButton(enabled: Boolean, onClick: () -> Unit) {
    Text(
        text = stringResource(Res.string.Send_Button_Max),
        style = ComposeAppTheme.typography.captionSB,
        color = if (enabled) ComposeAppTheme.colors.brandDefault else ComposeAppTheme.colors.textDisabled,
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    )
}

const val CLEAR_TEST_TAG = "swapPairClear"

private val BLOCK_GAP = 8.dp
// Room for the switch on the seam, at least 8 dp below the fiat amount
private val TOP_BLOCK_BOTTOM_PADDING = 20.dp
private val GRID_GAP = 8.dp

// The coin button grows with its badge but always leaves room for a readable fiat amount
private val MIN_AMOUNT_SLOT = 96.dp

@Composable
private fun PairBlock(
    side: PairSide,
    model: PairInputSide,
    callbacks: SwapPairInputCallbacks,
    focusRequester: FocusRequester,
    bottomPadding: Dp,
    headerAction: @Composable () -> Unit,
    footer: @Composable () -> Unit = {},
) {
    val shape = RoundedCornerShape(16.dp)
    var focusedMode by remember { mutableStateOf<SwapInputMode?>(null) }
    val borderColor = when {
        model.blockError -> ComposeAppTheme.colors.statusError
        focusedMode != null -> ComposeAppTheme.colors.brandDefault
        else -> null
    }
    val fieldCallbacks = { mode: SwapInputMode ->
        FieldCallbacks(
            onText = { callbacks.onText(side, mode, it) },
            onFocusChange = { focused ->
                focusedMode = if (focused) mode else focusedMode.takeUnless { it == mode }
                callbacks.onFocusChange(side, mode, focused)
            },
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(ComposeAppTheme.colors.backgroundBase)
            .then(if (borderColor != null) Modifier.border(1.dp, borderColor, shape) else Modifier)
            .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = bottomPadding)
    ) {
        Row(modifier = Modifier.height(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = model.label,
                style = ComposeAppTheme.typography.caption,
                color = ComposeAppTheme.colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            headerAction()
        }
        VSpacer(height = 8.dp)
        AmountGrid(
            coinText = model.shownCoinText,
            coinStyles = model.coinStyles(),
            coinField = { style ->
                CoinField(model, style, fieldCallbacks(SwapInputMode.Token), Modifier.focusRequester(focusRequester))
            },
            button = { CoinButton(model.token, model.badge) { callbacks.onSelectToken(side) } },
            fiatField = { FiatField(model, focusedMode == SwapInputMode.Fiat, fieldCallbacks(SwapInputMode.Fiat)) },
            price = { model.priceText?.let { PriceLabel(it) } },
        )
        footer()
    }
}

@Composable
fun FixedRateRow(
    state: FixedRateRowState,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var infoOpened by remember { mutableStateOf(false) }
    val titleColor = if (state.switchEnabled) {
        ComposeAppTheme.colors.textPrimary
    } else {
        ComposeAppTheme.colors.textDisabled
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .topDivider(ComposeAppTheme.colors.borderDivider)
            .padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.swap_fixed_rate),
                    style = ComposeAppTheme.typography.body,
                    color = titleColor,
                    modifier = Modifier.weight(1f, fill = false),
                )
                HSpacer(width = 8.dp)
                Icon(
                    painter = painterResource(Res.drawable.ic_info_20),
                    contentDescription = stringResource(Res.string.swap_fixed_rate),
                    tint = if (state.switchEnabled) ComposeAppTheme.colors.iconSecondary else titleColor,
                    modifier = Modifier.size(20.dp).clickable(role = Role.Button) { infoOpened = true },
                )
            }
            state.caption()?.let {
                Text(text = it, style = ComposeAppTheme.typography.subhead2, color = titleColor)
            }
        }
        HSpacer(width = 12.dp)
        HsSwitch(checked = state.checked, onCheckedChange = onCheckedChange, enabled = state.switchEnabled)
    }
    if (infoOpened) {
        InfoBottomSheet(
            title = stringResource(Res.string.swap_fixed_rate),
            text = stringResource(Res.string.swap_fixed_rate_info),
            onDismiss = { infoOpened = false },
        )
    }
}

private fun Modifier.topDivider(color: Color) = drawBehind {
    drawLine(color, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
}

/** Why the rate cannot be fixed; nothing while it is still being checked. */
@Composable
private fun FixedRateRowState.caption(): String? = if (checked) {
    null
} else {
    when (offer) {
        is FixedRateOffer.NotInProvider ->
            stringResource(Res.string.swap_fixed_rate_unavailable_provider, offer.title)
        FixedRateOffer.NotForPair -> stringResource(Res.string.swap_fixed_rate_unavailable_pair)
        FixedRateOffer.NotForAmount -> stringResource(Res.string.swap_fixed_rate_unavailable_amount)
        FixedRateOffer.None, FixedRateOffer.Checking, is FixedRateOffer.Available -> null
    }
}

private class FieldCallbacks(val onText: (String) -> Unit, val onFocusChange: (Boolean) -> Unit)

private enum class GridSlot { Coin, Button, Fiat, Price }

private class GridItems(val coin: Placeable, val button: Placeable, val fiat: Placeable, val price: Placeable?)

/** A cut "sats" would leave a bare number next to the BTC button, so that text may shrink further. */
@Composable
private fun PairInputSide.coinStyles(): List<TextStyle> = with(ComposeAppTheme.typography) {
    if (sats == null) listOf(headline1, headline2) else listOf(headline1, headline2, subhead1, captionSB)
}

/**
 * Coin field | coin button over fiat field | price. A coin amount takes the first of [coinStyles] it fits in,
 * or scrolls inside its field in the last one. Slots keep fixed ids, so the focused field and its caret survive a style change.
 */
@Composable
private fun AmountGrid(
    coinText: String,
    coinStyles: List<TextStyle>,
    coinField: @Composable (TextStyle) -> Unit,
    button: @Composable () -> Unit,
    fiatField: @Composable () -> Unit,
    price: @Composable () -> Unit,
) {
    val measurer = rememberTextMeasurer()
    SubcomposeLayout(modifier = Modifier.fillMaxWidth()) { constraints ->
        val width = constraints.maxWidth
        val buttonItem = subcompose(GridSlot.Button, button).single()
            .measure(Constraints(maxWidth = (width - MIN_AMOUNT_SLOT.roundToPx()).coerceAtLeast(0)))
        val slot = (width - buttonItem.width - GRID_GAP.roundToPx()).coerceAtLeast(0)
        val coinStyle = coinStyles.firstOrNull {
            measurer.measure(coinText, it, softWrap = false, maxLines = 1).size.width <= slot
        } ?: coinStyles.last()
        val items = GridItems(
            coin = subcompose(GridSlot.Coin) { coinField(coinStyle) }.single()
                .measure(Constraints.fixedWidth(slot)),
            button = buttonItem,
            fiat = subcompose(GridSlot.Fiat, fiatField).single().measure(Constraints.fixedWidth(slot)),
            price = subcompose(GridSlot.Price, price).firstOrNull()?.measure(Constraints(maxWidth = buttonItem.width)),
        )
        layout(width, items.height()) { placeItems(items, width) }
    }
}

private fun GridItems.height() = maxOf(coin.height, button.height) + maxOf(fiat.height, price?.height ?: 0)

private fun Placeable.PlacementScope.placeItems(items: GridItems, width: Int) = with(items) {
    val firstRow = maxOf(coin.height, button.height)
    val secondRow = maxOf(fiat.height, price?.height ?: 0)
    placeCentered(coin, 0, 0, firstRow)
    placeCentered(button, width - button.width, 0, firstRow)
    placeCentered(fiat, 0, firstRow, secondRow)
    price?.let { placeCentered(it, priceX(width, it), firstRow, secondRow) }
}

private fun Placeable.PlacementScope.placeCentered(item: Placeable, x: Int, top: Int, rowHeight: Int) =
    item.placeRelative(x, top + (rowHeight - item.height) / 2)

private fun GridItems.priceX(width: Int, price: Placeable) = width - button.width + (button.width - price.width) / 2

@Composable
private fun CoinField(
    model: PairInputSide,
    style: TextStyle,
    callbacks: FieldCallbacks,
    modifier: Modifier = Modifier,
) {
    val unit = model.sats?.unitCode ?: model.token?.coin?.code
    AmountTextField(
        text = model.coinText,
        placeholder = model.placeholder(zero = model.sats?.placeholder ?: "0"),
        textStyle = ColoredTextStyle(
            color = if (model.coinError) ComposeAppTheme.colors.statusError else ComposeAppTheme.colors.textPrimary,
            textStyle = style,
        ),
        enabled = true,
        description = if (unit == null) {
            model.label
        } else {
            stringResource(Res.string.swap_amount_field_description, model.label, unit)
        },
        minHeight = COIN_FIELD_HEIGHT,
        callbacks = callbacks,
        modifier = modifier,
        visualTransformation = model.sats ?: VisualTransformation.None,
    )
}

@Composable
private fun FiatField(model: PairInputSide, focused: Boolean, callbacks: FieldCallbacks) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = model.fiatSymbol,
            style = ComposeAppTheme.typography.body,
            color = if (focused) ComposeAppTheme.colors.brandDefault else ComposeAppTheme.colors.textSecondary,
        )
        HSpacer(width = 4.dp)
        val textStyle = ColoredTextStyle(
            color = with(ComposeAppTheme.colors) { if (model.fiatError) statusError else textSecondary },
            textStyle = ComposeAppTheme.typography.body,
        )
        AmountTextField(
            text = model.fiatText,
            // A coin without a price has an unknown value, not a zero one
            placeholder = if (model.token != null && !model.fiatEditable) "—" else model.placeholder(),
            textStyle = textStyle,
            enabled = model.fiatEditable,
            description = stringResource(Res.string.swap_amount_field_description, model.label, model.fiatCode),
            minHeight = FIAT_FIELD_HEIGHT,
            callbacks = callbacks,
            // A text field is ~10 chars wide by default: sized to the amount, the percent follows it.
            // On a narrow slot the amount keeps its width and the percent shrinks instead.
            modifier = if (model.fiatPriceImpact == null) {
                Modifier.weight(1f)
            } else {
                Modifier.width(textWidth(model.fiatText, textStyle) + CURSOR_WIDTH)
            },
        )
        model.fiatPriceImpact?.let { impact ->
            HSpacer(width = 4.dp)
            Text(
                text = stringResource(Res.string.Swap_FiatPriceImpact, impact.toPlainString()),
                style = ComposeAppTheme.typography.body,
                color = getPriceImpactColor(model.fiatPriceImpactLevel),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

@Composable
private fun textWidth(text: String, style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    return with(LocalDensity.current) { measurer.measure(text, style, maxLines = 1).size.width.toDp() }
}

private val CURSOR_WIDTH = 2.dp
private val COIN_FIELD_HEIGHT = 40.dp
private val FIAT_FIELD_HEIGHT = 34.dp

private fun PairInputSide.placeholder(zero: String = "0") = if (pending) "…" else if (unavailable) "—" else zero

/** Keeps the caret and selection while the shown text is unchanged; only a text change is reported. */
@Composable
private fun AmountTextField(
    text: String,
    placeholder: String,
    textStyle: TextStyle,
    enabled: Boolean,
    description: String,
    minHeight: Dp,
    callbacks: FieldCallbacks,
    modifier: Modifier = Modifier,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    var value by remember { mutableStateOf(TextFieldValue(text = text)) }
    if (value.text != text) {
        value = TextFieldValue(text = text, selection = TextRange(text.length))
    }
    var cursorToEndOnFocus by remember { mutableStateOf(false) }
    BasicTextField(
        modifier = modifier
            .semantics { contentDescription = description }
            .onFocusChanged {
                callbacks.onFocusChange(it.isFocused)
                cursorToEndOnFocus = it.isFocused
                if (!it.isFocused) value = value.copy(selection = TextRange.Zero)
            },
        value = value,
        enabled = enabled,
        onValueChange = { newValue ->
            // A caret move or selection must not make this field the source of the amount
            val textChanged = newValue.text != value.text
            value = if (cursorToEndOnFocus) {
                cursorToEndOnFocus = false
                newValue.copy(selection = TextRange(newValue.text.length))
            } else {
                newValue
            }
            if (textChanged) callbacks.onText(newValue.text)
        },
        textStyle = textStyle,
        visualTransformation = visualTransformation,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        cursorBrush = SolidColor(ComposeAppTheme.colors.brandDefault),
        decorationBox = { innerTextField ->
            Box(modifier = Modifier.defaultMinSize(minHeight = minHeight), contentAlignment = Alignment.CenterStart) {
                if (value.text.isEmpty()) {
                    Text(text = placeholder, style = textStyle, color = ComposeAppTheme.colors.textSecondary)
                }
                innerTextField()
            }
        },
    )
}

@Composable
private fun CoinButton(token: Token?, badge: String?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 44.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(ComposeAppTheme.colors.surfacePrimary)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = if (token != null) 8.dp else 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (token != null) {
            CoinImage(token = token, modifier = Modifier.size(24.dp))
            HSpacer(width = 8.dp)
        }
        Column(modifier = Modifier.weight(1f, fill = false)) {
            Text(
                text = token?.coin?.code ?: stringResource(Res.string.Swap_TokenSelectorTitle),
                style = ComposeAppTheme.typography.headline2,
                color = if (token != null) ComposeAppTheme.colors.textPrimary else ComposeAppTheme.colors.brandDefault,
                maxLines = 1,
            )
            if (token != null && badge != null) {
                Text(
                    text = badge,
                    style = ComposeAppTheme.typography.caption,
                    color = ComposeAppTheme.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HSpacer(width = 4.dp)
        Icon(
            painter = painterResource(Res.drawable.ic_arrow_big_down_20),
            contentDescription = null,
            tint = ComposeAppTheme.colors.brandDefault,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun PriceLabel(text: String) {
    Text(
        text = text,
        style = ComposeAppTheme.typography.subhead2,
        color = ComposeAppTheme.colors.textSecondary,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun SwitchButton(intermediateToken: Token?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    val description = stringResource(Res.string.swap_switch_pair)
    Row(
        modifier = Modifier
            .height(44.dp)
            .defaultMinSize(minWidth = 44.dp)
            .clip(shape)
            .background(ComposeAppTheme.colors.brandDefault15.compositeOver(ComposeAppTheme.colors.surfacePrimary))
            .border(4.dp, ComposeAppTheme.colors.surfacePrimary, shape)
            .clickable(
                onClick = onClick,
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = 24.dp, color = ComposeAppTheme.colors.textPrimary),
            )
            .semantics { contentDescription = description }
            .animateContentSize(animationSpec = tween(300))
            .padding(horizontal = if (intermediateToken != null) 12.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_arrow_down_up_20),
            contentDescription = null,
            tint = ComposeAppTheme.colors.brandDefault,
            modifier = Modifier.size(20.dp),
        )
        if (intermediateToken != null) {
            HSpacer(width = 8.dp)
            Text(
                text = stringResource(Res.string.swap_through),
                style = ComposeAppTheme.typography.caption,
                color = ComposeAppTheme.colors.textSecondary,
            )
            HSpacer(width = 8.dp)
            CoinImage(token = intermediateToken, modifier = Modifier.size(24.dp))
        }
    }
}

private object PreviewSides {
    private fun token(uid: String, name: String, code: String, type: BlockchainType, network: String) = Token(
        coin = Coin(uid = uid, name = name, code = code),
        blockchain = Blockchain(type, network, null),
        type = TokenType.Native,
        decimals = 8,
    )

    val top = PairInputSide(
        label = "You pay",
        token = token("tether", "Tether", "USDT", BlockchainType.Ethereum, "Ethereum"),
        coinText = "120",
        fiatText = "119.93",
        fiatSymbol = "$",
        fiatCode = "USD",
        fiatEditable = true,
        priceText = "$0.9994",
        badge = "ERC20",
        coinError = false,
        fiatError = false,
        blockError = false,
        pending = false,
    )
    val bottom = top.copy(
        label = "You get",
        token = token("bitcoin", "Bitcoin", "BTC", BlockchainType.Bitcoin, "Bitcoin"),
        coinText = "0,00250217",
        fiatText = "119.45",
        priceText = "$47 738",
        badge = "BIP84",
        fiatPriceImpact = BigDecimal("-0.4"),
        fiatPriceImpactLevel = PriceImpactLevel.Warning,
    )
}

@Composable
private fun PairPreview(
    top: PairInputSide = PreviewSides.top,
    bottom: PairInputSide = PreviewSides.bottom,
    clearVisible: Boolean = true,
    intermediateToken: Token? = null,
    fixedRate: FixedRateRowState? = null,
) = ComposeAppTheme {
    SwapPairInput(
        top = top,
        bottom = bottom,
        maxEnabled = true,
        clearVisible = clearVisible,
        intermediateToken = intermediateToken,
        callbacks = SwapPairInputCallbacks({ _, _, _ -> }, {}, { _, _, _ -> }, {}, {}, {}),
        modifier = Modifier.padding(16.dp),
        bottomFooter = { fixedRate?.let { FixedRateRow(it, onCheckedChange = {}) } },
    )
}

@Preview
@Composable
private fun SwapPairInputFixedRateOffPreview() = PairPreview(
    fixedRate = FixedRateRowState(checked = false, offer = FixedRateOffer.Available(BigDecimal("1.8"))),
)

@Preview
@Composable
private fun SwapPairInputFixedRateOnPreview() = PairPreview(
    fixedRate = FixedRateRowState(checked = true, offer = FixedRateOffer.None),
)

@Preview
@Composable
private fun SwapPairInputFixedRateNotInProviderPreview() = PairPreview(
    fixedRate = FixedRateRowState(checked = false, offer = FixedRateOffer.NotInProvider("PancakeSwap")),
)

@Preview(widthDp = 320, fontScale = 1.5f)
@Composable
private fun SwapPairInputFixedRateNotForPairPreview() = PairPreview(
    fixedRate = FixedRateRowState(checked = false, offer = FixedRateOffer.NotForPair),
)

@Preview
@Composable
private fun SwapPairInputFilledPreview() = PairPreview()

@Preview
@Composable
private fun SwapPairInputSatsPreview() = ComposeAppTheme {
    val sats = previewSatsTransformation()
    PairPreview(
        top = PreviewSides.bottom.copy(label = "You pay", coinText = "1240000", sats = sats),
        bottom = PreviewSides.top.copy(label = "You get"),
    )
}

@Preview
@Composable
private fun SwapPairInputEmptySatsPreview() = ComposeAppTheme {
    PairPreview(
        top = PreviewSides.top.copy(
            token = PreviewSides.bottom.token,
            coinText = "",
            fiatText = "",
            sats = previewSatsTransformation(),
        ),
        bottom = PreviewSides.bottom.copy(
            token = PreviewSides.top.token,
            coinText = "",
            fiatText = "",
            fiatPriceImpact = null,
        ),
        clearVisible = false,
    )
}

@Preview
@Composable
private fun SwapPairInputEmptyPreview() = PairPreview(
    top = PreviewSides.top.copy(coinText = "", fiatText = ""),
    bottom = PreviewSides.bottom.copy(coinText = "", fiatText = ""),
    clearVisible = false,
    fixedRate = FixedRateRowState(checked = false, offer = FixedRateOffer.None),
)

@Preview
@Composable
private fun SwapPairInputPendingPreview() = PairPreview(
    bottom = PreviewSides.bottom.copy(coinText = "", fiatText = "", pending = true),
)

@Preview
@Composable
private fun SwapPairInputInvalidPreview() = PairPreview(
    top = PreviewSides.top.copy(coinText = "120,1234567", fiatText = "", coinError = true, blockError = true),
    bottom = PreviewSides.bottom.copy(coinText = "", fiatText = ""),
)

@Preview
@Composable
private fun SwapPairInputFiatTypedPreview() = PairPreview(
    top = PreviewSides.top.copy(coinText = "120.04", fiatText = "120"),
)

@Preview
@Composable
private fun SwapPairInputNoRatePreview() = PairPreview(
    bottom = PreviewSides.bottom.copy(fiatText = "", fiatEditable = false, priceText = null),
)

@Preview
@Composable
private fun SwapPairInputViaIntermediatePreview() = PairPreview(intermediateToken = PreviewSides.bottom.token)

@Preview(widthDp = 320)
@Composable
private fun SwapPairInputLongAmountsPreview() = PairPreview(
    top = PreviewSides.top.copy(coinText = "123456.78", fiatText = "123456.7"),
    bottom = PreviewSides.bottom.copy(coinText = "0.00250217", fiatText = "119.45"),
)

@Preview(widthDp = 320)
@Composable
private fun SwapPairInputVeryLongAmountsPreview() = PairPreview(
    top = PreviewSides.top.copy(coinText = "123456789012.123456", blockError = true),
    bottom = PreviewSides.bottom.copy(coinText = "0,00250217123456789", fiatText = "123456789.12"),
)

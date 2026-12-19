package cash.p.terminal.modules.multiswap

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.icon_warning_2_20
import cash.p.terminal.resources.swap_address_hint_button
import cash.p.terminal.resources.swap_address_hint_description
import cash.p.terminal.resources.swap_address_hint_receive
import cash.p.terminal.resources.swap_address_hint_several
import cash.p.terminal.resources.swap_address_hint_single
import cash.p.terminal.resources.swap_address_hint_title
import cash.p.terminal.resources.swap_address_hint_unavailable
import cash.p.terminal.ui.compose.components.CoinBadgeRow
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.SheetButtons
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.badge
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import java.math.BigDecimal

/** Takes the place of the error button; leaving composition with the hint also closes the sheet. */
@Composable
internal fun SwapAddressHintSection(
    hint: SwapAddressHint,
    tokenIn: Token,
    tokenOut: Token,
    direction: SwapAmountDirection,
    onSelect: (Token) -> Unit,
) {
    var sheetOpen by remember { mutableStateOf(false) }

    SwapAddressHintPlate(hint, tokenIn, tokenOut, onClick = { sheetOpen = true })

    if (sheetOpen) {
        val numberFormatter = remember { getKoinInstance<IAppNumberFormatter>() }
        SwapAddressHintSheet(
            hint = hint,
            coinCodeIn = tokenIn.coin.code,
            coinCodeOut = tokenOut.coin.code,
            formatEstimate = { estimate ->
                when (direction) {
                    SwapAmountDirection.In -> numberFormatter.formatCoinFull(estimate, null, tokenOut.decimals)
                    SwapAmountDirection.Out ->
                        numberFormatter.formatCoinFull(estimate, tokenIn.coin.code, tokenIn.decimals)
                }
            },
            onSelect = onSelect,
            onDismiss = { sheetOpen = false },
        )
    }
}

@Composable
private fun SwapAddressHintPlate(hint: SwapAddressHint, tokenIn: Token, tokenOut: Token, onClick: () -> Unit) {
    val coinCodeIn = tokenIn.coin.code
    val coinCodeOut = tokenOut.coin.code
    val text = if (hint.availableCount > 1) {
        stringResource(Res.string.swap_address_hint_several, coinCodeOut, tokenOut.addressTypeLabel, coinCodeIn)
    } else {
        stringResource(
            Res.string.swap_address_hint_single,
            coinCodeOut,
            tokenOut.addressTypeLabel,
            coinCodeIn,
            hint.best.addressTypeLabel,
        )
    }
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ButtonPrimaryDefault(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(Res.string.swap_address_hint_button, coinCodeOut),
            onClick = onClick,
        )
        TextImportantWarning(modifier = Modifier.fillMaxWidth(), text = text)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwapAddressHintSheet(
    hint: SwapAddressHint,
    coinCodeIn: String,
    coinCodeOut: String,
    formatEstimate: (BigDecimal) -> String,
    onSelect: (Token) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hideThen: (() -> Unit) -> Unit = { action ->
        scope.launch { sheetState.hide() }.invokeOnCompletion { action() }
    }

    TransparentModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        SwapAddressHintContent(
            hint = hint,
            coinCodeIn = coinCodeIn,
            coinCodeOut = coinCodeOut,
            formatEstimate = formatEstimate,
            onConfirm = { token -> hideThen { onSelect(token) } },
            onClose = { hideThen(onDismiss) },
        )
    }
}

@Composable
internal fun SwapAddressHintContent(
    hint: SwapAddressHint,
    coinCodeIn: String,
    coinCodeOut: String,
    formatEstimate: (BigDecimal) -> String,
    onConfirm: (Token) -> Unit,
    onClose: () -> Unit,
) {
    var selected by remember(hint) { mutableStateOf(hint.best) }

    BottomSheetHeader(
        iconPainter = painterResource(Res.drawable.icon_warning_2_20),
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.iconSecondary),
        title = stringResource(Res.string.swap_address_hint_title, coinCodeOut),
        onCloseClick = onClose,
    ) {
        body_leah(
            modifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp),
            text = stringResource(Res.string.swap_address_hint_description, coinCodeOut, coinCodeIn),
        )
        SwapAddressOptions(hint, selected, formatEstimate, onSelect = { selected = it })
        VSpacer(24.dp)
        val buttonModifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
        SheetButtons(
            primaryModifier = buttonModifier,
            secondaryModifier = Modifier.padding(top = 12.dp).then(buttonModifier),
            primary = {
                ButtonPrimaryYellow(
                    modifier = it,
                    title = stringResource(
                        Res.string.swap_address_hint_receive,
                        selected.coin.code,
                        selected.addressTypeLabel,
                    ),
                    onClick = { onConfirm(selected) },
                )
            },
            secondary = {
                ButtonPrimaryTransparent(
                    modifier = it,
                    title = stringResource(Res.string.Button_Cancel),
                    onClick = onClose,
                )
            },
        )
        VSpacer(32.dp)
    }
}

@Composable
private fun SwapAddressOptions(
    hint: SwapAddressHint,
    selected: Token,
    formatEstimate: (BigDecimal) -> String,
    onSelect: (Token) -> Unit,
) {
    val hasChoice = hint.availableCount > 1
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        hint.options.forEach { (token, estimate) ->
            CoinBadgeRow(
                coin = token.coin,
                badge = token.badge,
                value = estimate?.let { "≈ ${formatEstimate(it)}" }
                    ?: stringResource(Res.string.swap_address_hint_unavailable),
                valueDimmed = estimate == null,
                selected = (token == selected).takeIf { hasChoice },
                onClick = if (estimate != null) ({ onSelect(token) }) else null,
            )
        }
    }
}

private fun previewToken(type: AddressSpecType) = Token(
    coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC"),
    blockchain = Blockchain(BlockchainType.Zcash, "Zcash", null),
    type = TokenType.AddressSpecTyped(type),
    decimals = 8,
)

private fun previewHint(unifiedEstimate: BigDecimal?) = SwapAddressHint(
    options = listOf(
        SwapAddressOption(previewToken(AddressSpecType.Transparent), BigDecimal("5.7812")),
        SwapAddressOption(previewToken(AddressSpecType.Unified), unifiedEstimate),
        SwapAddressOption(previewToken(AddressSpecType.Shielded), null),
    ),
    best = previewToken(AddressSpecType.Transparent),
)

@Preview
@Composable
private fun SwapAddressHintPlatePreview() {
    val zec = previewToken(AddressSpecType.Unified)
    ComposeAppTheme {
        SwapAddressHintPlate(
            hint = previewHint(unifiedEstimate = null),
            tokenIn = zec.copy(coin = Coin(uid = "cosanta", name = "Cosanta", code = "COSA")),
            tokenOut = zec,
            onClick = {},
        )
    }
}

@Preview
@Composable
private fun SwapAddressHintSingleOptionPreview() {
    ComposeAppTheme {
        SwapAddressHintContent(
            hint = previewHint(unifiedEstimate = null),
            coinCodeIn = "COSA",
            coinCodeOut = "ZEC",
            formatEstimate = BigDecimal::toPlainString,
            onConfirm = {},
            onClose = {},
        )
    }
}

@Preview
@Composable
private fun SwapAddressHintSeveralOptionsPreview() {
    ComposeAppTheme {
        SwapAddressHintContent(
            hint = previewHint(unifiedEstimate = BigDecimal("5.61")),
            coinCodeIn = "COSA",
            coinCodeOut = "ZEC",
            formatEstimate = BigDecimal::toPlainString,
            onConfirm = {},
            onClose = {},
        )
    }
}

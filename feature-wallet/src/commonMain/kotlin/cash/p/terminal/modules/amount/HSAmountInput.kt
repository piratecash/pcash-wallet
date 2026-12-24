package cash.p.terminal.modules.amount

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.modules.address.AmountUnique
import cash.p.terminal.ui.compose.animations.shake
import cash.p.terminal.ui_compose.components.ButtonSecondaryCircle
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.components.body_disabled
import cash.p.terminal.ui_compose.withLeadingZeroIfDecimal
import cash.p.terminal.ui_compose.theme.ColoredTextStyle
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.amount.AmountUnit
import io.horizontalsystems.core.entities.CurrencyValue
import io.horizontalsystems.core.toBigDecimalOrNullExt
import java.math.BigDecimal
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.NotAvailable
import cash.p.terminal.resources.Send_Button_Max
import cash.p.terminal.resources.Send_Button_Paste
import cash.p.terminal.resources.ic_delete_20
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * @param amountUnique used special class [AmountUnique] to be able to set the same amount again. It won't work with BigDecimal
 */
@Composable
fun HSAmountInput(
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() },
    availableBalance: BigDecimal,
    caution: HSCaution? = null,
    coinCode: String,
    coinDecimal: Int,
    fiatDecimal: Int,
    onClickHint: () -> Unit,
    onValueChange: (BigDecimal?) -> Unit,
    inputType: AmountInputType,
    rate: CurrencyValue? = null,
    amountUnique: AmountUnique? = null,
    percentageAmountUnique: AmountUnique? = null,
    pasteEnabled: Boolean = true,
    unit: AmountUnit = AmountUnit(coinCode, coinDecimal),
) {
    val viewModel = koinViewModel<AmountInputViewModel2> { parametersOf(unit, fiatDecimal, inputType) }
    LaunchedEffect(availableBalance) { viewModel.setAvailableBalance(availableBalance) }
    LaunchedEffect(rate) { viewModel.setRate(rate) }

    val keyboardController = LocalSoftwareKeyboardController.current
    val requestInputFocus: () -> Unit = {
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    val textState = rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(""))
    }
    val field = remember(viewModel) { AmountFieldState(viewModel, textState) }

    LaunchedEffect(inputType) {
        viewModel.setInputType(inputType)
        field.showAmount()
    }

    // Re-entering the screen must not re-apply a prefill the user has already edited.
    var appliedAmountId by rememberSaveable { mutableStateOf<Long?>(null) }

    LaunchedEffect(amountUnique) {
        amountUnique?.takeIf { it.id != appliedAmountId }?.let {
            appliedAmountId = it.id
            viewModel.setExternalCoinAmount(it.amount, inputType, onClickHint)
            field.showAmount()
            onValueChange.invoke(viewModel.coinAmount)
        }
    }

    LaunchedEffect(percentageAmountUnique) {
        percentageAmountUnique?.let {
            if (it.amount.compareTo(BigDecimal.ZERO) == 0) {
                field.clear()
            } else {
                viewModel.setExternalCoinAmount(it.amount, inputType, onClickHint)
                field.showAmount()
            }
            onValueChange.invoke(viewModel.coinAmount)
        }
    }

    Column(modifier = modifier) {
        AmountInputFrame(caution?.type) {
            AmountInputRow(
                field = field,
                inputType = inputType,
                pasteEnabled = pasteEnabled,
                focusRequester = focusRequester,
                requestInputFocus = requestInputFocus,
                onAmountChange = { onValueChange.invoke(viewModel.coinAmount) },
            )
            Divider(
                modifier = Modifier.padding(horizontal = 8.dp),
                color = ComposeAppTheme.colors.borderDivider
            )
            AmountHintRow(viewModel.hint, inputType) {
                onClickHint()
                requestInputFocus()
            }
        }
        caution?.let { AmountCaution(it) }
    }
}

/**
 * What an amount field keeps after an edit; null when the text is not an amount.
 * Thousands spaces are dropped: with them the next edit breaks the grouping and is refused.
 */
internal fun TextFieldValue.toAmountFieldValue(isValid: (String) -> Boolean): TextFieldValue? {
    val value = withLeadingZeroIfDecimal().takeIf { isValid(it.text) } ?: return null
    if (value.text.none(Char::isWhitespace)) return value
    fun digitsBefore(offset: Int) = value.text.take(offset).count { !it.isWhitespace() }
    return TextFieldValue(
        text = value.text.filterNot(Char::isWhitespace),
        selection = TextRange(digitsBefore(value.selection.start), digitsBefore(value.selection.end)),
    )
}

/** The text of the field and the amount it stands for change only together. */
private class AmountFieldState(
    private val viewModel: AmountInputViewModel2,
    textState: MutableState<TextFieldValue>,
) {
    var text by textState
        private set

    var refused by mutableStateOf(false)

    val prefix: String? get() = viewModel.inputPrefix
    val unit: AmountUnit? get() = viewModel.inputUnit
    val isMaxEnabled: Boolean get() = viewModel.isMaxEnabled

    /** False when the text is not an amount: the old text and amount stay. */
    fun enter(value: TextFieldValue): Boolean {
        val accepted = value.toAmountFieldValue(viewModel::isValid)
        if (accepted == null) {
            refused = true
            return false
        }
        text = accepted
        viewModel.onEnterAmount(accepted.text)
        return true
    }

    fun paste(copied: String): Boolean {
        if (copied.isBlank() || !enter(TextFieldValue(copied))) return false
        text.text.toBigDecimalOrNullExt()?.let { showText(it.toPlainString()) }
        return true
    }

    fun enterMax() {
        viewModel.onClickMax()
        showAmount()
    }

    fun clear() {
        text = text.copy(text = "")
        viewModel.onEnterAmount("")
    }

    fun showAmount() = showText(viewModel.getEnterAmount())

    private fun showText(newText: String) {
        text = text.copy(text = newText, selection = TextRange(newText.length))
    }
}

@Composable
private fun AmountInputFrame(cautionType: HSCaution.Type?, content: @Composable ColumnScope.() -> Unit) {
    val borderColor = when (cautionType) {
        HSCaution.Type.Error -> ComposeAppTheme.colors.statusError50
        HSCaution.Type.Warning -> ComposeAppTheme.colors.statusWarning50
        else -> ComposeAppTheme.colors.borderDefault
    }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .background(ComposeAppTheme.colors.surfacePrimary),
        content = content,
    )
}

@Composable
private fun AmountInputRow(
    field: AmountFieldState,
    inputType: AmountInputType,
    pasteEnabled: Boolean,
    focusRequester: FocusRequester,
    requestInputFocus: () -> Unit,
    onAmountChange: () -> Unit,
) {
    Row(
        modifier = Modifier
            .height(44.dp)
            .fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AmountTextField(
            field = field,
            sats = rememberSatsTransformation(field.unit),
            inputType = inputType,
            onAmountChange = onAmountChange,
            modifier = Modifier
                .padding(start = 16.dp)
                .weight(1f)
                .focusRequester(focusRequester)
                .pointerInput(requestInputFocus) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        requestInputFocus()
                        waitForUpOrCancellation()
                    }
                },
        )

        if (pasteEnabled) {
            val clipboard = koinInject<IClipboardManager>()
            val hasDeleteOrMaxButton = field.text.text.isNotEmpty() || field.isMaxEnabled

            ButtonSecondaryDefault(
                modifier = Modifier
                    .padding(end = if (hasDeleteOrMaxButton) 0.dp else 16.dp)
                    .height(28.dp),
                title = stringResource(Res.string.Send_Button_Paste),
                onClick = { if (field.paste(clipboard.getCopiedText())) onAmountChange() },
            )
        }

        if (field.text.text.isNotEmpty()) {
            ButtonSecondaryCircle(
                modifier = Modifier.padding(start = 8.dp, end = 16.dp),
                icon = Res.drawable.ic_delete_20,
                onClick = {
                    field.clear()
                    onAmountChange()
                }
            )
        } else if (field.isMaxEnabled) {
            ButtonSecondaryDefault(
                modifier = Modifier.padding(start = 8.dp, end = 16.dp),
                title = stringResource(Res.string.Send_Button_Max),
                onClick = {
                    field.enterMax()
                    onAmountChange()
                }
            )
        }
    }
}

@Composable
private fun AmountTextField(
    field: AmountFieldState,
    sats: SatsVisualTransformation?,
    inputType: AmountInputType,
    onAmountChange: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val textColor = when (inputType) {
        AmountInputType.COIN -> ComposeAppTheme.colors.textPrimary
        AmountInputType.CURRENCY -> ComposeAppTheme.colors.brandDefault
    }
    BasicTextField(
        modifier = modifier.shake(
            enabled = field.refused,
            onAnimationFinish = { field.refused = false }
        ),
        value = field.text,
        singleLine = true,
        onValueChange = { if (field.enter(it)) onAmountChange() },
        textStyle = ColoredTextStyle(
            color = textColor,
            textStyle = ComposeAppTheme.typography.headline2
        ),
        visualTransformation = sats ?: VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        cursorBrush = SolidColor(ComposeAppTheme.colors.brandDefault),
        decorationBox = { innerTextField ->
            Row {
                field.prefix?.let {
                    Text(
                        modifier = Modifier.padding(end = 4.dp),
                        text = it,
                        color = textColor,
                        style = ComposeAppTheme.typography.headline2
                    )
                }
                Box {
                    if (field.text.text.isEmpty()) {
                        body_disabled(
                            sats?.placeholder ?: "0",
                            overflow = TextOverflow.Ellipsis,
                            maxLines = 1
                        )
                    }
                    innerTextField()
                }
            }
        }
    )
}

@Composable
private fun AmountHintRow(hint: String?, inputType: AmountInputType, onClick: () -> Unit) {
    val hintTextColor = when {
        hint == null -> ComposeAppTheme.colors.textDisabled
        inputType == AmountInputType.COIN -> ComposeAppTheme.colors.brandDefault
        else -> ComposeAppTheme.colors.textPrimary
    }
    Row(
        modifier = Modifier
            .height(40.dp)
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            modifier = Modifier.padding(horizontal = 16.dp),
            text = hint ?: stringResource(Res.string.NotAvailable),
            style = ComposeAppTheme.typography.subhead2,
            color = hintTextColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AmountCaution(caution: HSCaution) {
    val color = when (caution.type) {
        HSCaution.Type.Error -> ComposeAppTheme.colors.statusError
        HSCaution.Type.Warning -> ComposeAppTheme.colors.statusWarning
    }
    Text(
        modifier = Modifier.padding(start = 8.dp, top = 8.dp, end = 8.dp),
        text = caution.getString(),
        style = ComposeAppTheme.typography.caption,
        color = color,
    )
}

internal fun AmountInputViewModel2.setExternalCoinAmount(
    amount: BigDecimal,
    inputType: AmountInputType,
    switchToCoinInput: () -> Unit,
) {
    if (inputType == AmountInputType.CURRENCY) {
        setInputType(AmountInputType.COIN)
        switchToCoinInput()
    }
    setCoinAmountExternal(amount)
}

@Composable
private fun AmountTextFieldPreview(text: String) {
    ComposeAppTheme {
        val sats = previewSatsTransformation()
        AmountInputFrame(cautionType = null) {
            AmountTextField(
                field = remember {
                    val viewModel = AmountInputViewModel2(AmountUnit(sats.unitCode, 8, 8), 2, AmountInputType.COIN)
                    AmountFieldState(viewModel, mutableStateOf(TextFieldValue(text)))
                },
                sats = sats,
                inputType = AmountInputType.COIN,
                onAmountChange = {},
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview
@Composable
private fun AmountTextFieldSatsPreview() = AmountTextFieldPreview("1240000")

@Preview
@Composable
private fun AmountTextFieldEmptySatsPreview() = AmountTextFieldPreview("")

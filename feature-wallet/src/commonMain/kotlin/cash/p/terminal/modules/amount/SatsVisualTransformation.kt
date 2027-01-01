package cash.p.terminal.modules.amount

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.insert
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.premium.previewNumberFormatter
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.amount.AmountUnit
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import io.horizontalsystems.core.IAppNumberFormatter
import org.koin.compose.koinInject
import java.math.BigDecimal

/** Groups the typed digits; the text of the field itself is not changed. [AmountWithUnit] shows the unit. */
class SatsVisualTransformation(
    private val numberFormatter: IAppNumberFormatter,
    val unitCode: String,
    val unitColor: Color,
) : OutputTransformation {

    val unitSuffix = " $unitCode"
    val placeholder = "0$unitSuffix"

    override fun TextFieldBuffer.transformOutput() =
        separators(asCharSequence()).forEach { (index, separator) -> insert(index, separator) }

    /** [amount] as the field shows it. */
    fun grouped(amount: String): String = StringBuilder(amount).apply {
        separators(amount).forEach { (index, separator) -> insert(index, separator) }
    }.toString()

    /** A text that is not a whole number is shown as it is. */
    fun groups(amount: CharSequence) = amount.isNotEmpty() && amount.all { it in '0'..'9' }

    /** The grouping is taken from a number of the same length: formatting the text itself would drop leading zeros. */
    private fun separators(amount: CharSequence): List<Pair<Int, String>> {
        if (!groups(amount)) return emptyList()
        val pattern = numberFormatter.formatCoinNotRounded(BigDecimal("1".repeat(amount.length)), null, 0)
        return pattern.withIndex().filterNot { it.value.isDigit() }.map { it.index to it.value.toString() }
    }
}

/** The unit stands next to the text of the [field], not in it: a tap on it must not put the caret after the unit. */
@Composable
internal fun AmountWithUnit(
    amount: String,
    sats: SatsVisualTransformation?,
    textStyle: TextStyle,
    field: @Composable () -> Unit,
) {
    val unit = sats?.takeIf { amount.isNotEmpty() }
    // The same layout with and without the unit: a field that moves to another one while it is edited loses the caret.
    Row {
        val width = unit?.let { Modifier.width(textFieldWidth(it.grouped(amount), textStyle)) } ?: Modifier
        Box(Modifier.weight(1f, fill = false).then(width)) { field() }
        unit?.let {
            Text(
                text = it.unitSuffix,
                style = textStyle,
                color = it.unitColor,
                maxLines = 1,
                modifier = Modifier.offset(x = -CURSOR_WIDTH),
            )
        }
    }
}

private val CURSOR_WIDTH = 2.dp

/** A text field is ~10 chars wide by default: sized to its text, what stands next to it follows the text. */
@Composable
internal fun textFieldWidth(text: String, style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    return with(LocalDensity.current) { measurer.measure(text, style, maxLines = 1).size.width.toDp() } + CURSOR_WIDTH
}

/** Null for every unit but sats: such a field looks as it always did. */
@Composable
internal fun rememberSatsTransformation(unit: AmountUnit?): SatsVisualTransformation? {
    if (unit?.isSats != true) return null
    val numberFormatter = koinInject<IAppNumberFormatter>()
    val unitColor = ComposeAppTheme.colors.textSecondary
    return remember(numberFormatter, unit, unitColor) {
        SatsVisualTransformation(numberFormatter, unit.code, unitColor)
    }
}

@Composable
internal fun rememberAmountUnit(token: Token): AmountUnit {
    val formatter = koinInject<CoinAmountFormatter>()
    return remember(token) { formatter.unit(token) }
}

@Composable
internal fun previewSatsTransformation() =
    SatsVisualTransformation(previewNumberFormatter(), "sats", ComposeAppTheme.colors.textSecondary)

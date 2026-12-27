package cash.p.terminal.modules.amount

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import cash.p.terminal.modules.premium.previewNumberFormatter
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.amount.AmountUnit
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import io.horizontalsystems.core.IAppNumberFormatter
import org.koin.compose.koinInject
import java.math.BigDecimal

/** Groups the typed digits and adds the unit after them; the text of the field itself is not changed. */
class SatsVisualTransformation(
    private val numberFormatter: IAppNumberFormatter,
    val unitCode: String,
    private val unitColor: Color,
) : VisualTransformation {

    val placeholder = "0 $unitCode"

    override fun filter(text: AnnotatedString): TransformedText {
        if (text.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val plainDigits = text.all { it in '0'..'9' }
        val number = if (plainDigits) grouped(text.text) else text.text
        // Where the caret stands after each typed character; the last one is before the unit
        val carets = listOf(0) + number.indices.filter { !plainDigits || number[it].isDigit() }.map { it + 1 }
        return TransformedText(
            buildAnnotatedString {
                append(number)
                withStyle(SpanStyle(color = unitColor)) { append(" $unitCode") }
            },
            CaretMapping(carets),
        )
    }

    /** The grouping is taken from a number of the same length: formatting the text itself would drop leading zeros. */
    private fun grouped(digits: String): String {
        val pattern = numberFormatter.formatCoinNotRounded(BigDecimal("1".repeat(digits.length)), null, 0)
        val rest = digits.iterator()
        return pattern.map { if (it.isDigit()) rest.nextChar() else it }.joinToString("")
    }

    private class CaretMapping(private val carets: List<Int>) : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int = carets[offset]
        override fun transformedToOriginal(offset: Int): Int = carets.indexOfLast { it <= offset }
    }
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

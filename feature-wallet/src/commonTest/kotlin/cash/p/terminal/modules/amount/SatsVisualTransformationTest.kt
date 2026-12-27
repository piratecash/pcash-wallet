package cash.p.terminal.modules.amount

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import cash.p.terminal.core.managers.NumberFormatter
import io.horizontalsystems.core.ILanguageManager
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class SatsVisualTransformationTest {

    @Test
    fun filter_plainDigits_groupedWithLabelInItsOwnColor() {
        val shown = transformation().filter(AnnotatedString("1240000")).text

        assertEquals("1,240,000 sats", shown.text)
        val label = shown.spanStyles.single()
        assertEquals(" sats", shown.text.substring(label.start, label.end))
        assertEquals(Color.Red, label.item.color)
    }

    @Test
    fun filter_leadingZeroAndLongNumber_keepsEveryDigit() {
        assertEquals("0,123 sats", shownText("0123"))
        assertEquals("12,345,678,901,234,567,890,123 sats", shownText("12345678901234567890123"))
    }

    @Test
    fun filter_emptyText_showsNoLabel() = assertEquals("", shownText(""))

    @Test
    fun filter_notPlainDigits_shownAsTypedWithLabel() {
        listOf("0.005", "1 240 000", "abc", "1,1").forEach { assertEquals("$it sats", shownText(it)) }
    }

    @Test
    fun filter_anyLocale_showsTheTypedDigits() {
        listOf("ru", "de", "fa", "pt-BR", "zh").forEach { tag ->
            val shown = transformation(Locale.forLanguageTag(tag)).filter(AnnotatedString("9876543")).text.text

            assertEquals(tag, "9876543", shown.filter { it in '0'..'9' })
        }
    }

    @Test
    fun offsets_everyPosition_mapBothWaysAndStayOutsideLabel() {
        listOf("", "0", "999", "1000", "1240000", "0123", "0.005", "abc").forEach { raw ->
            val shown = transformation().filter(AnnotatedString(raw))
            val numberEnd = shown.text.text.removeSuffix(" sats").length

            raw.indices.forEach { index ->
                val caretAfter = shown.offsetMapping.originalToTransformed(index + 1)
                assertEquals(raw[index], shown.text.text[caretAfter - 1])
            }
            (0..raw.length).forEach { offset ->
                val caret = shown.offsetMapping.originalToTransformed(offset)
                assertEquals("$raw at $offset", offset, shown.offsetMapping.transformedToOriginal(caret))
            }
            (numberEnd..shown.text.length).forEach { offset ->
                assertEquals("$raw label at $offset", raw.length, shown.offsetMapping.transformedToOriginal(offset))
            }
            val original = (0..shown.text.length).map(shown.offsetMapping::transformedToOriginal)
            assertEquals(original.sorted(), original)
        }
    }

    private fun shownText(raw: String) = transformation().filter(AnnotatedString(raw)).text.text

    private fun transformation(locale: Locale = Locale.US): SatsVisualTransformation {
        val languageManager = mockk<ILanguageManager> { every { currentLocale } returns locale }
        return SatsVisualTransformation(NumberFormatter(languageManager), "sats", Color.Red)
    }
}

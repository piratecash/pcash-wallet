package cash.p.terminal.modules.amount

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.graphics.Color
import cash.p.terminal.core.managers.NumberFormatter
import io.horizontalsystems.core.ILanguageManager
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class SatsVisualTransformationTest {

    @Test
    fun grouped_plainDigits_haveSeparators() = assertEquals("1,240,000", grouped("1240000"))

    @Test
    fun grouped_leadingZeroAndLongNumber_keepsEveryDigit() {
        assertEquals("0,123", grouped("0123"))
        assertEquals("12,345,678,901,234,567,890,123", grouped("12345678901234567890123"))
    }

    @Test
    fun grouped_notPlainDigits_staysAsTyped() {
        listOf("", "0.005", "1 240 000", "abc", "1,1").forEach { assertEquals(it, grouped(it)) }
    }

    @Test
    fun grouped_anyLocale_keepsTheTypedDigits() {
        listOf("ru", "de", "fa", "pt-BR", "zh").forEach { tag ->
            val shown = transformation(Locale.forLanguageTag(tag)).grouped("9876543")

            assertEquals(tag, "9876543", shown.filter { it in '0'..'9' })
        }
    }

    @Test
    fun transformOutput_anyText_fieldShowsTheGroupedNumber() {
        listOf("", "0", "999", "1000", "1240000", "0123", "0.005", "abc").forEach { raw ->
            val field = TextFieldState(raw)
            field.edit { with(transformation()) { transformOutput() } }

            assertEquals(grouped(raw), field.text.toString())
        }
    }

    private fun grouped(raw: String) = transformation().grouped(raw)

    private fun transformation(locale: Locale = Locale.US): SatsVisualTransformation {
        val languageManager = mockk<ILanguageManager> { every { currentLocale } returns locale }
        return SatsVisualTransformation(NumberFormatter(languageManager), "sats", Color.Red)
    }
}

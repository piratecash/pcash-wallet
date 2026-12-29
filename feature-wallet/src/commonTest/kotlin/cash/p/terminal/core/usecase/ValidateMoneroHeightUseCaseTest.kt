package cash.p.terminal.core.usecase

import org.junit.Test
import java.time.LocalDate
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ValidateMoneroHeightUseCaseTest {

    private val useCase = ValidateMoneroHeightUseCase()

    @Test
    fun invoke_negativeHeight_returnsInvalid() {
        assertEquals(-1L, useCase("-2"))
    }

    @Test
    fun invoke_plainHeight_returnsHeight() {
        assertEquals(3_000_000L, useCase("3000000"))
    }

    @Test
    fun invoke_notADate_returnsInvalid() {
        for (text in listOf("2025-13-40", "20250813a", "abc", " ")) assertEquals(-1L, useCase(text), text)
    }

    @Test
    fun heights_anyLocale_equalTheEnglishOnes() {
        val expected = withLocale("en-US") { pickedAndTodayHeights() }

        assertEquals(ValidateMoneroHeightUseCase.HEIGHT_FOR_UNKNOWN_CREATION_DATE, expected.first)
        assertTrue(expected.second > expected.first)
        // Persian has its own digits, Thai its own calendar on a desktop JVM.
        for (tag in listOf("fa", "th-TH")) assertEquals(expected, withLocale(tag) { pickedAndTodayHeights() }, tag)
    }

    // Created under the locale, as in the app: a formatter keeps the one it was made with.
    private fun pickedAndTodayHeights(): Pair<Long, Long> =
        with(ValidateMoneroHeightUseCase()) { getHeight(LocalDate.of(2025, 8, 13)) to getTodayHeight() }

    private fun <T> withLocale(tag: String, block: () -> T): T {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag(tag))
        return try {
            block()
        } finally {
            Locale.setDefault(previous)
        }
    }
}

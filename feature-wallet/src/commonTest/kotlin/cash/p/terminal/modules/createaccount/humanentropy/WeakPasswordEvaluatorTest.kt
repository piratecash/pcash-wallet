package cash.p.terminal.modules.createaccount.humanentropy

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WeakPasswordEvaluatorTest {

    @Test
    fun evaluate_emptyString_returnsNull() {
        assertNull(WeakPasswordEvaluator.evaluate(""))
    }

    @Test
    fun evaluate_blankOnlyPasswords_returnsBlankOnly() {
        assertEquals(WeakPasswordReason.BlankOnly, WeakPasswordEvaluator.evaluate("   "))
        assertEquals(WeakPasswordReason.BlankOnly, WeakPasswordEvaluator.evaluate("\t \n"))
    }

    @Test
    fun evaluate_repeatedPatterns_returnsRepeatedPattern() {
        assertEquals(WeakPasswordReason.RepeatedPattern, WeakPasswordEvaluator.evaluate("111"))
        assertEquals(WeakPasswordReason.RepeatedPattern, WeakPasswordEvaluator.evaluate("abcabc"))
        assertEquals(WeakPasswordReason.RepeatedPattern, WeakPasswordEvaluator.evaluate("123451234512345"))
        assertEquals(WeakPasswordReason.RepeatedPattern, WeakPasswordEvaluator.evaluate("😀😀😀"))
    }

    @Test
    fun evaluate_shortDigitsOnly_returnsShortDigitsOnly() {
        assertEquals(WeakPasswordReason.ShortDigitsOnly, WeakPasswordEvaluator.evaluate("123"))
        assertEquals(WeakPasswordReason.ShortDigitsOnly, WeakPasswordEvaluator.evaluate("123456"))
        assertEquals(WeakPasswordReason.ShortDigitsOnly, WeakPasswordEvaluator.evaluate("0123456789012345"))
        assertEquals(WeakPasswordReason.ShortDigitsOnly, WeakPasswordEvaluator.evaluate("۰۱۲۳۴۵۶۷۸۹۰۱۲۳۴۵"))
        assertEquals(WeakPasswordReason.ShortDigitsOnly, WeakPasswordEvaluator.evaluate("٠١٢٣٤٥٦٧٨٩٠١٢٣٤٥"))
    }

    @Test
    fun evaluate_commonPatterns_returnsCommonPattern() {
        assertEquals(WeakPasswordReason.CommonPattern, WeakPasswordEvaluator.evaluate("password"))
        assertEquals(WeakPasswordReason.CommonPattern, WeakPasswordEvaluator.evaluate("ПАРОЛЬ123"))
        assertEquals(WeakPasswordReason.CommonPattern, WeakPasswordEvaluator.evaluate("пароль123"))
        assertEquals(WeakPasswordReason.CommonPattern, WeakPasswordEvaluator.evaluate("пароль123!"))
        assertEquals(WeakPasswordReason.CommonPattern, WeakPasswordEvaluator.evaluate("qwerty!"))
        assertEquals(WeakPasswordReason.CommonPattern, WeakPasswordEvaluator.evaluate("йцукен_99"))
        assertEquals(WeakPasswordReason.CommonPattern, WeakPasswordEvaluator.evaluate("Admin2026"))
        assertEquals(WeakPasswordReason.CommonPattern, WeakPasswordEvaluator.evaluate("letmein"))
        assertEquals(WeakPasswordReason.CommonPattern, WeakPasswordEvaluator.evaluate("123456!"))
        assertEquals(WeakPasswordReason.CommonPattern, WeakPasswordEvaluator.evaluate("abcdef123456"))
        assertEquals(WeakPasswordReason.CommonPattern, WeakPasswordEvaluator.evaluate("парольпарольпароль"))
    }

    @Test
    fun evaluate_tooShort_returnsTooShortAndCountsUnicodeCodePoints() {
        assertEquals(WeakPasswordReason.TooShort, WeakPasswordEvaluator.evaluate("short-phrase14"))
        assertEquals(
            WeakPasswordReason.TooShort,
            WeakPasswordEvaluator.evaluate("😀😃😄😁😆😅😂🤣😊😇🙂🙃😉😌"),
        )
        assertNull(WeakPasswordEvaluator.evaluate("😀😃😄😁😆😅😂🤣😊😇🙂🙃😉😌😍"))
    }

    @Test
    fun evaluate_strongPassphrases_returnsNull() {
        assertNull(WeakPasswordEvaluator.evaluate("correct horse battery staple"))
        assertNull(WeakPasswordEvaluator.evaluate("xK9#mP2!vQ7@nR4\$zW8&"))
        assertNull(WeakPasswordEvaluator.evaluate("98765432109876543"))
    }
}

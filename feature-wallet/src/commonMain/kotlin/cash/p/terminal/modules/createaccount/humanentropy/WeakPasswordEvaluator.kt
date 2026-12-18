package cash.p.terminal.modules.createaccount.humanentropy

enum class WeakPasswordReason {
    BlankOnly,
    RepeatedPattern,
    ShortDigitsOnly,
    CommonPattern,
    TooShort,
}

object WeakPasswordEvaluator {

    private const val MIN_PASSWORD_CODE_POINTS = 15
    private const val MAX_REPEATED_PATTERN_LEN = 5
    private const val MAX_SHORT_DIGITS_LEN = 16
    private val COMMON_PREFIXES = listOf(
        "password",
        "пароль",
        "qwerty",
        "йцукен",
        "admin",
        "letmein",
        "123456",
        "abcdef",
    )

    fun evaluate(raw: String): WeakPasswordReason? {
        if (raw.isEmpty()) return null
        val normalized = raw.trim().lowercase()
        if (normalized.isEmpty()) return WeakPasswordReason.BlankOnly

        val codePoints = normalized.toCodePoints()
        return when {
            isRepeatedPattern(codePoints) -> WeakPasswordReason.RepeatedPattern
            normalized.length <= MAX_SHORT_DIGITS_LEN && normalized.all { it.isDigit() } ->
                WeakPasswordReason.ShortDigitsOnly
            isCommonPattern(normalized) -> WeakPasswordReason.CommonPattern
            codePoints.size < MIN_PASSWORD_CODE_POINTS -> WeakPasswordReason.TooShort
            else -> null
        }
    }

    private fun isRepeatedPattern(codePoints: List<Int>): Boolean {
        val length = codePoints.size
        val maxPattern = minOf(MAX_REPEATED_PATTERN_LEN, length / 2)
        for (patternLength in 1..maxPattern) {
            if (length % patternLength != 0) continue
            val matches = (patternLength until length).all { index ->
                codePoints[index] == codePoints[index % patternLength]
            }
            if (matches) return true
        }
        return false
    }

    private fun isCommonPattern(normalized: String): Boolean = COMMON_PREFIXES.any { prefix ->
        normalized.startsWith(prefix) &&
            normalized.substring(prefix.length).all { ch -> ch !in 'a'..'z' }
    }

    private fun String.toCodePoints(): List<Int> {
        val points = ArrayList<Int>(length)
        var index = 0
        while (index < length) {
            val first = this[index]
            if (first.isHighSurrogate() && index + 1 < length && this[index + 1].isLowSurrogate()) {
                val high = first.code - Char.MIN_HIGH_SURROGATE.code
                val low = this[index + 1].code - Char.MIN_LOW_SURROGATE.code
                points.add(0x10000 + (high shl 10) + low)
                index += 2
            } else {
                points.add(first.code)
                index += 1
            }
        }
        return points
    }
}

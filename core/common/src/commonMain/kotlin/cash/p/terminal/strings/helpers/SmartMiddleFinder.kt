package cash.p.terminal.strings.helpers

import kotlin.math.abs

data class SmartMiddleMatch(
    val startIndex: Int,
    val endIndexExclusive: Int,
)

data class AddressDisplayParts(
    val before: String,
    val highlight: String?,
    val after: String,
    val scheme: String = "",
)

object SmartMiddleFinder {

    private const val HEAD = 10
    private const val MIN_MIDDLE = 4
    private const val TAIL = 10
    private const val MIN_BODY_FOR_MIDDLE = HEAD + MIN_MIDDLE + TAIL
    private const val MAX_SCAN_LENGTH = 96
    private const val MIN_FRAGMENT_LENGTH = 3
    private const val MAX_FRAGMENT_LENGTH = 6
    private const val MAX_DIGIT_SUBS = 2
    private const val MIN_REAL_LETTERS_WITH_SUBS = 2
    private const val COMPACT_EDGE = 4
    private const val COMPACT_MIN_BODY_LENGTH = COMPACT_EDGE * 2 + 1
    private const val COMPACT_SCHEME_MIN_LENGTH = 6
    private const val ELLIPSIS = "…"

    private const val SCORE_WORD_6 = 620
    private const val SCORE_WORD_5 = 520
    private const val SCORE_WORD_4 = 420
    private const val SCORE_WORD_3 = 260
    private const val PENALTY_FIRST_DIGIT_SUB = 45
    private const val PENALTY_PAIRED_ZERO_SUBS = 90
    private const val PENALTY_TWO_DIGIT_SUBS = 120
    private const val BONUS_CLEAN_CASE = 20

    private const val SCORE_REPEAT_4_BASE = 320
    private const val SCORE_REPEAT_4_STEP = 35
    private const val SCORE_ZERO_REPEAT_4_BASE = 270
    private const val SCORE_ZERO_REPEAT_4_STEP = 25
    private const val SCORE_REPEAT_3 = 210
    private const val SCORE_ZERO_REPEAT_3 = 180
    private const val SCORE_SEQUENCE_BASE = 300
    private const val SCORE_SEQUENCE_STEP = 30
    private const val SCORE_SYMMETRIC_4 = 290
    private const val BONUS_UNIFORM_PATTERN = 10

    fun find(address: String): SmartMiddleMatch? {
        val (prefix, body) = splitSmartMiddlePrefix(address)
        if (body.length <= MIN_BODY_FOR_MIDDLE) return null

        val rawStart = HEAD
        val rawEnd = body.length - TAIL
        val scanStart: Int
        val scanEnd: Int
        if (rawEnd - rawStart > MAX_SCAN_LENGTH) {
            val center = body.length / 2
            scanStart = (center - MAX_SCAN_LENGTH / 2).coerceAtLeast(rawStart)
            scanEnd = (scanStart + MAX_SCAN_LENGTH).coerceAtMost(rawEnd)
        } else {
            scanStart = rawStart
            scanEnd = rawEnd
        }

        val tracker = CandidateTracker(body, scanStart + scanEnd)
        val scanner = MiddleScanner(
            trie = SmartMiddleDictionary.trie,
            body = body,
            scanStart = scanStart,
            scanEnd = scanEnd,
            tracker = tracker,
            ignoreCaseForScoring = isEvmHexAddress(prefix, body),
        )
        scanner.scanDictionary()
        scanner.scanVisualPatterns()
        if (!tracker.hasMatch()) return null

        return SmartMiddleMatch(
            startIndex = prefix.length + tracker.bestStart,
            endIndexExclusive = prefix.length + tracker.bestEnd,
        )
    }

    fun formatShortened(
        address: String,
        smartMiddleEnabled: Boolean,
        compact: Boolean = false,
    ): AddressDisplayParts {
        val (prefix, body) = splitSmartMiddlePrefix(address)
        val visibleEdge = if (compact) COMPACT_EDGE else HEAD
        val compactScheme = if (compact && prefix.length >= COMPACT_SCHEME_MIN_LENGTH) prefix else ""
        val inlinePrefix = if (compactScheme.isEmpty()) prefix else ""

        val match = if (smartMiddleEnabled) find(address) else null
        if (match != null) {
            val matchStartInBody = match.startIndex - prefix.length
            val matchEndInBody = match.endIndexExclusive - prefix.length
            val headStr = body.substring(0, visibleEdge)
            val tailStr = body.substring(body.length - visibleEdge)
            val leftEllipsis = if (matchStartInBody > visibleEdge) ELLIPSIS else ""
            val rightEllipsis = if (matchEndInBody < body.length - visibleEdge) ELLIPSIS else ""
            return AddressDisplayParts(
                before = inlinePrefix + headStr + leftEllipsis,
                highlight = address.substring(match.startIndex, match.endIndexExclusive),
                after = rightEllipsis + tailStr,
                scheme = compactScheme,
            )
        }

        if (!compact) {
            return AddressDisplayParts(before = address.shorten(), highlight = null, after = "")
        }

        return formatCompactPlain(address, body, inlinePrefix, compactScheme)
    }

    fun formatFull(
        address: String,
        smartMiddleEnabled: Boolean,
    ): AddressDisplayParts {
        if (!smartMiddleEnabled) {
            return AddressDisplayParts(before = address, highlight = null, after = "")
        }
        val match = find(address)
            ?: return AddressDisplayParts(before = address, highlight = null, after = "")

        return AddressDisplayParts(
            before = address.substring(0, match.startIndex),
            highlight = address.substring(match.startIndex, match.endIndexExclusive),
            after = address.substring(match.endIndexExclusive),
        )
    }

    private fun formatCompactPlain(
        address: String,
        body: String,
        inlinePrefix: String,
        compactScheme: String,
    ): AddressDisplayParts = when {
        body.length > MIN_BODY_FOR_MIDDLE -> {
            val head4 = body.substring(0, COMPACT_EDGE)
            val tail4 = body.substring(body.length - COMPACT_EDGE)
            val centerStart = body.length / 2 - COMPACT_EDGE / 2
            val center4 = body.substring(centerStart, centerStart + COMPACT_EDGE)
            AddressDisplayParts(
                before = "$inlinePrefix$head4$ELLIPSIS$center4$ELLIPSIS",
                highlight = null,
                after = tail4,
                scheme = compactScheme,
            )
        }
        body.length >= COMPACT_MIN_BODY_LENGTH -> {
            val head4 = body.substring(0, COMPACT_EDGE)
            val tail4 = body.substring(body.length - COMPACT_EDGE)
            AddressDisplayParts(
                before = "$inlinePrefix$head4$ELLIPSIS",
                highlight = null,
                after = tail4,
                scheme = compactScheme,
            )
        }
        else -> AddressDisplayParts(before = address, highlight = null, after = "")
    }

    private class CandidateTracker(
        private val body: String,
        private val scanCenter2: Int,
    ) {
        var bestStart = -1
        var bestEnd = -1
        var bestScore = Int.MIN_VALUE
        var bestDist2 = Int.MAX_VALUE

        fun offer(start: Int, end: Int, score: Int) {
            if (SmartMiddleDictionary.isBlockedWithContext(body, start, end)) return
            val dist2 = abs((start + end) - scanCenter2)
            val better = when {
                score != bestScore -> score > bestScore
                dist2 != bestDist2 -> dist2 < bestDist2
                else -> start < bestStart
            }
            if (better) {
                bestStart = start
                bestEnd = end
                bestScore = score
                bestDist2 = dist2
            }
        }

        fun hasMatch(): Boolean = bestStart >= 0
    }

    private class MiddleScanner(
        private val trie: SmartMiddleTrie,
        private val body: String,
        private val scanStart: Int,
        private val scanEnd: Int,
        private val tracker: CandidateTracker,
        private val ignoreCaseForScoring: Boolean,
    ) {
        fun scanDictionary() {
            for (start in scanStart until scanEnd) {
                walkTrie(start, start, 0, 0, 0, 0)
            }
        }

        private fun walkTrie(
            start: Int,
            pos: Int,
            node: Int,
            depth: Int,
            digitSubs: Int,
            realLetters: Int,
        ) {
            if (depth >= MIN_FRAGMENT_LENGTH && trie.isWord[node] && isValidWordMatch(depth, digitSubs, realLetters)) {
                tracker.offer(start, pos, scoreWord(start, pos, digitSubs))
            }
            if (depth >= MAX_FRAGMENT_LENGTH || pos >= scanEnd) return

            val c = body[pos]
            if (isAsciiLetter(c)) {
                val next = trie.child(node, toLowerAscii(c) - 'a')
                if (next != -1) {
                    walkTrie(start, pos + 1, next, depth + 1, digitSubs, realLetters + 1)
                }
                return
            }

            if (digitSubs < MAX_DIGIT_SUBS) {
                stepDigitSub(start, pos, node, depth, digitSubs, realLetters, c)
            }
        }

        private fun stepDigitSub(
            start: Int,
            pos: Int,
            node: Int,
            depth: Int,
            digitSubs: Int,
            realLetters: Int,
            digit: Char,
        ) {
            when (digit) {
                '0' -> advanceTrieChar(start, pos, node, depth, digitSubs, realLetters, 'o')
                '3' -> advanceTrieChar(start, pos, node, depth, digitSubs, realLetters, 'e')
                '5' -> advanceTrieChar(start, pos, node, depth, digitSubs, realLetters, 's')
                '7' -> advanceTrieChar(start, pos, node, depth, digitSubs, realLetters, 't')
                '1' -> {
                    advanceTrieChar(start, pos, node, depth, digitSubs, realLetters, 'i')
                    advanceTrieChar(start, pos, node, depth, digitSubs, realLetters, 'l')
                }
            }
        }

        private fun advanceTrieChar(
            start: Int,
            pos: Int,
            node: Int,
            depth: Int,
            digitSubs: Int,
            realLetters: Int,
            mapped: Char,
        ) {
            val next = trie.child(node, mapped - 'a')
            if (next != -1) {
                walkTrie(start, pos + 1, next, depth + 1, digitSubs + 1, realLetters)
            }
        }

        private fun isValidWordMatch(length: Int, digitSubs: Int, realLetters: Int): Boolean =
            if (length == MIN_FRAGMENT_LENGTH) {
                digitSubs == 0
            } else {
                digitSubs <= MAX_DIGIT_SUBS && realLetters >= MIN_REAL_LETTERS_WITH_SUBS
            }

        private fun scoreWord(start: Int, end: Int, digitSubs: Int): Int {
            val base = when (end - start) {
                6 -> SCORE_WORD_6
                5 -> SCORE_WORD_5
                4 -> SCORE_WORD_4
                else -> SCORE_WORD_3
            }
            val penalty = when (digitSubs) {
                0 -> 0
                1 -> PENALTY_FIRST_DIGIT_SUB
                else -> if (hasPairedZeroSubs(body, start, end)) PENALTY_PAIRED_ZERO_SUBS else PENALTY_TWO_DIGIT_SUBS
            }
            val caseBonus = if (!ignoreCaseForScoring && isCleanCase(body, start, end)) BONUS_CLEAN_CASE else 0
            return base - penalty + caseBonus
        }

        fun scanVisualPatterns() {
            scanRepeatRuns()
            scanSequences()
            scanSymmetricPairs()
        }

        private fun scanRepeatRuns() {
            var i = scanStart
            while (i < scanEnd) {
                if (!isAsciiAlnum(body[i])) {
                    i++
                    continue
                }
                val target = toLowerAscii(body[i])
                var end = i + 1
                while (end < scanEnd && isAsciiAlnum(body[end]) && toLowerAscii(body[end]) == target) {
                    end++
                }
                val runLen = end - i
                if (runLen >= MIN_FRAGMENT_LENGTH) {
                    val cappedLen = minOf(runLen, MAX_FRAGMENT_LENGTH)
                    val matchStart = centerSliceStart(i, runLen, cappedLen)
                    val matchEnd = matchStart + cappedLen
                    val exactCase = ignoreCaseForScoring || hasExactCase(body, matchStart, matchEnd)
                    val score = scoreRepeat(target == '0', cappedLen, exactCase)
                    tracker.offer(matchStart, matchEnd, score)
                }
                i = end
            }
        }

        private fun scoreRepeat(isZero: Boolean, cappedLen: Int, exactCase: Boolean): Int {
            val bonus = if (exactCase) BONUS_UNIFORM_PATTERN else 0
            return when {
                cappedLen >= 4 && isZero ->
                    SCORE_ZERO_REPEAT_4_BASE + (cappedLen - 4) * SCORE_ZERO_REPEAT_4_STEP + bonus
                cappedLen >= 4 ->
                    SCORE_REPEAT_4_BASE + (cappedLen - 4) * SCORE_REPEAT_4_STEP + bonus
                isZero -> SCORE_ZERO_REPEAT_3 + bonus
                else -> SCORE_REPEAT_3 + bonus
            }
        }

        private fun scanSequences() {
            var i = scanStart
            while (i < scanEnd - 1) {
                val step = sequenceStep(body[i], body[i + 1])
                if (step == 0) {
                    i++
                    continue
                }
                var end = i + 2
                while (end < scanEnd && sequenceStep(body[end - 1], body[end]) == step) {
                    end++
                }
                val runLen = end - i
                if (runLen >= 4) {
                    val cappedLen = minOf(runLen, MAX_FRAGMENT_LENGTH)
                    val matchStart = centerSliceStart(i, runLen, cappedLen)
                    val matchEnd = matchStart + cappedLen
                    val uniform = ignoreCaseForScoring ||
                        isDigitsOnly(body, matchStart, matchEnd) ||
                        isCleanCase(body, matchStart, matchEnd)
                    val score = SCORE_SEQUENCE_BASE + (cappedLen - 4) * SCORE_SEQUENCE_STEP +
                        if (uniform) BONUS_UNIFORM_PATTERN else 0
                    tracker.offer(matchStart, matchEnd, score)
                }
                i = end - 1
            }
        }

        private fun scanSymmetricPairs() {
            for (i in scanStart..scanEnd - 4) {
                if (!isAlnumRange(body, i, i + 4)) continue
                val isPaired = isSymmetricFour(
                    toLowerAscii(body[i]),
                    toLowerAscii(body[i + 1]),
                    toLowerAscii(body[i + 2]),
                    toLowerAscii(body[i + 3]),
                )
                if (isPaired) {
                    val uniform = ignoreCaseForScoring ||
                        isDigitsOnly(body, i, i + 4) ||
                        isCleanCase(body, i, i + 4)
                    tracker.offer(i, i + 4, SCORE_SYMMETRIC_4 + if (uniform) BONUS_UNIFORM_PATTERN else 0)
                }
            }
        }

        private fun isSymmetricFour(a: Char, b: Char, c: Char, d: Char): Boolean =
            (a == b && c == d && a != c) ||
                (a == c && b == d && a != b) ||
                (a == d && b == c && a != b)

        private fun centerSliceStart(runStart: Int, runLen: Int, cappedLen: Int): Int =
            if (runLen > cappedLen) runStart + (runLen - cappedLen) / 2 else runStart
    }
}

private val COLON_SCHEMES = arrayOf("bitcoincash:", "bchtest:", "ecash:")

private val BECH32_PREFIXES = arrayOf(
    "ltcmweb1", "thor1", "maya1",
    "bc1q", "bc1p", "ltc1q", "ltc1p",
    "tex1", "tu1", "zu1", "zs1",
    "bc1", "ltc1", "bnb1",
    "u1", "t1", "t3",
)

private val TON_FRIENDLY_PREFIXES = arrayOf("EQ", "UQ", "kQ", "0Q", "Ef", "Uf", "kf", "0f")

private const val TON_FRIENDLY_LENGTH = 48
private const val TON_RAW_HASH_LENGTH = 64
private const val TRON_ADDRESS_LENGTH = 34
private const val UTXO_MIN_LENGTH = 26
private const val UTXO_MAX_LENGTH = 35
private const val STELLAR_MIN_LENGTH = 56
private const val STELLAR_MAX_LENGTH = 69
private const val MONERO_MIN_LENGTH = 95
private const val MONERO_MAX_LENGTH = 106
private const val BASE58_UTXO_PREFIXES = "13LMX7DA9CP6"
private const val STELLAR_PREFIXES = "GMC"
private const val MONERO_PREFIXES = "48"

internal fun splitSmartMiddlePrefix(address: String): Pair<String, String> {
    matchColonOrTonRawPrefix(address)?.let { return it }
    for (prefix in BECH32_PREFIXES) {
        if (address.startsWith(prefix, ignoreCase = true)) {
            return splitAt(address, prefix.length)
        }
    }
    if (address.startsWith("0x", ignoreCase = true)) {
        return splitAt(address, 2)
    }
    if (address.length == TON_FRIENDLY_LENGTH && TON_FRIENDLY_PREFIXES.any { address.startsWith(it) }) {
        return splitAt(address, 2)
    }
    return matchSingleCharPrefix(address) ?: ("" to address)
}

private fun matchColonOrTonRawPrefix(address: String): Pair<String, String>? {
    for (scheme in COLON_SCHEMES) {
        if (address.startsWith(scheme, ignoreCase = true)) {
            return splitAt(address, scheme.length)
        }
    }
    if (address.length == 2 + TON_RAW_HASH_LENGTH && address.startsWith("0:") && isHexRange(address, 2)) {
        return splitAt(address, 2)
    }
    if (address.length == 3 + TON_RAW_HASH_LENGTH && address.startsWith("-1:") && isHexRange(address, 3)) {
        return splitAt(address, 3)
    }
    return null
}

private fun matchSingleCharPrefix(address: String): Pair<String, String>? {
    if (address.isEmpty()) return null
    val first = address[0]
    val len = address.length
    val matched = when {
        first == 'T' && len == TRON_ADDRESS_LENGTH -> isBase58(address)
        first in STELLAR_PREFIXES && len in STELLAR_MIN_LENGTH..STELLAR_MAX_LENGTH -> isBase32(address)
        first in MONERO_PREFIXES && len in MONERO_MIN_LENGTH..MONERO_MAX_LENGTH -> isBase58(address)
        first in BASE58_UTXO_PREFIXES && len in UTXO_MIN_LENGTH..UTXO_MAX_LENGTH -> isBase58(address)
        else -> false
    }
    return if (matched) splitAt(address, 1) else null
}

private fun splitAt(value: String, index: Int): Pair<String, String> =
    value.substring(0, index) to value.substring(index)

private fun isHexRange(s: String, start: Int): Boolean {
    for (i in start until s.length) {
        val c = s[i]
        if (c !in '0'..'9' && c !in 'a'..'f' && c !in 'A'..'F') return false
    }
    return true
}

private fun isBase58(s: String): Boolean {
    for (i in 0 until s.length) {
        val c = s[i]
        val valid = (c in '1'..'9') ||
            (c in 'A'..'H') || (c in 'J'..'N') || (c in 'P'..'Z') ||
            (c in 'a'..'k') || (c in 'm'..'z')
        if (!valid) return false
    }
    return true
}

private fun isBase32(s: String): Boolean {
    for (i in 0 until s.length) {
        val c = s[i]
        if (c !in 'A'..'Z' && c !in '2'..'7') return false
    }
    return true
}

private fun isAsciiLetter(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z'

private fun isAsciiAlnum(c: Char): Boolean = isAsciiLetter(c) || c in '0'..'9'

private fun toLowerAscii(c: Char): Char = if (c in 'A'..'Z') (c.code + 32).toChar() else c

private fun isEvmHexAddress(prefix: String, body: String): Boolean {
    if (prefix != "0x" || body.isEmpty()) return false
    for (i in 0 until body.length) {
        val c = body[i]
        val hex = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
        if (!hex) return false
    }
    return true
}

private fun hasPairedZeroSubs(s: String, start: Int, end: Int): Boolean {
    var zeros = 0
    for (i in start until end) {
        val c = s[i]
        if (c in '0'..'9') {
            if (c != '0') return false
            zeros++
        }
    }
    return zeros == 2
}

private fun sequenceStep(a: Char, b: Char): Int = when {
    a in '0'..'9' && b in '0'..'9' -> {
        val diff = b - a
        if (diff == 1 || diff == -1) diff else 0
    }
    isAsciiLetter(a) && isAsciiLetter(b) -> {
        val diff = toLowerAscii(b) - toLowerAscii(a)
        if (diff == 1 || diff == -1) diff else 0
    }
    else -> 0
}

private fun isAlnumRange(s: String, start: Int, end: Int): Boolean {
    for (i in start until end) {
        if (!isAsciiAlnum(s[i])) return false
    }
    return true
}

private fun isDigitsOnly(s: String, start: Int, end: Int): Boolean {
    for (i in start until end) {
        if (s[i] !in '0'..'9') return false
    }
    return true
}

private fun hasExactCase(s: String, start: Int, end: Int): Boolean {
    val first = s[start]
    for (i in start + 1 until end) {
        if (s[i] != first) return false
    }
    return true
}

private fun isCleanCase(s: String, start: Int, end: Int): Boolean {
    var hasLower = false
    var hasUpperAfterFirst = false
    var firstIsUpper = false
    var seenFirstLetter = false
    for (i in start until end) {
        val c = s[i]
        if (!isAsciiLetter(c)) continue
        val isUpper = c in 'A'..'Z'
        if (!seenFirstLetter) {
            seenFirstLetter = true
            firstIsUpper = isUpper
        } else if (isUpper) {
            hasUpperAfterFirst = true
        } else {
            hasLower = true
        }
    }
    if (!seenFirstLetter) return true
    val allLower = !firstIsUpper && !hasUpperAfterFirst
    val allUpper = firstIsUpper && !hasLower
    val titleCase = firstIsUpper && !hasUpperAfterFirst
    return allLower || allUpper || titleCase
}

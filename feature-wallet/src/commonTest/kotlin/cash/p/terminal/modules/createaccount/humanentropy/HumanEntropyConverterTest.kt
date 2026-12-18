package cash.p.terminal.modules.createaccount.humanentropy

import cash.p.terminal.core.managers.WordsManager
import cash.p.terminal.wallet.data.MnemonicKind
import io.horizontalsystems.hdwalletkit.Language
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.horizontalsystems.hdwalletkit.WordList
import org.junit.Test
import java.math.BigInteger
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HumanEntropyConverterTest {

    private val mnemonic = Mnemonic()
    private val wordsManager = WordsManager(mnemonic)

    @Test
    fun deriveEntropy_d16AllZeros_produces32ZeroBytesAndAbandonArtMnemonic() {
        val outcomes = List(64) { 0 }

        val progress = HumanEntropyConverter.evaluateProgress(HumanEntropySource.DieD16, outcomes, 256)
        val ready = assertIs<ConversionProgress.Ready>(progress)
        assertEquals(64, ready.consumedCount)
        assertEquals(0, ready.rejectionTails)
        assertEquals(256.0, ready.estimatedEntropyBits, 1e-9)

        val derived = assertNotNull(
            HumanEntropyConverter.deriveEntropy(HumanEntropySource.DieD16, outcomes, 256)
        )
        val entropyBytes = assertNotNull(derived.entropyBytes)
        assertEquals("00".repeat(32), entropyBytes.toHex())
        assertEquals(BigInteger.ZERO, derived.entropyValue)

        val words = wordsManager.generateWords(entropyBytes, Language.English)
        assertEquals(List(23) { "abandon" } + "art", words)
    }

    @Test
    fun deriveEntropy_d6AllOnes_produces32ZeroBytesAndAbandonArtMnemonic() {
        val outcomes = List(100) { 0 }

        val derived = assertNotNull(
            HumanEntropyConverter.deriveEntropy(HumanEntropySource.DieD6, outcomes, 256)
        )
        assertEquals(100, derived.consumedCount)
        assertEquals(0, derived.rejectionTails)
        val entropyBytes = assertNotNull(derived.entropyBytes)
        assertEquals("00".repeat(32), entropyBytes.toHex())

        val words = wordsManager.generateWords(entropyBytes, Language.English)
        assertEquals(List(23) { "abandon" } + "art", words)
    }

    @Test
    fun deriveEntropy_boundaryValues_preserveLeadingAndTrailingZeros() {
        val lowOne = List(255) { 0 } + 1
        val lowDerived = assertNotNull(
            HumanEntropyConverter.deriveEntropy(HumanEntropySource.Coin, lowOne, 256)
        )
        assertEquals("00".repeat(31) + "01", assertNotNull(lowDerived.entropyBytes).toHex())

        val highBit = listOf(1) + List(255) { 0 }
        val highDerived = assertNotNull(
            HumanEntropyConverter.deriveEntropy(HumanEntropySource.Coin, highBit, 256)
        )
        assertEquals("80" + "00".repeat(31), assertNotNull(highDerived.entropyBytes).toHex())

        val d16High = listOf(8) + List(63) { 0 }
        val d16Derived = assertNotNull(
            HumanEntropyConverter.deriveEntropy(HumanEntropySource.DieD16, d16High, 256)
        )
        assertEquals("80" + "00".repeat(31), assertNotNull(d16Derived.entropyBytes).toHex())
    }

    @Test
    fun deriveEntropy_base6RejectionSampling_recyclesRemainderUniformly() {
        val outputCounts = intArrayOf(6, 6, 6, 6)
        for (first in listOf(4, 5)) {
            for (second in 0..5) {
                val sample = assertNotNull(
                    HumanEntropyConverter.deriveEntropy(
                        source = HumanEntropySource.DieD6,
                        outcomes = listOf(first, second),
                        targetBits = 2,
                    )
                )
                assertEquals(2, sample.consumedCount)
                assertEquals(1, sample.rejectionTails)
                assertNull(sample.entropyBytes)
                outputCounts[sample.entropyValue.toInt()]++
            }
        }
        assertContentEquals(intArrayOf(9, 9, 9, 9), outputCounts)
    }

    @Test
    fun evaluateProgress_duringRejectionTail_requestsExtraOutcomeAndCompletes() {
        val limitPrefix = listOf(
            5, 0, 1, 5, 1, 1, 5, 1, 5, 0, 0, 3, 5, 5, 5, 4, 1, 5, 2, 3, 1, 5, 2, 1, 3,
            1, 5, 3, 1, 5, 2, 4, 5, 3, 1, 0, 5, 5, 5, 5, 1, 3, 3, 3, 2, 2, 1, 0, 1, 2,
        )

        val progress = HumanEntropyConverter.evaluateProgress(HumanEntropySource.DieD6, limitPrefix, 128)
        val inProgress = assertIs<ConversionProgress.InProgress>(progress)
        assertEquals(50, inProgress.consumedCount)
        assertEquals(1, inProgress.rejectionTails)
        assertEquals(51, inProgress.minTotalOutcomes)
        assertNull(HumanEntropyConverter.deriveEntropy(HumanEntropySource.DieD6, limitPrefix, 128))

        val completedOutcomes = limitPrefix + 2
        val ready = assertIs<ConversionProgress.Ready>(
            HumanEntropyConverter.evaluateProgress(HumanEntropySource.DieD6, completedOutcomes, 128)
        )
        assertEquals(51, ready.consumedCount)
        assertEquals(1, ready.rejectionTails)

        val derived = assertNotNull(
            HumanEntropyConverter.deriveEntropy(HumanEntropySource.DieD6, completedOutcomes, 128)
        )
        assertEquals(51, derived.consumedCount)
        assertEquals(1, derived.rejectionTails)
        assertEquals("00".repeat(15) + "02", assertNotNull(derived.entropyBytes).toHex())
    }

    @Test
    fun isExactOutcomeCount_matchesPowerOfTwoIndependentSourcesOnly() {
        assertTrue(HumanEntropySource.Coin.isExactOutcomeCount)
        assertTrue(HumanEntropySource.DieD16.isExactOutcomeCount)
        assertTrue(HumanEntropySource.CustomDie(4).isExactOutcomeCount)
        assertTrue(HumanEntropySource.CustomDie(8).isExactOutcomeCount)
        assertTrue(HumanEntropySource.Other(32).isExactOutcomeCount)

        assertFalse(HumanEntropySource.DieD6.isExactOutcomeCount)
        assertFalse(HumanEntropySource.CustomDie(10).isExactOutcomeCount)
        assertFalse(HumanEntropySource.Other(100).isExactOutcomeCount)
        assertFalse(HumanEntropySource.Cards(CardDeckSize.Deck52, withReplacement = true).isExactOutcomeCount)
        assertFalse(HumanEntropySource.Cards(CardDeckSize.Deck36, withReplacement = false).isExactOutcomeCount)
    }

    @Test
    fun deriveEntropy_coin128ZerosAndAlternating_matchesExpectedWordsAndBytes() {
        val zeros = List(128) { 0 }
        val zeroDerived = assertNotNull(
            HumanEntropyConverter.deriveEntropy(HumanEntropySource.Coin, zeros, 128)
        )
        val zeroWords = wordsManager.generateWords(assertNotNull(zeroDerived.entropyBytes), Language.English)
        assertEquals(List(11) { "abandon" } + "about", zeroWords)

        val alternating = List(128) { if (it % 2 == 0) 1 else 0 }
        val altDerived = assertNotNull(
            HumanEntropyConverter.deriveEntropy(HumanEntropySource.Coin, alternating, 128)
        )
        assertEquals("aa".repeat(16), assertNotNull(altDerived.entropyBytes).toHex())
    }

    @Test
    fun cards_withAndWithoutReplacement_handlesDuplicatesAndMixedRadices() {
        val deck36Replace = HumanEntropySource.Cards(CardDeckSize.Deck36, withReplacement = true)
        val duplicate36 = List(25) { 0 }
        val replaceDerived = assertNotNull(HumanEntropyConverter.deriveEntropy(deck36Replace, duplicate36, 128))
        assertEquals(25, replaceDerived.consumedCount)
        assertEquals("00".repeat(16), assertNotNull(replaceDerived.entropyBytes).toHex())

        val deck36NoReplace = HumanEntropySource.Cards(CardDeckSize.Deck36, withReplacement = false)
        assertEquals(
            ConversionProgress.Invalid,
            HumanEntropyConverter.evaluateProgress(deck36NoReplace, listOf(5, 5), 128),
        )
        assertNull(HumanEntropyConverter.deriveEntropy(deck36NoReplace, listOf(5, 5), 128))

        val mixed36 = listOf(
            5, 0, 12, 35, 7, 1, 22, 18, 9, 3, 30, 14, 2, 8, 25,
            11, 4, 28, 19, 6, 15, 31, 10, 20, 17, 29, 13, 24, 16, 21,
        )
        val mixed36Derived = assertNotNull(
            HumanEntropyConverter.deriveEntropy(deck36NoReplace, mixed36, 128)
        )
        assertEquals(30, mixed36Derived.consumedCount)
        assertEquals(0, mixed36Derived.rejectionTails)
        assertEquals("361592b5d270eb929e08a41354a6b058", assertNotNull(mixed36Derived.entropyBytes).toHex())

        val deck52Replace = HumanEntropySource.Cards(CardDeckSize.Deck52, withReplacement = true)
        val duplicate52 = List(23) { 0 }
        val replace52Derived = assertNotNull(HumanEntropyConverter.deriveEntropy(deck52Replace, duplicate52, 128))
        assertEquals(23, replace52Derived.consumedCount)
        assertEquals("00".repeat(16), assertNotNull(replace52Derived.entropyBytes).toHex())

        val deck52NoReplace = HumanEntropySource.Cards(CardDeckSize.Deck52, withReplacement = false)
        val mixed52 = listOf(
            10, 0, 51, 23, 7, 42, 19, 3, 31, 15, 2, 48, 36,
            12, 27, 8, 44, 1, 39, 17, 29, 6, 50, 21, 14,
        )
        val mixed52Derived = assertNotNull(
            HumanEntropyConverter.deriveEntropy(deck52NoReplace, mixed52, 128)
        )
        assertEquals(25, mixed52Derived.consumedCount)
        assertEquals("31c06b23eae32fdb98033b804656dfcd", assertNotNull(mixed52Derived.entropyBytes).toHex())
    }

    @Test
    fun minRequiredOutcomes_cardsWithoutReplacement_matchesReachableAndUnreachableTargets() {
        val deck36NoReplace = HumanEntropySource.Cards(CardDeckSize.Deck36, withReplacement = false)
        assertEquals(30, HumanEntropyConverter.minRequiredOutcomes(deck36NoReplace, 128))
        assertNull(HumanEntropyConverter.minRequiredOutcomes(deck36NoReplace, 160))
        assertNull(HumanEntropyConverter.minRequiredOutcomes(deck36NoReplace, 192))
        assertNull(HumanEntropyConverter.minRequiredOutcomes(deck36NoReplace, 224))
        assertNull(HumanEntropyConverter.minRequiredOutcomes(deck36NoReplace, 256))

        val deck52NoReplace = HumanEntropySource.Cards(CardDeckSize.Deck52, withReplacement = false)
        assertEquals(25, HumanEntropyConverter.minRequiredOutcomes(deck52NoReplace, 128))
        assertEquals(31, HumanEntropyConverter.minRequiredOutcomes(deck52NoReplace, 160))
        assertEquals(39, HumanEntropyConverter.minRequiredOutcomes(deck52NoReplace, 192))
        assertEquals(50, HumanEntropyConverter.minRequiredOutcomes(deck52NoReplace, 224))
        assertNull(HumanEntropyConverter.minRequiredOutcomes(deck52NoReplace, 256))

        val deck36Replace = HumanEntropySource.Cards(CardDeckSize.Deck36, withReplacement = true)
        assertNotNull(HumanEntropyConverter.minRequiredOutcomes(deck36Replace, 256))

        assertNull(HumanEntropyConverter.minRequiredOutcomes(HumanEntropySource.CustomDie(1), 128))
        assertNull(HumanEntropyConverter.minRequiredOutcomes(HumanEntropySource.Other(1001), 128))
        assertNull(HumanEntropyConverter.minRequiredOutcomes(HumanEntropySource.Coin, 0))
    }

    @Test
    fun customDie_validAndInvalidInputs_behaveCorrectly() {
        assertEquals("1", HumanEntropyConverter.formatOutcome(HumanEntropySource.CustomDie(1000), 0).text)
        assertEquals("1000", HumanEntropyConverter.formatOutcome(HumanEntropySource.CustomDie(1000), 999).text)
        assertEquals("A", HumanEntropyConverter.formatOutcome(HumanEntropySource.DieD16, 10).text)
        assertEquals("F", HumanEntropyConverter.formatOutcome(HumanEntropySource.DieD16, 15).text)

        val pattern2 = List(128) { it % 2 }
        assertContentEquals(
            assertNotNull(HumanEntropyConverter.deriveEntropy(HumanEntropySource.Coin, pattern2, 128)?.entropyBytes),
            assertNotNull(
                HumanEntropyConverter.deriveEntropy(HumanEntropySource.CustomDie(2), pattern2, 128)?.entropyBytes
            ),
        )
        assertNotNull(HumanEntropyConverter.deriveEntropy(HumanEntropySource.CustomDie(10), List(39) { it % 10 }, 128))
        val pattern16 = List(32) { it % 16 }
        assertContentEquals(
            assertNotNull(HumanEntropyConverter.deriveEntropy(HumanEntropySource.DieD16, pattern16, 128)?.entropyBytes),
            assertNotNull(
                HumanEntropyConverter.deriveEntropy(HumanEntropySource.CustomDie(16), pattern16, 128)?.entropyBytes
            ),
        )
        assertNotNull(
            HumanEntropyConverter.deriveEntropy(HumanEntropySource.CustomDie(1000), List(13) { it * 73 }, 128)
        )

        listOf(HumanEntropySource.CustomDie(1), HumanEntropySource.CustomDie(1001)).forEach { source ->
            assertFalse(source.isValid)
            assertEquals(ConversionProgress.Invalid, HumanEntropyConverter.evaluateProgress(source, listOf(0), 128))
            assertNull(HumanEntropyConverter.deriveEntropy(source, listOf(0), 128))
        }
    }

    @Test
    fun otherSource_validAndInvalidInputs_behaveCorrectly() {
        assertEquals("0", HumanEntropyConverter.formatOutcome(HumanEntropySource.Other(1000), 0).text)
        assertEquals("999", HumanEntropyConverter.formatOutcome(HumanEntropySource.Other(1000), 999).text)
        val deck36 = HumanEntropySource.Cards(CardDeckSize.Deck36, true)
        assertEquals("6♠", HumanEntropyConverter.formatOutcome(deck36, 0).text)
        assertFalse(HumanEntropyConverter.formatOutcome(deck36, 0).isWarm)
        assertTrue(HumanEntropyConverter.formatOutcome(deck36, 1).isWarm)
        assertEquals(
            "K♣",
            HumanEntropyConverter.formatOutcome(HumanEntropySource.Cards(CardDeckSize.Deck52, true), 51).text,
        )

        val pattern2 = List(128) { it % 2 }
        assertContentEquals(
            assertNotNull(HumanEntropyConverter.deriveEntropy(HumanEntropySource.Coin, pattern2, 128)?.entropyBytes),
            assertNotNull(
                HumanEntropyConverter.deriveEntropy(HumanEntropySource.Other(2), pattern2, 128)?.entropyBytes
            ),
        )
        assertNotNull(HumanEntropyConverter.deriveEntropy(HumanEntropySource.Other(10), List(39) { it % 10 }, 128))
        val pattern16 = List(32) { it % 16 }
        assertContentEquals(
            assertNotNull(HumanEntropyConverter.deriveEntropy(HumanEntropySource.DieD16, pattern16, 128)?.entropyBytes),
            assertNotNull(
                HumanEntropyConverter.deriveEntropy(HumanEntropySource.Other(16), pattern16, 128)?.entropyBytes
            ),
        )
        assertNotNull(HumanEntropyConverter.deriveEntropy(HumanEntropySource.Other(1000), List(13) { it * 73 }, 128))

        listOf(HumanEntropySource.Other(1), HumanEntropySource.Other(1001)).forEach { source ->
            assertFalse(source.isValid)
            assertEquals(ConversionProgress.Invalid, HumanEntropyConverter.evaluateProgress(source, listOf(0), 128))
            assertNull(HumanEntropyConverter.deriveEntropy(source, listOf(0), 128))
        }
    }

    @Test
    fun evaluateAndDerive_invalidDigitsAndNonPositiveTarget_returnInvalidAndNull() {
        val invalidCases = listOf(
            Triple(HumanEntropySource.DieD6, listOf(-1), 128),
            Triple(HumanEntropySource.DieD6, listOf(6), 128),
            Triple(HumanEntropySource.Other(10), listOf(10), 128),
            Triple(HumanEntropySource.Coin, List(128) { 0 }, 0),
            Triple(HumanEntropySource.Coin, List(128) { 0 }, -8),
        )
        invalidCases.forEach { (source, outcomes, targetBits) ->
            assertEquals(
                ConversionProgress.Invalid,
                HumanEntropyConverter.evaluateProgress(source, outcomes, targetBits),
            )
            assertNull(HumanEntropyConverter.deriveEntropy(source, outcomes, targetBits))
        }
    }

    @Test
    fun wordsManager_nonEnglishWordlists_produceIdenticalBip39WordIndices() {
        val entropy = ByteArray(16) { index -> (index * 17 + 3).toByte() }
        val englishWords = wordsManager.generateWords(entropy, Language.English)
        val spanishWords = wordsManager.generateWords(entropy, Language.Spanish)
        val japaneseWords = wordsManager.generateWords(entropy, Language.Japanese)

        val englishList = WordList.wordList(Language.English)
        val spanishList = WordList.wordList(Language.Spanish)
        val japaneseList = WordList.wordList(Language.Japanese)

        assertEquals(12, englishWords.size)
        for (i in englishWords.indices) {
            val expectedIndex = englishList.indexOf(englishWords[i])
            assertEquals(expectedIndex, spanishList.indexOf(spanishWords[i]))
            assertEquals(expectedIndex, japaneseList.indexOf(japaneseWords[i]))
        }

        assertFailsWith<IllegalArgumentException> {
            wordsManager.generateWords(ByteArray(15), Language.English)
        }
    }

    @Test
    fun mnemonicKind_toEntropyStrengthOrNull_mapsExpectedValues() {
        assertEquals(Mnemonic.EntropyStrength.Default, MnemonicKind.Mnemonic12.toEntropyStrengthOrNull())
        assertEquals(Mnemonic.EntropyStrength.Low, MnemonicKind.Mnemonic15.toEntropyStrengthOrNull())
        assertEquals(Mnemonic.EntropyStrength.Medium, MnemonicKind.Mnemonic18.toEntropyStrengthOrNull())
        assertEquals(Mnemonic.EntropyStrength.High, MnemonicKind.Mnemonic21.toEntropyStrengthOrNull())
        assertEquals(Mnemonic.EntropyStrength.VeryHigh, MnemonicKind.Mnemonic24.toEntropyStrengthOrNull())
        assertNull(MnemonicKind.Mnemonic25.toEntropyStrengthOrNull())
        assertNull(MnemonicKind.Unknown.toEntropyStrengthOrNull())
    }

    private fun ByteArray.toHex(): String = joinToString("") { byte -> "%02x".format(byte) }
}

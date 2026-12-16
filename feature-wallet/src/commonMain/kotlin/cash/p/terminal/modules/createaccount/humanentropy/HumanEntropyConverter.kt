package cash.p.terminal.modules.createaccount.humanentropy

import java.math.BigInteger
import kotlin.math.log2

object HumanEntropyConverter {

    private val RANKS_36 = listOf("6", "7", "8", "9", "10", "J", "Q", "K", "A")
    private val RANKS_52 = listOf("A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K")

    fun evaluateProgress(
        source: HumanEntropySource,
        outcomes: List<Int>,
        targetBits: Int,
    ): ConversionProgress {
        val result = accumulate(source, outcomes, targetBits, extractEntropy = false)
            ?: return ConversionProgress.Invalid
        return if (result.accepted) {
            ConversionProgress.Ready(
                consumedCount = result.consumedCount,
                rejectionTails = result.rejectionTails,
                estimatedEntropyBits = result.estimatedEntropyBits,
                targetBits = targetBits,
            )
        } else {
            ConversionProgress.InProgress(
                consumedCount = result.consumedCount,
                rejectionTails = result.rejectionTails,
                estimatedEntropyBits = result.estimatedEntropyBits,
                targetBits = targetBits,
                minTotalOutcomes = result.minTotalOutcomes,
            )
        }
    }

    fun deriveEntropy(
        source: HumanEntropySource,
        outcomes: List<Int>,
        targetBits: Int,
    ): DerivedEntropy? {
        val result = accumulate(source, outcomes, targetBits, extractEntropy = true) ?: return null
        if (!result.accepted) return null
        val entropyValue = result.entropyValue ?: return null
        return DerivedEntropy(
            consumedCount = result.consumedCount,
            rejectionTails = result.rejectionTails,
            entropyValue = entropyValue,
            entropyBytes = result.entropyBytes,
        )
    }

    fun minRequiredOutcomes(source: HumanEntropySource, targetBits: Int): Int? {
        if (!source.isValid || targetBits <= 0) return null
        val targetRange = BigInteger.ONE.shiftLeft(targetBits)
        return additionalOutcomesNeeded(
            source = source,
            startCount = 0,
            startRange = BigInteger.ONE,
            targetRange = targetRange,
        )
    }

    private fun additionalOutcomesNeeded(
        source: HumanEntropySource,
        startCount: Int,
        startRange: BigInteger,
        targetRange: BigInteger,
    ): Int? {
        var range = startRange
        var added = 0
        val withoutReplacement = source is HumanEntropySource.Cards && !source.withReplacement
        while (range < targetRange) {
            val stepRadix = source.radix - if (withoutReplacement) startCount + added else 0
            if (stepRadix <= 1) return null
            range = range.multiply(BigInteger.valueOf(stepRadix.toLong()))
            added++
        }
        return added
    }

    fun cardRanks(deckSize: CardDeckSize): List<String> = when (deckSize) {
        CardDeckSize.Deck36 -> RANKS_36
        CardDeckSize.Deck52 -> RANKS_52
    }

    fun formatOutcome(source: HumanEntropySource, value: Int): OutcomeLabel = when (source) {
        HumanEntropySource.Coin -> OutcomeLabel(value.toString())
        HumanEntropySource.DieD6,
        is HumanEntropySource.CustomDie,
        -> OutcomeLabel((value + 1).toString())

        HumanEntropySource.DieD16 -> OutcomeLabel(value.toString(16).uppercase())
        is HumanEntropySource.Other -> OutcomeLabel(value.toString())
        is HumanEntropySource.Cards -> formatCardOutcome(source.deckSize, value)
    }

    private fun formatCardOutcome(deckSize: CardDeckSize, cardCode: Int): OutcomeLabel {
        val ranks = cardRanks(deckSize)
        val suits = CardSuit.entries
        val rankIndex = cardCode / suits.size
        val suitIndex = cardCode % suits.size
        if (cardCode !in 0 until deckSize.size || rankIndex !in ranks.indices) {
            return OutcomeLabel(cardCode.toString())
        }
        val suit = suits[suitIndex]
        return OutcomeLabel(text = "${ranks[rankIndex]}${suit.symbol}", isWarm = suit.isWarm)
    }

    private fun accumulate(
        source: HumanEntropySource,
        outcomes: List<Int>,
        targetBits: Int,
        extractEntropy: Boolean,
    ): AccumulationResult? {
        if (!source.isValid || targetBits <= 0 || !areOutcomesValid(source, outcomes)) return null

        val targetRange = BigInteger.ONE.shiftLeft(targetBits)
        var range = BigInteger.ONE
        var value = BigInteger.ZERO
        var rejectionTails = 0
        var estimatedEntropyBits = 0.0
        val drawn = if (source is HumanEntropySource.Cards && !source.withReplacement) {
            BooleanArray(source.radix)
        } else {
            null
        }

        for ((index, rawDigit) in outcomes.withIndex()) {
            val stepRadix = source.radix - if (drawn != null) index else 0
            val digit = nextDigit(rawDigit, drawn)
            val radixBig = BigInteger.valueOf(stepRadix.toLong())
            range = range.multiply(radixBig)
            value = value.multiply(radixBig).add(BigInteger.valueOf(digit.toLong()))
            estimatedEntropyBits += log2(stepRadix.toDouble())

            if (range >= targetRange) {
                val acceptanceLimit = range.divide(targetRange).multiply(targetRange)
                if (value < acceptanceLimit) {
                    return buildAcceptedResult(
                        consumedCount = index + 1,
                        rejectionTails = rejectionTails,
                        estimatedEntropyBits = estimatedEntropyBits,
                        value = value,
                        targetRange = targetRange,
                        targetBits = targetBits,
                        extractEntropy = extractEntropy,
                    )
                }
                range = range.subtract(acceptanceLimit)
                value = value.subtract(acceptanceLimit)
                rejectionTails++
            }
        }

        val minTotalOutcomes = additionalOutcomesNeeded(
            source = source,
            startCount = outcomes.size,
            startRange = range,
            targetRange = targetRange,
        )?.let { outcomes.size + it }

        return AccumulationResult(
            accepted = false,
            consumedCount = outcomes.size,
            rejectionTails = rejectionTails,
            estimatedEntropyBits = estimatedEntropyBits,
            minTotalOutcomes = minTotalOutcomes,
            entropyValue = null,
            entropyBytes = null,
        )
    }

    private fun areOutcomesValid(source: HumanEntropySource, outcomes: List<Int>): Boolean {
        val radix = source.radix
        if (source is HumanEntropySource.Cards && !source.withReplacement) {
            if (outcomes.size > radix) return false
            val seen = BooleanArray(radix)
            for (card in outcomes) {
                if (card !in 0 until radix || seen[card]) return false
                seen[card] = true
            }
            return true
        }
        return outcomes.all { it in 0 until radix }
    }

    private fun nextDigit(rawDigit: Int, drawn: BooleanArray?): Int {
        if (drawn == null) return rawDigit
        var digit = 0
        for (i in 0 until rawDigit) {
            if (!drawn[i]) digit++
        }
        drawn[rawDigit] = true
        return digit
    }

    private fun buildAcceptedResult(
        consumedCount: Int,
        rejectionTails: Int,
        estimatedEntropyBits: Double,
        value: BigInteger,
        targetRange: BigInteger,
        targetBits: Int,
        extractEntropy: Boolean,
    ): AccumulationResult {
        if (!extractEntropy) {
            return AccumulationResult(
                accepted = true,
                consumedCount = consumedCount,
                rejectionTails = rejectionTails,
                estimatedEntropyBits = estimatedEntropyBits,
                entropyValue = null,
                entropyBytes = null,
            )
        }
        val entropyValue = value.and(targetRange.subtract(BigInteger.ONE))
        val entropyBytes = if (targetBits % 8 == 0) {
            bigIntToBytes(entropyValue, targetBits / 8)
        } else {
            null
        }
        return AccumulationResult(
            accepted = true,
            consumedCount = consumedCount,
            rejectionTails = rejectionTails,
            estimatedEntropyBits = estimatedEntropyBits,
            entropyValue = entropyValue,
            entropyBytes = entropyBytes,
        )
    }

    private fun bigIntToBytes(value: BigInteger, byteLength: Int): ByteArray {
        require(value.signum() >= 0) { "Entropy value must be non-negative" }
        val output = ByteArray(byteLength)
        val raw = value.toByteArray()
        try {
            val srcOffset = if (raw.size > byteLength && raw[0] == 0.toByte()) 1 else 0
            val copyLength = raw.size - srcOffset
            require(copyLength <= byteLength) { "Entropy value exceeds $byteLength bytes" }
            raw.copyInto(
                destination = output,
                destinationOffset = byteLength - copyLength,
                startIndex = srcOffset,
                endIndex = raw.size,
            )
            return output
        } finally {
            raw.fill(0)
        }
    }

    private class AccumulationResult(
        val accepted: Boolean,
        val consumedCount: Int,
        val rejectionTails: Int,
        val estimatedEntropyBits: Double,
        val entropyValue: BigInteger?,
        val entropyBytes: ByteArray?,
        val minTotalOutcomes: Int? = null,
    )
}

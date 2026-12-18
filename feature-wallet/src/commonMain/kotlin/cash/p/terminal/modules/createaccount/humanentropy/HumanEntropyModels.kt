package cash.p.terminal.modules.createaccount.humanentropy

import cash.p.terminal.wallet.data.MnemonicKind
import io.horizontalsystems.hdwalletkit.Mnemonic
import java.math.BigInteger

fun MnemonicKind.toEntropyStrengthOrNull(): Mnemonic.EntropyStrength? = when (this) {
    MnemonicKind.Mnemonic12 -> Mnemonic.EntropyStrength.Default
    MnemonicKind.Mnemonic15 -> Mnemonic.EntropyStrength.Low
    MnemonicKind.Mnemonic18 -> Mnemonic.EntropyStrength.Medium
    MnemonicKind.Mnemonic21 -> Mnemonic.EntropyStrength.High
    MnemonicKind.Mnemonic24 -> Mnemonic.EntropyStrength.VeryHigh
    MnemonicKind.Mnemonic25,
    MnemonicKind.Unknown,
    -> null
}

enum class HumanEntropyMode {
    Physical,
    Password,
}

enum class CardDeckSize(val size: Int) {
    Deck36(36),
    Deck52(52),
}

enum class CardSuit(
    val index: Int,
    val symbol: String,
    val isWarm: Boolean,
) {
    Spades(index = 0, symbol = "♠", isWarm = false),
    Hearts(index = 1, symbol = "♥", isWarm = true),
    Diamonds(index = 2, symbol = "♦", isWarm = true),
    Clubs(index = 3, symbol = "♣", isWarm = false),
    ;

    val textSymbol: String get() = "$symbol\uFE0E"
}

sealed interface HumanEntropySource {
    val isValid: Boolean get() = true
    val radix: Int
    val usesCustomRadix: Boolean get() = false
    val isExactOutcomeCount: Boolean
        get() = isValid &&
            !(this is Cards && !withReplacement) &&
            (radix and (radix - 1)) == 0

    data object Coin : HumanEntropySource {
        override val radix: Int = 2
    }

    data object DieD6 : HumanEntropySource {
        override val radix: Int = 6
    }

    data object DieD16 : HumanEntropySource {
        override val radix: Int = 16
    }

    data class CustomDie(val sides: Int) : HumanEntropySource {
        override val isValid: Boolean get() = sides in MIN_CUSTOM_RADIX..MAX_CUSTOM_RADIX
        override val radix: Int get() = sides
        override val usesCustomRadix: Boolean get() = true
    }

    data class Cards(
        val deckSize: CardDeckSize,
        val withReplacement: Boolean,
    ) : HumanEntropySource {
        override val radix: Int get() = deckSize.size
    }

    data class Other(val outcomesCount: Int) : HumanEntropySource {
        override val isValid: Boolean get() = outcomesCount in MIN_CUSTOM_RADIX..MAX_CUSTOM_RADIX
        override val radix: Int get() = outcomesCount
        override val usesCustomRadix: Boolean get() = true
    }

    companion object {
        const val MIN_CUSTOM_RADIX = 2
        const val MAX_CUSTOM_RADIX = 1000
    }
}

sealed interface ConversionProgress {
    data object Invalid : ConversionProgress

    data class InProgress(
        val consumedCount: Int,
        val rejectionTails: Int,
        val estimatedEntropyBits: Double,
        val targetBits: Int,
        val minTotalOutcomes: Int?,
    ) : ConversionProgress

    data class Ready(
        val consumedCount: Int,
        val rejectionTails: Int,
        val estimatedEntropyBits: Double,
        val targetBits: Int,
    ) : ConversionProgress
}

data class DerivedEntropy(
    val consumedCount: Int,
    val rejectionTails: Int,
    val entropyValue: BigInteger,
    val entropyBytes: ByteArray?,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DerivedEntropy) return false
        return consumedCount == other.consumedCount &&
            rejectionTails == other.rejectionTails &&
            entropyValue == other.entropyValue &&
            entropyBytes.contentEquals(other.entropyBytes)
    }

    override fun hashCode(): Int {
        var result = consumedCount
        result = 31 * result + rejectionTails
        result = 31 * result + entropyValue.hashCode()
        result = 31 * result + (entropyBytes?.contentHashCode() ?: 0)
        return result
    }
}

data class OutcomeLabel(
    val text: String,
    val isWarm: Boolean = false,
)

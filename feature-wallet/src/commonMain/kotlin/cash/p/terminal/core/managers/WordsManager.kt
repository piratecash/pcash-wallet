package cash.p.terminal.core.managers

import cash.p.terminal.core.IWordsManager
import io.horizontalsystems.hdwalletkit.Language
import io.horizontalsystems.hdwalletkit.Mnemonic

class WordsManager(
    private val mnemonic: Mnemonic
) : IWordsManager {

    @Throws
    override fun validateChecksum(words: List<String>) {
        mnemonic.validate(words)
    }

    @Throws
    override fun validateChecksumStrict(words: List<String>) {
        mnemonic.validateStrict(words)
    }

    override fun isWordValid(word: String): Boolean {
        return mnemonic.isWordValid(word, false)
    }

    override fun isWordPartiallyValid(word: String): Boolean {
        return mnemonic.isWordValid(word, true)
    }

    override fun generateWords(count: Int, language: Language): List<String> {
        val strength = Mnemonic.EntropyStrength.fromWordCount(count)
        return mnemonic.generate(strength, language)
    }

    override fun generateWords(entropy: ByteArray, language: Language): List<String> {
        require(entropy.size in setOf(16, 20, 24, 28, 32)) {
            "Unsupported BIP-39 entropy byte length: ${entropy.size}"
        }
        return mnemonic.toMnemonic(entropy, language)
    }
}

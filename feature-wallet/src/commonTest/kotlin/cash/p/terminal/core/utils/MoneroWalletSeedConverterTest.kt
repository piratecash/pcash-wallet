package cash.p.terminal.core.utils

import cash.p.terminal.core.toRawHexString
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.MnemonicSeed
import cash.p.terminal.wallet.normalizeNFKD
import com.m2049r.xmrwallet.util.ledger.Monero
import cash.p.terminal.core.hexToByteArray
import org.bouncycastle.jcajce.provider.digest.Keccak
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.test.assertFailsWith

class MoneroWalletSeedConverterTest {

    private val moneroWordSet by lazy { Monero.ENGLISH_WORDS.toSet() }

    @Test
    fun test12To25Convert() {
        val bip39Seed =
            "meadow tip best belt boss eyebrow control affair eternal piece very shiver".split(" ")
        val expectedLegacySeed0 =
            "tasked eight afraid laboratory tail feline rift reinvest vane cafe bailed foggy dormant paper jigsaw king hazard suture king dapper dummy jolted dating dwindling king"
                .split(" ")
        val expectedLegacySeed1 =
            "palace pairing axes mohawk rekindle excess awful juvenile shipped talent nibs efficient dapper biggest swung fight pact innocent emerge issued titans affair nearby noises emerge"
                .split(" ")

        val legacySeed =
            MoneroWalletSeedConverter.getLegacySeedFromBip39(bip39Seed, accountIndex = 0)
        assertEquals(expectedLegacySeed0, legacySeed)

        val legacySeed1 =
            MoneroWalletSeedConverter.getLegacySeedFromBip39(bip39Seed, accountIndex = 1)
        assertEquals(expectedLegacySeed1, legacySeed1)
    }

    // Spend key matches the Ledger Monero app's spend public key 482a8e14...7da8 for this phrase.
    @Test
    fun getLegacySeed_ledgerMnemonic_matchesLedgerDeviceKeys() {
        val keys = MoneroWalletSeedConverter.getSecretKeys(
            MoneroWalletSeedConverter.getLegacySeed(AccountType.Mnemonic(LEDGER_PHRASE, "", MnemonicScheme.Ledger))
        )

        assertEquals("3ace114560d3b7c33741634e77f5ba49212cd5dc1c7c6121762e3d3fe3e56208", keys.spendKey)
        assertEquals("6c452da83f0f3c5e84c0466e8f2aa64824d85b97a499df1df4e0d0534456a30c", keys.viewKey)
    }

    @Test
    fun getLegacySeed_standardMnemonic_keepsPcashSpendKey() {
        val keys = MoneroWalletSeedConverter.getSecretKeys(
            MoneroWalletSeedConverter.getLegacySeed(AccountType.Mnemonic(LEDGER_PHRASE, "", MnemonicScheme.Standard))
        )

        assertEquals("ce9d88328ebbf8abb21879df06001a5ab196f91efdb2aed9a23af63e480c4d01", keys.spendKey)
    }

    @Test
    fun getLegacySeedFromSeed_trezorMnemonic12_matchesTrezorWatchKeys() {
        val seed = MnemonicSeed.derive(
            "alcohol woman abuse must during monitor noble actual mixed trade anger aisle".split(" ")
        )

        val viewKeys = (0..2).map { account ->
            val legacySeed = MoneroWalletSeedConverter.getLegacySeedFromSeed(seed, accountIndex = account)
            MoneroWalletSeedConverter.getSecretKeys(legacySeed).viewKey
        }

        assertEquals(
            listOf(
                "8722520a581e2a50cc1adab4a1692401effd37b0d63b9d9b60fd7f34ea2b950e",
                "1f70b7d9e86c11b7a5bee883b75c43d6be189c8f812726ea1ecd94b06bb7db04",
                "e0671fbed2c9231fe4f286962862813a4a4d153c793bf5d0e3742119723f3000",
            ),
            viewKeys
        )
    }

    @Test
    fun getSecretKeys_knownLegacySeed_returnsGoldenKeys() {
        val keys = MoneroWalletSeedConverter.getSecretKeys(MoneroGoldenSeeds.SEED_0)

        assertEquals(MoneroGoldenSeeds.SPEND_KEY_0, keys.spendKey)
        assertEquals(MoneroGoldenSeeds.VIEW_KEY_0, keys.viewKey)
    }

    @Test
    fun getSecretKeys_secondLegacySeed_returnsItsOwnGoldenKeys() {
        val keys = MoneroWalletSeedConverter.getSecretKeys(MoneroGoldenSeeds.SEED_1)

        assertEquals(MoneroGoldenSeeds.SPEND_KEY_1, keys.spendKey)
        assertEquals(MoneroGoldenSeeds.VIEW_KEY_1, keys.viewKey)
    }

    @Test
    fun getSecretKeys_seedProducedByEncoder_roundTripsSpendKey() {
        val scalars = List(4) { n ->
            MoneroWalletSeedConverter.reduceECKey(ByteArray(32) { (it * 7 + n * 31 + 1).toByte() })
        }

        scalars.forEach { scalar ->
            val keys = MoneroWalletSeedConverter.getSecretKeys(
                MoneroWalletSeedConverter.encodePhrase(scalar)
            )

            assertEquals(scalar.toRawHexString(), keys.spendKey)
        }
    }

    @Test
    fun getSecretKeys_nonCanonicalScalar_reducesLikeNative() {
        // ed25519 group order + 1: native stores the reduced scalar 1 and hashes THAT,
        // not the decoded bytes — hashing the unreduced bytes yields a different view key.
        val seed = MoneroWalletSeedConverter.encodePhrase(ORDER_PLUS_ONE.hexToByteArray())

        val keys = MoneroWalletSeedConverter.getSecretKeys(seed)

        assertEquals(SCALAR_ONE, keys.spendKey)
        assertEquals(VIEW_KEY_OF_SCALAR_ONE, keys.viewKey)
    }

    @Test
    fun getSecretKeys_validSeed_viewKeyIsReducedKeccakOfSpendKey() {
        val keys = MoneroWalletSeedConverter.getSecretKeys(MoneroGoldenSeeds.SEED_0)

        val expectedViewKey = MoneroWalletSeedConverter
            .reduceECKey(Keccak.Digest256().digest(keys.spendKey.hexToByteArray()))
            .toRawHexString()
        assertEquals(expectedViewKey, keys.viewKey)
    }

    @Test
    fun getSecretKeys_uppercaseAndPaddedWords_normalizesInput() {
        val messySeed = MoneroGoldenSeeds.SEED_0.map { " ${it.uppercase()} " }

        val keys = MoneroWalletSeedConverter.getSecretKeys(messySeed)

        assertEquals(MoneroGoldenSeeds.SPEND_KEY_0, keys.spendKey)
    }

    @Test
    fun getSecretKeys_wrongWordCount_throws() {
        assertFailsWith<IllegalArgumentException> {
            MoneroWalletSeedConverter.getSecretKeys(MoneroGoldenSeeds.SEED_0.dropLast(1))
        }
    }

    @Test
    fun getSecretKeys_wordOutsideWordlist_throws() {
        val unknownWordSeed = listOf("zzzznotaword") + MoneroGoldenSeeds.SEED_0.drop(1)

        assertFailsWith<IllegalArgumentException> {
            MoneroWalletSeedConverter.getSecretKeys(unknownWordSeed)
        }
    }

    @Test
    fun getSecretKeys_invalidChecksum_throws() {
        val brokenChecksumSeed = MoneroGoldenSeeds.SEED_0.dropLast(1) + "abbey"

        assertFailsWith<IllegalArgumentException> {
            MoneroWalletSeedConverter.getSecretKeys(brokenChecksumSeed)
        }
    }

    @Test
    fun getSecretKeys_wordGroupOutOfRange_throws() {
        // Highest reachable triple decodes to 4_298_942_375, above the 32-bit group limit.
        val words = Monero.ENGLISH_WORDS
        val payload = listOf(words[1625], words[1624], words[1623]) + List(21) { words[0] }
        val seed = payload + MoneroWalletSeedConverter.checksumWord(payload)

        assertFailsWith<IllegalArgumentException> {
            MoneroWalletSeedConverter.getSecretKeys(seed)
        }
    }

    // ==================== Non-English BIP39 input fixtures (#8) ====================
    //
    // BIP39 all-zero entropy 12-word fixtures (canonical "all zeros" mnemonic per language):
    // 11 × wordlist[0] + wordlist[3] (checksum index for entropy=0x00*16 is 3, since
    // SHA256(0x00*16)[0] = 0x37 = 0b00110111, top 4 bits = 0b0011 = 3).
    //
    // These tests verify the conversion is BIP39-language-agnostic on the input side and
    // always produces deterministic output drawn from the Monero English wordlist.

    @Test
    fun getLegacySeedFromBip39_japaneseAllZeroEntropy_producesValidMoneroSeed() {
        val input = (List(11) { "あいこくしん" } + "あおぞら").map { it.normalizeNFKD() }

        val moneroSeed = MoneroWalletSeedConverter.getLegacySeedFromBip39(input, accountIndex = 0)

        assertMoneroSeedShape(moneroSeed)
    }

    @Test
    fun getLegacySeedFromBip39_simplifiedChineseAllZeroEntropy_producesValidMoneroSeed() {
        val input = (List(11) { "的" } + "在").map { it.normalizeNFKD() }

        val moneroSeed = MoneroWalletSeedConverter.getLegacySeedFromBip39(input, accountIndex = 0)

        assertMoneroSeedShape(moneroSeed)
    }

    @Test
    fun getLegacySeedFromBip39_koreanAllZeroEntropy_producesValidMoneroSeed() {
        val input = (List(11) { "가격" } + "가능").map { it.normalizeNFKD() }

        val moneroSeed = MoneroWalletSeedConverter.getLegacySeedFromBip39(input, accountIndex = 0)

        assertMoneroSeedShape(moneroSeed)
    }

    @Test
    fun getLegacySeedFromBip39_spanishAllZeroEntropy_producesValidMoneroSeed() {
        val input = (List(11) { "ábaco" } + "abierto").map { it.normalizeNFKD() }

        val moneroSeed = MoneroWalletSeedConverter.getLegacySeedFromBip39(input, accountIndex = 0)

        assertMoneroSeedShape(moneroSeed)
    }

    @Test
    fun getLegacySeedFromBip39_japaneseInput_isDeterministic() {
        val input = (List(11) { "あいこくしん" } + "あおぞら").map { it.normalizeNFKD() }

        val first = MoneroWalletSeedConverter.getLegacySeedFromBip39(input, accountIndex = 0)
        val second = MoneroWalletSeedConverter.getLegacySeedFromBip39(input, accountIndex = 0)

        assertEquals("Same input must produce same output", first, second)
    }

    @Test
    fun getLegacySeedFromBip39_differentLanguages_produceDifferentMoneroSeeds() {
        // Different BIP39 wordlists encoding "all-zero entropy" intentionally produce
        // different bytes through PBKDF2 — they are different mnemonic sentences.
        val englishInput = (List(11) { "abandon" } + "about").map { it.normalizeNFKD() }
        val japaneseInput = (List(11) { "あいこくしん" } + "あおぞら").map { it.normalizeNFKD() }

        val englishSeed =
            MoneroWalletSeedConverter.getLegacySeedFromBip39(englishInput, accountIndex = 0)
        val japaneseSeed =
            MoneroWalletSeedConverter.getLegacySeedFromBip39(japaneseInput, accountIndex = 0)

        assertTrue(
            "Different BIP39 languages must yield different Monero seeds",
            englishSeed != japaneseSeed
        )
    }

    @Test
    fun getLegacySeedFromBip39_precomposedAndDecomposedSpanish_produceSameSeed() {
        // BIP39 spec mandates NFKD on the mnemonic before PBKDF2. After NFKD,
        // precomposed "á" (U+00E1) and decomposed "a" + COMBINING ACUTE (U+0301) must
        // collapse to identical bytes — otherwise users with different keyboard inputs
        // would silently land on different wallets.
        val precomposedAcute = "á"             // á
        val decomposedAcute = "á"             // a + ◌́
        check(precomposedAcute != decomposedAcute) {
            "Test inputs must differ before NFKD"
        }

        val precomposed = (List(11) { "${precomposedAcute}baco" } + "abierto")
            .map { it.normalizeNFKD() }
        val decomposed = (List(11) { "${decomposedAcute}baco" } + "abierto")
            .map { it.normalizeNFKD() }

        val seedFromPrecomposed =
            MoneroWalletSeedConverter.getLegacySeedFromBip39(precomposed, accountIndex = 0)
        val seedFromDecomposed =
            MoneroWalletSeedConverter.getLegacySeedFromBip39(decomposed, accountIndex = 0)

        assertEquals(
            "Precomposed and decomposed Spanish input must yield the same Monero seed",
            seedFromPrecomposed,
            seedFromDecomposed
        )
    }

    @Test
    fun getLegacySeedFromBip39_unnormalizedStoredInput_preservesOriginalBytes() {
        val precomposed = List(11) { "ábaco" } + "abierto"
        val decomposed = List(11) { "ábaco" } + "abierto"

        val seedFromPrecomposed =
            MoneroWalletSeedConverter.getLegacySeedFromBip39(precomposed, accountIndex = 0)
        val seedFromDecomposed =
            MoneroWalletSeedConverter.getLegacySeedFromBip39(decomposed, accountIndex = 0)

        assertNotEquals(
            "Non-standard stored input must retain its legacy derivation",
            seedFromPrecomposed,
            seedFromDecomposed
        )
    }

    private companion object {
        const val ORDER_PLUS_ONE =
            "eed3f55c1a631258d69cf7a2def9de1400000000000000000000000000000010"
        const val SCALAR_ONE =
            "0100000000000000000000000000000000000000000000000000000000000000"
        const val VIEW_KEY_OF_SCALAR_ONE =
            "06c0f15cce848179f575821411bac9878ec4f8e5bc173827ba75cb10a63a9605"
        val LEDGER_PHRASE = ("glory promote mansion idle axis finger extra february uncover one trip resource " +
                "lawn turtle enact monster seven myth punch hobby comfort wild raise skin").split(" ")
    }

    private fun assertMoneroSeedShape(moneroSeed: List<String>) {
        assertEquals("Monero seed must have exactly 25 words", 25, moneroSeed.size)
        moneroSeed.forEach { word ->
            assertTrue(
                "Word '$word' must be in Monero English wordlist",
                word in moneroWordSet
            )
        }
    }
}

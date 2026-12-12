package cash.p.terminal.core.managers

import java.security.SecureRandom
import cash.p.terminal.wallet.slip39.Slip39Shamir
import io.horizontalsystems.hdwalletkit.Language
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import cash.p.terminal.wallet.MnemonicScheme
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Test helper extension - not in production code
private val SeedPhraseQrCrypto.DecryptedSeed.isMonero: Boolean
    get() = words.size == 25 && height != null

class SeedPhraseQrCryptoTest {

    private lateinit var crypto: SeedPhraseQrCrypto
    private lateinit var timePasswordProvider: TimePasswordProvider

    @Before
    fun setup() {
        // Use real TimePasswordProvider for most tests
        timePasswordProvider = TimePasswordProvider()
        crypto = SeedPhraseQrCrypto(timePasswordProvider)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    // Test data
    private val words12 =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about".split(" ")
    private val words15 =
        ("abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon " +
                "abandon address").split(" ")
    private val words18 =
        ("abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon " +
                "abandon abandon abandon abandon agent").split(" ")
    private val words21 =
        ("abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon " +
                "abandon abandon abandon abandon abandon abandon abandon art").split(" ")
    private val words24 =
        ("abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon " +
                "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon art").split(" ")
    private val words25Monero =
        ("tavern total bail plutonium faked faster beneath reinvest syndrome dagger " +
                "razor nobody acoustic tubes people germs myriad next victim sipped oasis dagger razor acoustic " +
                "acoustic").split(" ")

    // Non-English BIP39 fixtures (all-zero entropy: word[0]*11 + word[3] of each language wordlist)
    private val wordsJapanese12 = List(11) { "あいこくしん" } + "あおぞら"
    private val wordsSimplifiedChinese12 = List(11) { "的" } + "在"
    private val wordsKorean12 = List(11) { "가격" } + "가능"
    private val wordsSpanish12 = List(11) { "ábaco" } + "abierto"

    // Traditional-Chinese-only chars: 這 (index 9 in TC, the SC equivalent is 这)
    private val wordsTraditionalChinese12 = List(11) { "的" } + "這"
    private val wordsFrench12 = List(11) { "abaisser" } + "abeille"
    private val entropy128 = ByteArray(16)

    // ==================== BIP39 Encryption/Decryption Tests ====================

    @Test
    fun `encrypt and decrypt 12 word seed without passphrase`() {
        val encrypted = crypto.encrypt(words12, "")
        assertTrue(encrypted.startsWith(SeedPhraseQrCrypto.QR_PREFIX))

        val result = crypto.decrypt(encrypted)
        assertTrue(result.isSuccess)

        val decrypted = result.getOrNull()
        assertNotNull(decrypted)
        assertEquals(words12, decrypted!!.words)
        assertEquals("", decrypted.passphrase)
        assertNull(decrypted.height)
        assertFalse(decrypted.isMonero)
    }

    @Test
    fun `encrypt and decrypt 12 word seed with passphrase`() {
        val passphrase = "mySecretPassphrase123"
        val encrypted = crypto.encrypt(words12, passphrase)

        val result = crypto.decrypt(encrypted)
        assertTrue(result.isSuccess)

        val decrypted = result.getOrNull()!!
        assertEquals(words12, decrypted.words)
        assertEquals(passphrase, decrypted.passphrase)
        assertNull(decrypted.height)
        assertFalse(decrypted.isMonero)
    }

    @Test
    fun `encrypt and decrypt 15 word seed`() {
        val encrypted = crypto.encrypt(words15, "")
        val result = crypto.decrypt(encrypted)

        assertTrue(result.isSuccess)
        assertEquals(words15, result.getOrNull()!!.words)
    }

    @Test
    fun `encrypt and decrypt 18 word seed`() {
        val encrypted = crypto.encrypt(words18, "")
        val result = crypto.decrypt(encrypted)

        assertTrue(result.isSuccess)
        assertEquals(words18, result.getOrNull()!!.words)
    }

    @Test
    fun `encrypt and decrypt 21 word seed`() {
        val encrypted = crypto.encrypt(words21, "")
        val result = crypto.decrypt(encrypted)

        assertTrue(result.isSuccess)
        assertEquals(words21, result.getOrNull()!!.words)
    }

    @Test
    fun `encrypt and decrypt 24 word seed`() {
        val encrypted = crypto.encrypt(words24, "")
        val result = crypto.decrypt(encrypted)

        assertTrue(result.isSuccess)
        assertEquals(words24, result.getOrNull()!!.words)
    }

    // ==================== Monero (25 words) Tests ====================

    @Test
    fun `encrypt and decrypt 25 word Monero seed with height`() {
        val height = 2500000L
        val encrypted = crypto.encrypt(words25Monero, "", height)

        assertTrue(encrypted.startsWith(SeedPhraseQrCrypto.QR_PREFIX))

        val result = crypto.decrypt(encrypted)
        assertTrue(result.isSuccess)

        val decrypted = result.getOrNull()!!
        assertEquals(words25Monero, decrypted.words)
        assertEquals("", decrypted.passphrase)
        assertEquals(height, decrypted.height)
        assertTrue(decrypted.isMonero)
    }

    @Test
    fun `25 word seed without height fails decryption`() {
        // Encrypt without height (simulating old format or error)
        val encrypted = crypto.encrypt(words25Monero, "", null)

        val result = crypto.decrypt(encrypted)
        // Should fail because 25 words require height
        assertTrue(result.isFailure)
    }

    @Test
    fun `Monero seed with zero height`() {
        val height = 0L
        val encrypted = crypto.encrypt(words25Monero, "", height)

        val result = crypto.decrypt(encrypted)
        assertTrue(result.isSuccess)

        val decrypted = result.getOrNull()!!
        assertEquals(height, decrypted.height)
    }

    @Test
    fun `Monero seed with large height`() {
        val height = 9999999999L
        val encrypted = crypto.encrypt(words25Monero, "", height)

        val result = crypto.decrypt(encrypted)
        assertTrue(result.isSuccess)
        assertEquals(height, result.getOrNull()!!.height)
    }

    // ==================== QR Format Tests ====================

    @Test
    fun `encrypted string has correct prefix`() {
        val encrypted = crypto.encrypt(words12, "")
        assertTrue(encrypted.startsWith("seed:"))
    }

    @Test
    fun `decrypt fails for invalid prefix`() {
        val invalidQr = "invalid:somebase64data"
        val result = crypto.decrypt(invalidQr)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `decrypt fails for empty string`() {
        val result = crypto.decrypt("")
        assertTrue(result.isFailure)
    }

    @Test
    fun `decrypt fails for prefix only`() {
        val result = crypto.decrypt("seed:")
        assertTrue(result.isFailure)
    }

    @Test
    fun `decrypt fails for invalid base64`() {
        val result = crypto.decrypt("seed:not-valid-base64!!!")
        assertTrue(result.isFailure)
    }

    // ==================== Error Type Discrimination ====================

    @Test
    fun decrypt_invalidPrefix_returnsInvalidFormatError() {
        val result = crypto.decrypt("invalid:somebase64data")

        assertTrue(
            "Wrong prefix is a format problem, not an expired-key problem",
            result.exceptionOrNull() is SeedPhraseQrCrypto.QrDecodeError.InvalidFormat
        )
    }

    @Test
    fun decrypt_invalidBase64_returnsInvalidFormatError() {
        val result = crypto.decrypt("seed:not-valid-base64!!!")

        assertTrue(
            result.exceptionOrNull() is SeedPhraseQrCrypto.QrDecodeError.InvalidFormat
        )
    }

    @Test
    fun decrypt_truncatedData_returnsInvalidFormatError() {
        // 5 bytes -> base64 -> way too short to contain IV (16 bytes) + ciphertext
        val tinyPayload = Base64.getEncoder().encodeToString(ByteArray(5))
        val result = crypto.decrypt("seed:$tinyPayload")

        assertTrue(
            result.exceptionOrNull() is SeedPhraseQrCrypto.QrDecodeError.InvalidFormat
        )
    }

    @Test
    fun decrypt_validFormatButGarbageCiphertext_returnsDecryptFailedError() {
        // Format check passes (16-byte IV + 1+ bytes), but cipher key is wrong
        // for any time offset, so we exhaust all offsets and report decrypt failure.
        val randomBytes = ByteArray(32)
        java.util.Random(42).nextBytes(randomBytes)
        val payload = Base64.getEncoder().encodeToString(randomBytes)
        val result = crypto.decrypt("seed:$payload")

        assertTrue(
            "Garbage ciphertext is a decrypt failure, not a format failure",
            result.exceptionOrNull() is SeedPhraseQrCrypto.QrDecodeError.DecryptFailed
        )
    }

    // ==================== Passphrase Edge Cases ====================

    @Test
    fun `passphrase with special characters`() {
        val passphrase = "p@ss!w0rd#\$%^&*()"
        val encrypted = crypto.encrypt(words12, passphrase)

        val result = crypto.decrypt(encrypted)
        assertTrue(result.isSuccess)
        assertEquals(passphrase, result.getOrNull()!!.passphrase)
    }

    @Test
    fun `passphrase with unicode characters`() {
        val passphrase = "密码пароль🔐"
        val encrypted = crypto.encrypt(words12, passphrase)

        val result = crypto.decrypt(encrypted)
        assertTrue(result.isSuccess)
        assertEquals(passphrase, result.getOrNull()!!.passphrase)
    }

    @Test
    fun `passphrase containing delimiter character`() {
        // The delimiter is @, test that it's handled correctly
        val passphrase = "user@domain.com"
        val encrypted = crypto.encrypt(words12, passphrase)

        val result = crypto.decrypt(encrypted)
        assertTrue(result.isSuccess)
        assertEquals(passphrase, result.getOrNull()!!.passphrase)
    }

    @Test
    fun `passphrase containing height delimiter`() {
        // The height delimiter is |, test that it's handled correctly in passphrase
        val passphrase = "test|pipe|characters"
        val encrypted = crypto.encrypt(words12, passphrase)

        val result = crypto.decrypt(encrypted)
        assertTrue(result.isSuccess)
        assertEquals(passphrase, result.getOrNull()!!.passphrase)
    }

    // ==================== Encryption Uniqueness Tests ====================

    @Test
    fun `same input produces different encrypted outputs due to random IV`() {
        val encrypted1 = crypto.encrypt(words12, "")
        val encrypted2 = crypto.encrypt(words12, "")

        // Different IVs should produce different ciphertexts
        assertTrue(encrypted1 != encrypted2)

        // But both should decrypt to the same value
        val decrypted1 = crypto.decrypt(encrypted1).getOrNull()!!
        val decrypted2 = crypto.decrypt(encrypted2).getOrNull()!!

        assertEquals(decrypted1.words, decrypted2.words)
        assertEquals(decrypted1.passphrase, decrypted2.passphrase)
    }

    // ==================== Invalid Word Count Tests ====================

    @Test
    fun `decrypt fails for 11 words`() {
        val words11 = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about".split(" ")
        val encrypted = crypto.encrypt(words11, "")
        val result = crypto.decrypt(encrypted)
        assertTrue(result.isFailure)
    }

    @Test
    fun `decrypt fails for 13 words`() {
        val words13 =
            "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
                .split(" ")
        val encrypted = crypto.encrypt(words13, "")
        val result = crypto.decrypt(encrypted)
        assertTrue(result.isFailure)
    }

    @Test
    fun `decrypt fails for 26 words`() {
        val words26 = (words25Monero + listOf("extra")).toList()
        val encrypted = crypto.encrypt(words26, "", 100L)
        val result = crypto.decrypt(encrypted)
        assertTrue(result.isFailure)
    }

    // ==================== Time-Based Validity Tests ====================

    /**
     * Creates a SeedPhraseQrCrypto with a mocked TimePasswordProvider.
     * The mock simulates time offsets by returning different passwords.
     *
     * @param encryptOffset The hour offset to use during encryption
     * @param decryptOffset The hour offset to use during decryption (simulates "current" time)
     */
    private fun createCryptoWithTimeOffset(
        encryptOffset: Int,
        decryptOffset: Int
    ): Pair<SeedPhraseQrCrypto, SeedPhraseQrCrypto> {
        val realProvider = TimePasswordProvider()
        val basePassword = realProvider.generateTimePassword(0)

        // Encryption provider - returns password at encryptOffset
        val encryptProvider = mockk<TimePasswordProvider>()
        every { encryptProvider.generateTimePassword(any()) } answers {
            val requestedOffset = firstArg<Int>()
            realProvider.generateTimePassword(encryptOffset + requestedOffset)
        }

        // Decryption provider - returns password at decryptOffset
        val decryptProvider = mockk<TimePasswordProvider>()
        every { decryptProvider.generateTimePassword(any()) } answers {
            val requestedOffset = firstArg<Int>()
            realProvider.generateTimePassword(decryptOffset + requestedOffset)
        }

        return SeedPhraseQrCrypto(encryptProvider) to SeedPhraseQrCrypto(decryptProvider)
    }

    @Test
    fun `decrypt succeeds for QR encrypted at current hour`() {
        val (encryptCrypto, decryptCrypto) = createCryptoWithTimeOffset(0, 0)

        val encrypted = encryptCrypto.encrypt(words12, "")
        val result = decryptCrypto.decrypt(encrypted)

        assertTrue("Decrypt should succeed for current hour", result.isSuccess)
        assertEquals(words12, result.getOrNull()!!.words)
    }

    @Test
    fun `decrypt succeeds for QR encrypted 1 hour ago`() {
        // Encrypt at hour -1, decrypt at hour 0
        val (encryptCrypto, decryptCrypto) = createCryptoWithTimeOffset(-1, 0)

        val encrypted = encryptCrypto.encrypt(words12, "")
        val result = decryptCrypto.decrypt(encrypted)

        assertTrue("Decrypt should succeed for -1 hour", result.isSuccess)
        assertEquals(words12, result.getOrNull()!!.words)
    }

    @Test
    fun `decrypt succeeds for QR encrypted 1 hour in future`() {
        // Encrypt at hour +1, decrypt at hour 0
        val (encryptCrypto, decryptCrypto) = createCryptoWithTimeOffset(+1, 0)

        val encrypted = encryptCrypto.encrypt(words12, "")
        val result = decryptCrypto.decrypt(encrypted)

        assertTrue("Decrypt should succeed for +1 hour", result.isSuccess)
        assertEquals(words12, result.getOrNull()!!.words)
    }

    @Test
    fun `decrypt fails for QR encrypted 2 hours ago`() {
        // Encrypt at hour -2, decrypt at hour 0
        val (encryptCrypto, decryptCrypto) = createCryptoWithTimeOffset(-2, 0)

        val encrypted = encryptCrypto.encrypt(words12, "")
        val result = decryptCrypto.decrypt(encrypted)

        assertTrue("Decrypt should fail for -2 hours (expired)", result.isFailure)
    }

    @Test
    fun `decrypt fails for QR encrypted 2 hours in future`() {
        // Encrypt at hour +2, decrypt at hour 0
        val (encryptCrypto, decryptCrypto) = createCryptoWithTimeOffset(+2, 0)

        val encrypted = encryptCrypto.encrypt(words12, "")
        val result = decryptCrypto.decrypt(encrypted)

        assertTrue("Decrypt should fail for +2 hours (not yet valid)", result.isFailure)
    }

    @Test
    fun `decrypt fails for QR encrypted 3 hours ago`() {
        val (encryptCrypto, decryptCrypto) = createCryptoWithTimeOffset(-3, 0)

        val encrypted = encryptCrypto.encrypt(words12, "")
        val result = decryptCrypto.decrypt(encrypted)

        assertTrue("Decrypt should fail for -3 hours (expired)", result.isFailure)
    }

    @Test
    fun `decrypt fails for QR encrypted 24 hours ago`() {
        val (encryptCrypto, decryptCrypto) = createCryptoWithTimeOffset(-24, 0)

        val encrypted = encryptCrypto.encrypt(words12, "")
        val result = decryptCrypto.decrypt(encrypted)

        assertTrue("Decrypt should fail for -24 hours (expired)", result.isFailure)
    }

    @Test
    fun `time-based validation works for Monero seeds too`() {
        // Encrypt Monero seed 1 hour ago - should work
        val (encryptValid, decryptValid) = createCryptoWithTimeOffset(-1, 0)
        val encryptedValid = encryptValid.encrypt(words25Monero, "", 2500000L)
        val resultValid = decryptValid.decrypt(encryptedValid)

        assertTrue("Monero seed from -1 hour should decrypt", resultValid.isSuccess)
        assertTrue(resultValid.getOrNull()!!.isMonero)

        // Encrypt Monero seed 2 hours ago - should fail
        val (encryptExpired, decryptExpired) = createCryptoWithTimeOffset(-2, 0)
        val encryptedExpired = encryptExpired.encrypt(words25Monero, "", 2500000L)
        val resultExpired = decryptExpired.decrypt(encryptedExpired)

        assertTrue("Monero seed from -2 hours should fail", resultExpired.isFailure)
    }

    // ==================== Non-English BIP39 round-trip (#1, #9) ====================

    @Test
    fun encryptAndDecrypt_eachBip39Language_roundTripsWordsAndLanguage() {
        val mnemonic = Mnemonic()

        Language.entries.forEach { language ->
            val words = mnemonic.toMnemonic(entropy128, language)
            val encrypted = crypto.encrypt(words, "", language = language)

            val decrypted = crypto.decrypt(encrypted).getOrNull()
                ?: error("Decrypt must succeed for $language")
            assertEquals("Words must round-trip for $language", words, decrypted.words)
            assertEquals("Language must round-trip for $language", language, decrypted.language)
        }
    }

    @Test
    fun encryptAndDecrypt_japaneseSeed_roundTripsCorrectly() {
        val encrypted = crypto.encrypt(wordsJapanese12, "")

        val result = crypto.decrypt(encrypted)
        assertTrue("Japanese 12-word seed must decrypt", result.isSuccess)
        assertEquals(wordsJapanese12, result.getOrNull()!!.words)
    }

    @Test
    fun encryptAndDecrypt_simplifiedChineseSeed_roundTripsCorrectly() {
        val encrypted = crypto.encrypt(wordsSimplifiedChinese12, "")

        val result = crypto.decrypt(encrypted)
        assertTrue("Simplified Chinese 12-word seed must decrypt", result.isSuccess)
        assertEquals(wordsSimplifiedChinese12, result.getOrNull()!!.words)
    }

    @Test
    fun encryptAndDecrypt_koreanSeed_roundTripsCorrectly() {
        val encrypted = crypto.encrypt(wordsKorean12, "")

        val result = crypto.decrypt(encrypted)
        assertTrue("Korean 12-word seed must decrypt", result.isSuccess)
        assertEquals(wordsKorean12, result.getOrNull()!!.words)
    }

    @Test
    fun encryptAndDecrypt_traditionalChineseSeed_roundTripsCorrectly() {
        val encrypted = crypto.encrypt(wordsTraditionalChinese12, "")

        val result = crypto.decrypt(encrypted)
        assertTrue("Traditional Chinese 12-word seed must decrypt", result.isSuccess)
        assertEquals(wordsTraditionalChinese12, result.getOrNull()!!.words)
    }

    @Test
    fun encryptAndDecrypt_traditionalChineseWithLanguageHint_preservesLanguage() {
        val encrypted = crypto.encrypt(
            wordsTraditionalChinese12,
            "",
            language = Language.TraditionalChinese
        )

        val decrypted = crypto.decrypt(encrypted).getOrNull()
            ?: error("Decrypt must succeed")
        assertEquals(wordsTraditionalChinese12, decrypted.words)
        assertEquals(Language.TraditionalChinese, decrypted.language)
    }

    @Test
    fun encryptAndDecrypt_frenchSeed_roundTripsCorrectly() {
        val encrypted = crypto.encrypt(wordsFrench12, "")

        val result = crypto.decrypt(encrypted)
        assertTrue("French 12-word seed must decrypt", result.isSuccess)
        assertEquals(wordsFrench12, result.getOrNull()!!.words)
    }

    @Test
    fun encryptAndDecrypt_spanishSeed_roundTripsCorrectly() {
        val encrypted = crypto.encrypt(wordsSpanish12, "")

        val result = crypto.decrypt(encrypted)
        assertTrue("Spanish 12-word seed (Latin diacritics) must decrypt", result.isSuccess)
        assertEquals(wordsSpanish12, result.getOrNull()!!.words)
    }

    // ==================== Language field (#3, JSON v2) ====================

    @Test
    fun encryptAndDecrypt_v2WithLanguage_preservesLanguage() {
        val encrypted = crypto.encrypt(wordsJapanese12, "", language = Language.Japanese)

        val result = crypto.decrypt(encrypted)
        assertTrue(result.isSuccess)
        val decrypted = result.getOrNull()!!
        assertEquals(wordsJapanese12, decrypted.words)
        assertEquals(Language.Japanese, decrypted.language)
    }

    @Test
    fun encryptAndDecrypt_v2WithoutLanguage_languageIsNull() {
        val encrypted = crypto.encrypt(words12, "")

        val result = crypto.decrypt(encrypted)
        assertTrue(result.isSuccess)
        assertNull(
            "Language must be null when caller did not pass one",
            result.getOrNull()!!.language
        )
    }

    @Test
    fun encryptAndDecrypt_v2MoneroWithLanguage_preservesAllFields() {
        // Monero seeds are always English, but verify language field round-trips alongside height
        val encrypted =
            crypto.encrypt(words25Monero, "pass", 2500000L, language = Language.English)

        val result = crypto.decrypt(encrypted)
        assertTrue(result.isSuccess)
        val decrypted = result.getOrNull()!!
        assertEquals(words25Monero, decrypted.words)
        assertEquals("pass", decrypted.passphrase)
        assertEquals(2500000L, decrypted.height)
        assertEquals(Language.English, decrypted.language)
    }

    // ==================== Legacy format backward compat (#4) ====================

    @Test
    fun decryptLegacy_12WordsWithPipeNumberPassphrase_doesNotMisextractAsHeight() {
        // Bug #4: old format `words@passphrase|height` is ambiguous when passphrase ends with |digits.
        // Conservative legacy parser must NOT extract |height for non-25-word seeds.
        val passphrase = "secret|2500000"
        val encrypted = crypto.encryptLegacyForTest(words12, passphrase, height = null)

        val result = crypto.decrypt(encrypted)
        assertTrue("Legacy 12-word with pipe-passphrase must decrypt", result.isSuccess)
        val decrypted = result.getOrNull()!!
        assertEquals(words12, decrypted.words)
        assertEquals(
            "Passphrase must be preserved verbatim, not split on pipe",
            passphrase,
            decrypted.passphrase
        )
        assertNull("12-word seed must never carry height", decrypted.height)
    }

    @Test
    fun decryptLegacy_25WordsWithHeight_stillWorks() {
        // Backward compat: existing legacy Monero QRs must keep working.
        val encrypted = crypto.encryptLegacyForTest(words25Monero, "", height = 1500000L)

        val result = crypto.decrypt(encrypted)
        assertTrue(result.isSuccess)
        val decrypted = result.getOrNull()!!
        assertEquals(words25Monero, decrypted.words)
        assertEquals(1500000L, decrypted.height)
        assertNull("Legacy QRs must report null language", decrypted.language)
    }

    @Test
    fun decryptLegacy_12WordsWithSimplePassphrase_stillWorks() {
        val encrypted = crypto.encryptLegacyForTest(words12, "myPass", height = null)

        val result = crypto.decrypt(encrypted)
        assertTrue(result.isSuccess)
        val decrypted = result.getOrNull()!!
        assertEquals(words12, decrypted.words)
        assertEquals("myPass", decrypted.passphrase)
        assertNull(decrypted.language)
    }

    @Test
    fun decryptLegacy_japaneseWords_doesNotRejectOnLowercaseCheck() {
        // Bug #1: legacy parser must accept CJK words too (no `isLowerCase()` rejection)
        val encrypted = crypto.encryptLegacyForTest(wordsJapanese12, "", height = null)

        val result = crypto.decrypt(encrypted)
        assertTrue("Legacy CJK seed must decrypt after #1 fix", result.isSuccess)
        assertEquals(wordsJapanese12, result.getOrNull()!!.words)
    }

    // ==================== Decoder dispatch (#4) ====================

    @Test
    fun decrypt_malformedJsonPlaintext_failsWithoutLegacyFallback() {
        // When plaintext starts with `{` but is not valid JSON, decoder must hard-fail
        // rather than silently treat as legacy.
        val malformedJson = "{this is not valid json"
        val encrypted = crypto.encryptRawForTest(malformedJson)

        val result = crypto.decrypt(encrypted)
        assertTrue("Malformed JSON must fail", result.isFailure)
    }

    // ==================== Word count validation in JSON v2 ====================

    @Test
    fun decrypt_v2With25WordsWithoutHeight_fails() {
        // Even in v2, a 25-word seed without height is invalid (must be Monero).
        val encrypted = crypto.encrypt(words25Monero, "", height = null)

        val result = crypto.decrypt(encrypted)
        assertTrue(result.isFailure)
    }

    // ==================== Lenient Base64 (android.util.Base64 parity) ====================

    @Test
    fun decrypt_whitespaceBetweenPaddingChars_decrypts() {
        val encrypted = doublePaddedPayload()

        val result = crypto.decrypt(encrypted.dropLast(2) + "=\n=")

        assertEquals(words12, result.getOrNull()?.words)
    }

    @Test
    fun decrypt_whitespaceInsideBase64_decrypts() {
        val encrypted = doublePaddedPayload()
        val body = encrypted.removePrefix(SeedPhraseQrCrypto.QR_PREFIX)
        val spaced = body.substring(0, 10) + " \n" + body.substring(10, 20) + "\r\n " + body.substring(20)

        val result = crypto.decrypt(SeedPhraseQrCrypto.QR_PREFIX + spaced)

        assertEquals(words12, result.getOrNull()?.words)
    }

    /** Passphrase length shifts the payload size until its Base64 ends with "==". */
    private fun doublePaddedPayload(): String = (0..2).asSequence()
        .map { crypto.encrypt(words12, "p".repeat(it)) }
        .first { it.endsWith("==") }

    @Test
    fun decrypt_slip39CanonicalShare_returnsWordsPassphraseAndKind() {
        val share = canonicalSlip39Share()
        val encrypted = crypto.encrypt(share, "TREZOR", kind = SeedPhraseQrCrypto.KIND_SLIP39)

        val decrypted = crypto.decrypt(encrypted).getOrThrow()

        assertEquals(share, decrypted.words)
        assertEquals("TREZOR", decrypted.passphrase)
        assertEquals(SeedPhraseQrCrypto.KIND_SLIP39, decrypted.kind)
    }

    @Test
    fun decrypt_slip39ShareOfThresholdScheme_failsAsDecryptFailed() {
        val encrypted = crypto.encrypt(SLIP39_3OF6_FIRST.split(" "), "", kind = SeedPhraseQrCrypto.KIND_SLIP39)

        assertTrue(crypto.decrypt(encrypted).exceptionOrNull() is SeedPhraseQrCrypto.QrDecodeError.DecryptFailed)
    }

    @Test
    fun decrypt_slip39KindWithBip39Words_failsAsDecryptFailed() {
        val encrypted = crypto.encrypt(words12, "", kind = SeedPhraseQrCrypto.KIND_SLIP39)

        assertTrue(crypto.decrypt(encrypted).exceptionOrNull() is SeedPhraseQrCrypto.QrDecodeError.DecryptFailed)
    }

    @Test
    fun decrypt_v2PayloadWithoutKind_decodesWithNullKind() {
        val encrypted = crypto.encryptRawForTest("""{"v":2,"words":${words12.joinToString(",", "[", "]") { "\"$it\"" }}}""")

        val decrypted = crypto.decrypt(encrypted).getOrThrow()

        assertEquals(words12, decrypted.words)
        assertNull(decrypted.kind)
    }

    @Test
    fun decrypt_unknownKind_failsAsDecryptFailed() {
        val encrypted = crypto.encrypt(words12, "", kind = "future")

        assertTrue(crypto.decrypt(encrypted).exceptionOrNull() is SeedPhraseQrCrypto.QrDecodeError.DecryptFailed)
    }

    // ==================== Ledger scheme ====================

    @Test
    fun decrypt_ledgerKind_returnsLedgerScheme() {
        val encrypted = crypto.encrypt(words24, "pass", kind = SeedPhraseQrCrypto.KIND_LEDGER)

        val decrypted = crypto.decrypt(encrypted).getOrThrow()

        assertEquals(words24, decrypted.words)
        assertEquals("pass", decrypted.passphrase)
        assertEquals(MnemonicScheme.Ledger, decrypted.scheme)
    }

    @Test
    fun decrypt_payloadWithoutKind_returnsStandardScheme() {
        val json = crypto.decrypt(crypto.encrypt(words12, "")).getOrThrow()
        val legacy = crypto.decrypt(crypto.encryptLegacyForTest(words12, "", null)).getOrThrow()

        assertEquals(MnemonicScheme.Standard, json.scheme)
        assertEquals(MnemonicScheme.Standard, legacy.scheme)
    }

    @Test
    fun encrypt_ledgerKind_writesVersionReleasedReadersReject() {
        val ledger = crypto.encrypt(words12, "", kind = SeedPhraseQrCrypto.KIND_LEDGER)
        val standard = crypto.encrypt(words12, "")

        assertEquals(4, jsonVersionOf(ledger))
        assertEquals(2, jsonVersionOf(standard))
    }

    @Test
    fun decrypt_ledgerKindWithMoneroSeed_failsAsDecryptFailed() {
        val encrypted = crypto.encrypt(words25Monero, "", height = 1L, kind = SeedPhraseQrCrypto.KIND_LEDGER)

        assertTrue(crypto.decrypt(encrypted).exceptionOrNull() is SeedPhraseQrCrypto.QrDecodeError.DecryptFailed)
    }

    @Test
    fun decrypt_version4WithoutLedgerKind_failsAsDecryptFailed() {
        val wordsJson = words12.joinToString(",", "[", "]") { "\"$it\"" }
        val encrypted = crypto.encryptRawForTest("""{"v":4,"words":$wordsJson}""")

        assertTrue(crypto.decrypt(encrypted).exceptionOrNull() is SeedPhraseQrCrypto.QrDecodeError.DecryptFailed)
    }

    @Test
    fun decrypt_ledgerKindInReleasedVersions_failsAsDecryptFailed() {
        listOf(2, 3).forEach { version ->
            val words = words12.joinToString(",", "[", "]") { "\"$it\"" }
            val encrypted = crypto.encryptRawForTest("""{"v":$version,"words":$words,"kind":"ledger"}""")

            assertTrue(crypto.decrypt(encrypted).exceptionOrNull() is SeedPhraseQrCrypto.QrDecodeError.DecryptFailed)
        }
    }

    /** Absent `v` decodes as 2, as in every released reader. */
    private fun jsonVersionOf(qr: String): Int {
        val combined = Base64.getDecoder().decode(qr.removePrefix(SeedPhraseQrCrypto.QR_PREFIX))
        val key = MessageDigest.getInstance("SHA-256")
            .digest(timePasswordProvider.generateTimePassword().toByteArray()).copyOfRange(0, 16)
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(combined.copyOfRange(0, 16)))
        val plaintext = String(cipher.doFinal(combined.copyOfRange(16, combined.size)))
        return Json.parseToJsonElement(plaintext).jsonObject["v"]?.jsonPrimitive?.int ?: 2
    }

    private fun canonicalSlip39Share(): List<String> =
        Slip39Shamir.split(Slip39Shamir.combine(listOf(Slip39Shamir.parseShare(SLIP39_1OF1))), 1, 1, SecureRandom()).single()

    private companion object {
        const val SLIP39_1OF1 =
            "academic again academic academic academic academic academic academic academic academic academic academic academic academic academic academic academic pecan provide remember"
        const val SLIP39_3OF6_FIRST =
            "extra extend academic bishop cricket bundle tofu goat apart victim enlarge program behavior permit course armed jerky faint language modern"
    }
}

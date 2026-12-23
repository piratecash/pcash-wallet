package cash.p.terminal.wallet

import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountTangemImportEligibilityTest {

    @Test
    fun isEligibleForTangemImport_standardEnglish12Words_returnsTrue() {
        val account = accountOf(
            AccountType.Mnemonic(validEnglish12Words, passphrase = "", scheme = MnemonicScheme.Standard),
        )

        assertTrue(account.isEligibleForTangemImport())
    }

    @Test
    fun isEligibleForTangemImport_standardEnglish24WordsWithPassphrase_returnsTrue() {
        val account = accountOf(
            AccountType.Mnemonic(
                words = validEnglish24Words,
                passphrase = "secret",
                scheme = MnemonicScheme.Standard,
            ),
        )

        assertTrue(account.isEligibleForTangemImport())
    }

    @Test
    fun isEligibleForTangemImport_ledgerScheme_returnsFalse() {
        val account = accountOf(
            AccountType.Mnemonic(validEnglish12Words, passphrase = "", scheme = MnemonicScheme.Ledger),
        )

        assertFalse(account.isEligibleForTangemImport())
    }

    @Test
    fun isEligibleForTangemImport_nonStandardChecksum_returnsFalse() {
        val invalidChecksumWords = List(12) { "abandon" }
        val account = accountOf(
            AccountType.Mnemonic(invalidChecksumWords, passphrase = "", scheme = MnemonicScheme.Standard),
        )

        assertFalse(account.isEligibleForTangemImport())
    }

    @Test
    fun isEligibleForTangemImport_nonNormalizedPassphrase_returnsFalse() {
        val nonNfkdPassphrase = "\u00e9" // 'e' + acute precomposed (differs from NFKD)
        val account = accountOf(
            AccountType.Mnemonic(
                words = validEnglish12Words,
                passphrase = nonNfkdPassphrase,
                scheme = MnemonicScheme.Standard,
            ),
        )

        assertFalse(account.isEligibleForTangemImport())
    }

    @Test
    fun isEligibleForTangemImport_nonEnglishWords_returnsFalse() {
        val validSpanishWords = List(11) { "a\u0301baco" } + "abierto"
        val account = accountOf(
            AccountType.Mnemonic(validSpanishWords, passphrase = "", scheme = MnemonicScheme.Standard),
        )

        assertFalse(account.nonStandard)
        assertFalse(account.isEligibleForTangemImport())
    }

    @Test
    fun isEligibleForTangemImport_nonMnemonicAccountTypes_returnsFalse() {
        val types = listOf(
            AccountType.Slip39(List(20) { "academic" }, passphrase = "", seed = ByteArray(16)),
            AccountType.HardwareCard("card-1", backupCardsCount = 1, walletPublicKey = "pub", signedHashes = 0),
            AccountType.EvmPrivateKey(BigInteger.ONE),
            AccountType.MnemonicMonero(validEnglish12Words, password = "", height = 0L, walletInnerName = "xmr"),
            AccountType.EvmAddress("0x0000000000000000000000000000000000000001"),
        )

        types.forEach { type ->
            assertFalse(accountOf(type).isEligibleForTangemImport())
        }
    }

    private fun accountOf(type: AccountType) = Account(
        id = "acc-${type::class.simpleName}",
        name = "Test",
        type = type,
        origin = AccountOrigin.Restored,
        level = 0,
        isBackedUp = true,
    )

    private val validEnglish12Words = listOf(
        "abandon", "abandon", "abandon", "abandon", "abandon", "abandon",
        "abandon", "abandon", "abandon", "abandon", "abandon", "about",
    )

    private val validEnglish24Words = listOf(
        "abandon", "abandon", "abandon", "abandon", "abandon", "abandon",
        "abandon", "abandon", "abandon", "abandon", "abandon", "abandon",
        "abandon", "abandon", "abandon", "abandon", "abandon", "abandon",
        "abandon", "abandon", "abandon", "abandon", "abandon", "art",
    )
}

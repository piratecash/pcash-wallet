package cash.p.terminal.wallet

import cash.p.terminal.resources.Res
import cash.p.terminal.resources.manage_account_n_words_ledger
import cash.p.terminal.resources.manage_account_n_words_ledger_with_passphrase
import io.horizontalsystems.core.Translator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class MnemonicSchemeTest {

    private val words = listOf("abandon", "about")

    @Test
    fun equals_sameWordsDifferentScheme_notEqual() {
        assertNotEquals(
            AccountType.Mnemonic(words, "pass", MnemonicScheme.Standard),
            AccountType.Mnemonic(words, "pass", MnemonicScheme.Ledger)
        )
    }

    @Test
    fun description_ledgerScheme_namesLedger() {
        assertEquals(
            Translator.getString(Res.string.manage_account_n_words_ledger, 2),
            AccountType.Mnemonic(words, "", MnemonicScheme.Ledger).description
        )
        assertEquals(
            Translator.getString(Res.string.manage_account_n_words_ledger_with_passphrase, 2),
            AccountType.Mnemonic(words, "pass", MnemonicScheme.Ledger).description
        )
    }
}

package cash.p.terminal.wallet

import cash.p.terminal.wallet.AccountType.EvmPrivateKey
import cash.p.terminal.wallet.AccountType.Mnemonic
import cash.p.terminal.wallet.AccountType.MnemonicMonero
import cash.p.terminal.wallet.AccountType.Slip39
import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountTypeSameKeysTest {

    private val words = List(12) { "word$it" }
    private val otherWords = List(12) { "other$it" }

    @Test
    fun sameKeysAs_mnemonicSameWordsAndPassphrase_true() {
        assertTrue(Mnemonic(words, "pass").sameKeysAs(Mnemonic(words.toList(), "pass")))
    }

    @Test
    fun sameKeysAs_mnemonicOtherPassphrase_false() {
        assertFalse(Mnemonic(words, "pass").sameKeysAs(Mnemonic(words, "")))
    }

    @Test
    fun sameKeysAs_mnemonicOtherWords_false() {
        assertFalse(Mnemonic(words, "").sameKeysAs(Mnemonic(otherWords, "")))
    }

    @Test
    fun sameKeysAs_moneroDuplicateUnderOtherWalletFile_true() {
        val original = MnemonicMonero(words, password = "a", height = 1, walletInnerName = "wallet1")
        val duplicate = MnemonicMonero(words, password = "b", height = 2, walletInnerName = "wallet2")

        assertTrue(original.sameKeysAs(duplicate))
    }

    @Test
    fun sameKeysAs_moneroOtherWords_false() {
        val original = MnemonicMonero(words, password = "", height = 1, walletInnerName = "wallet1")
        val other = MnemonicMonero(otherWords, password = "", height = 1, walletInnerName = "wallet1")

        assertFalse(original.sameKeysAs(other))
    }

    @Test
    fun sameKeysAs_slip39SameSharesAndPassphrase_true() {
        assertTrue(Slip39(words, "p", ByteArray(16)).sameKeysAs(Slip39(words, "p", ByteArray(16))))
    }

    @Test
    fun sameKeysAs_slip39OtherPassphrase_false() {
        assertFalse(Slip39(words, "p", ByteArray(16)).sameKeysAs(Slip39(words, "q", ByteArray(16) { 1 })))
    }

    @Test
    fun sameKeysAs_differentTypesSameWords_false() {
        val monero = MnemonicMonero(words, password = "", height = 0, walletInnerName = "w")

        assertFalse(Mnemonic(words, "").sameKeysAs(monero))
        assertFalse(monero.sameKeysAs(Mnemonic(words, "")))
    }

    @Test
    fun sameKeysAs_privateKeyEquality_followsEquals() {
        assertTrue(EvmPrivateKey(BigInteger.TEN).sameKeysAs(EvmPrivateKey(BigInteger.TEN)))
        assertFalse(EvmPrivateKey(BigInteger.TEN).sameKeysAs(EvmPrivateKey(BigInteger.ONE)))
    }
}

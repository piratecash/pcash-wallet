package cash.p.terminal.core.usecase

import android.content.Context
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidMoneroWalletStorageTest {

    private val storage = AndroidMoneroWalletStorage(mockk<Context>())

    // Existing wallets live under these names, so they must never change.
    @Test
    fun deviceWalletBaseName_trezorAccount_isTrezorPrefixedAccountId() {
        val trezor = AccountType.TrezorDevice("trezor-id", "T3T1", "2.8.10", "key")

        assertEquals(listOf("trezor-account-id"), baseNames(trezor))
    }

    @Test
    fun deviceWalletBaseName_ledgerAccount_isLedgerPrefixedAccountId() {
        val ledger = AccountType.LedgerDevice("ledger-id", "NanoSPlus", "key")

        assertEquals(listOf("ledger-account-id"), baseNames(ledger))
    }

    /** The distinct names over several attempts: Android keeps one fixed name per account. */
    private fun baseNames(type: AccountType): List<String> {
        val account = Account(
            id = "account-id", name = "Monero", type = type,
            origin = AccountOrigin.Created, level = 0,
        )
        return (0..2).map { storage.deviceWalletBaseName(account, it) }.distinct()
    }
}

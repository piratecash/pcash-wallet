package cash.p.terminal.core.usecase

import android.content.Context
import cash.p.terminal.core.managers.moneroHardwareDevice
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import com.m2049r.xmrwallet.util.KeyStoreHelper
import com.piratecash.monero.MoneroWalletFiles
import java.io.File

class AndroidMoneroWalletStorage(private val context: Context) : MoneroWalletStorage {
    override fun walletsRoot(): File = MoneroWalletFiles.root(context)

    override fun newWalletPassword(): String = KeyStoreHelper.getCrazyPass(context, "")

    // Trezor wallets shipped under the old prefix; their files keep it. One fixed name per account.
    override fun deviceWalletBaseName(account: Account, attempt: Int): String {
        val vendor = when (account.moneroHardwareDevice) {
            is AccountType.TrezorDevice -> "trezor"
            is AccountType.LedgerDevice -> "ledger"
        }
        return "$vendor-${account.id}"
    }
}

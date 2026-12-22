package cash.p.terminal.core.managers

import android.content.Context
import android.nfc.NfcAdapter
import cash.p.terminal.tangem.domain.usecase.INfcStatusProvider

class AndroidNfcStatusProvider(
    private val context: Context,
) : INfcStatusProvider {

    override fun hasNfcHardware(): Boolean = NfcAdapter.getDefaultAdapter(context) != null

    override fun isNfcEnabled(): Boolean = NfcAdapter.getDefaultAdapter(context)?.isEnabled == true
}

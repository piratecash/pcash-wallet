package cash.p.terminal.tangem.domain

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.nfc.NfcAdapter
import androidx.core.content.ContextCompat
import cash.p.terminal.core.tryOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AndroidNfcStateProvider(
    private val context: Context,
) {
    private val _isNfcEnabledFlow = MutableStateFlow(readNfcEnabled())
    val isNfcEnabledFlow: StateFlow<Boolean> = _isNfcEnabledFlow.asStateFlow()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != NfcAdapter.ACTION_ADAPTER_STATE_CHANGED) return
            when (intent.getIntExtra(NfcAdapter.EXTRA_ADAPTER_STATE, -1)) {
                NfcAdapter.STATE_ON -> _isNfcEnabledFlow.value = true
                NfcAdapter.STATE_OFF, NfcAdapter.STATE_TURNING_OFF -> _isNfcEnabledFlow.value = false
            }
        }
    }

    init {
        // RECEIVER_EXPORTED is required so system broadcasts from com.android.nfc arrive on API 33+.
        tryOrNull {
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED,
            )
        }
    }

    fun refresh(): Boolean = readNfcEnabled().also { _isNfcEnabledFlow.value = it }

    private fun readNfcEnabled(): Boolean =
        tryOrNull { NfcAdapter.getDefaultAdapter(context)?.isEnabled } == true
}

package cash.p.terminal.modules.send.zcash

import cash.p.terminal.core.adapters.zcash.revision2ZcashMemoAllowedOrNull
import cash.p.terminal.core.utils.ZcashMemo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class SendZCashMemoService(private val memoSupportedByAccount: Boolean) {
    val memoMaxBytes = ZcashMemo.MAX_SIZE_BYTES

    private var memo: String = ""
    private var memoIsAllowed = false
    private var paysPublicly = false

    private val _stateFlow = MutableStateFlow(
        State(memo = memo, memoIsAllowed = false)
    )
    val stateFlow = _stateFlow.asStateFlow()

    fun setMemo(memo: String) {
        this.memo = memo
        emitState()
    }

    fun setAddress(address: String, paysPublicly: Boolean = false) {
        memoIsAllowed = !paysPublicly && isMemoAllowedForAddress(address)
        this.paysPublicly = paysPublicly
        emitState()
    }

    private fun emitState() {
        _stateFlow.update {
            State(
                memo = if (memoIsAllowed) memo else "",
                memoIsAllowed = memoIsAllowed,
                memoRejected = (paysPublicly || !memoSupportedByAccount) && memo.isNotBlank(),
            )
        }
    }

    private fun isMemoAllowedForAddress(address: String): Boolean {
        if (!memoSupportedByAccount) return false

        val trimmed = address.trim()
        val lower = trimmed.lowercase()
        return revision2ZcashMemoAllowedOrNull(trimmed) ?: when {
            lower.startsWith("zs") || lower.startsWith("ztestsapling") -> true
            lower.startsWith("t1") || lower.startsWith("t3") -> false
            lower.startsWith("zc") -> true
            lower.startsWith("u") -> true
            else -> false
        }
    }

    data class State(
        val memo: String,
        val memoIsAllowed: Boolean,
        /** The address looks like one that takes a memo, but this payment cannot carry it. */
        val memoRejected: Boolean = false,
    )
}

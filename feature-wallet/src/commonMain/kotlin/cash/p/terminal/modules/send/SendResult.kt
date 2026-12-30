package cash.p.terminal.modules.send

import cash.p.terminal.core.HSCaution
import org.jetbrains.compose.resources.StringResource

sealed class SendResult {
    data object Sending : SendResult()
    data class Sent(val recordUid: String? = null) : SendResult()
    /** [reason] says why it waits; null means no peer has taken it yet. */
    data class SentButQueued(val recordUid: String? = null, val reason: StringResource? = null) : SendResult()
    class Failed(val caution: HSCaution) : SendResult()

    /** The transaction may already be out; it must not be sent again from this screen. */
    data class MaybeSent(val recordUid: String) : SendResult()
}

/** A send is running or already succeeded; only a failure (or nothing yet) allows a new one. */
val SendResult?.isInFlightOrSent: Boolean
    get() = this != null && this !is SendResult.Failed

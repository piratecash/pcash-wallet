package cash.p.terminal.modules.walletconnect.request

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** What this process has already done with each request: the SDK keeps one pending until its answer is published. */
class WCRequestTracker {
    /** [Submitted]: its transaction was sent, so only the answer may be repeated, never the decision. */
    private enum class State { Handling, Submitted, Answering, AnsweringSubmitted, Answered, RejectionFailed }

    private val states = MutableStateFlow<Map<WCRequestKey, State>>(emptyMap())
    private val shown = MutableStateFlow<Set<WCRequestKey>>(emptySet())

    fun onShown(key: WCRequestKey) = shown.update { it + key }

    /** True when the user has already seen this request, even if they left it undecided. */
    fun isShown(key: WCRequestKey): Boolean = key in shown.value

    /** False when the user's decision on this request is already being carried out or answered. */
    fun startHandling(key: WCRequestKey): Boolean =
        states.getAndUpdate { if (key in it) it else it + (key to State.Handling) }[key] == null

    fun finishHandling(key: WCRequestKey) = states.update { if (it[key] == State.Handling) it - key else it }

    fun onSubmitted(key: WCRequestKey) = states.update { it + (key to State.Submitted) }

    /** False when the request already has an answer, published or on its way. */
    fun startAnswering(key: WCRequestKey): Boolean {
        val previous = states.getAndUpdate {
            when {
                it[key].isAnswer -> it
                it[key] == State.Submitted -> it + (key to State.AnsweringSubmitted)
                else -> it + (key to State.Answering)
            }
        }
        return !previous[key].isAnswer
    }

    fun onAnswered(key: WCRequestKey) = states.update { it + (key to State.Answered) }

    fun onAnswerFailed(key: WCRequestKey) = states.update {
        if (it[key] == State.AnsweringSubmitted) it + (key to State.Submitted) else it - key
    }

    /** Kept closed until [retryFailedRejections]: rejecting it again at once would fail and repeat endlessly. */
    fun onRejectionFailed(key: WCRequestKey) = states.update { it + (key to State.RejectionFailed) }

    fun retryFailedRejections() =
        states.update { current -> current.filterValues { it != State.RejectionFailed } }

    /** True when the decision was carried out, even if the dApp has not received the answer. */
    fun isDecided(key: WCRequestKey): Boolean =
        states.value[key].let { it.isAnswer || it == State.Submitted }

    /** True when the user has nothing to decide about this request any more. */
    fun isClosed(key: WCRequestKey): Boolean = states.value[key].let { it != null && it != State.Handling }

    /** True while the decision is being carried out or answered. */
    fun isBusy(key: WCRequestKey): Boolean = states.value[key].isBusy

    fun busyFlow(key: WCRequestKey): Flow<Boolean> = states.map { it[key].isBusy }.distinctUntilChanged()

    private val State?.isBusy get() = this == State.Handling || isBeingAnswered
    private val State?.isBeingAnswered get() = this == State.Answering || this == State.AnsweringSubmitted
    private val State?.isAnswer get() = isBeingAnswered || this == State.Answered
}

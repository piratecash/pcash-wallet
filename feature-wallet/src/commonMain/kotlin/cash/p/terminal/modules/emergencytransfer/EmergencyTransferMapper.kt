package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.entities.EmergencyTransferAttempt

/** The only place where asset states meet the string columns of the stored transfer. */
internal object EmergencyTransferMapper {
    const val SENDING = "Sending"
    const val SENT = "Sent"
    const val UNACKNOWLEDGED = "Unacknowledged"
    const val NOT_SENT = "NotSent"
    const val CONFIRMED = "Confirmed"
    const val NOT_CONFIRMED = "NotConfirmed"
    const val REPLACED = "Replaced"
    private const val DETAIL_SEPARATOR = ':'

    /** Sent in some form, not yet confirmed or refuted. */
    val WAITING = setOf(SENDING, SENT, UNACKNOWLEDGED)

    /** Handed to the network by a finished send: what the tracker looks for. */
    val TRACKED = setOf(SENT, UNACKNOWLEDGED)

    /** Attempt columns `state` and `reason`; the hashes go to their own column. */
    fun attemptColumns(state: AssetState): Pair<String, String?> = when (state) {
        AssetState.Sending -> SENDING to null
        is AssetState.Sent -> SENT to null
        is AssetState.Unacknowledged -> UNACKNOWLEDGED to null
        is AssetState.NotSent -> NOT_SENT to reasonColumn(state.reason, state.detail)
        AssetState.Confirmed -> CONFIRMED to null
        AssetState.NotConfirmed -> NOT_CONFIRMED to null
        AssetState.Replaced -> REPLACED to null
        is AssetState.Planned, is AssetState.Skipped -> error("$state is not an attempt state")
    }

    fun state(attempt: EmergencyTransferAttempt): AssetState = when (attempt.state) {
        SENDING -> AssetState.Sending
        SENT -> AssetState.Sent(attempt.txHashes)
        UNACKNOWLEDGED -> AssetState.Unacknowledged(attempt.txHashes)
        CONFIRMED -> AssetState.Confirmed
        NOT_CONFIRMED -> AssetState.NotConfirmed
        REPLACED -> AssetState.Replaced
        else -> reason(attempt.reason).let { AssetState.NotSent(it.reason, it.detail) }
    }

    fun EmergencyTransferAttempt.withState(state: AssetState): EmergencyTransferAttempt =
        attemptColumns(state).let { (column, reason) -> copy(state = column, reason = reason) }

    fun skipColumn(skipped: AssetState.Skipped): String = reasonColumn(skipped.reason, skipped.detail)

    fun reason(column: String?): AssetState.Skipped {
        val name = column?.substringBefore(DETAIL_SEPARATOR)
        val reason = SkipReason.entries.find { it.name == name } ?: SkipReason.Error
        val detail = column?.substringAfter(DETAIL_SEPARATOR, missingDelimiterValue = "")?.takeIf { it.isNotEmpty() }
        return AssetState.Skipped(reason, detail)
    }

    // Only the fee coin's code is kept: any other detail is a server text or a wait that goes stale.
    private fun reasonColumn(reason: SkipReason, detail: String?): String = when {
        detail == null || reason != SkipReason.NotEnoughForFee -> reason.name
        else -> "${reason.name}$DETAIL_SEPARATOR$detail"
    }
}

package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.EmergencyTransferWithDetails
import kotlin.time.Duration.Companion.days

private val KEEP_AFTER_DISMISS = 30.days

internal fun EmergencyTransferWithDetails.latestAttempt(tokenQueryId: String): EmergencyTransferAttempt? =
    attempts.filter { it.tokenQueryId == tokenQueryId }.maxByOrNull { it.attempt }

/** Something was handed to the network and neither confirmed nor refuted yet. */
internal fun EmergencyTransferWithDetails.isWaiting(): Boolean =
    attempts.any { it.state in EmergencyTransferMapper.WAITING }

/** Assets with a send that is neither confirmed nor refuted yet. */
internal fun EmergencyTransferWithDetails.waitingTokenIds(): Set<String> =
    attempts.filter { it.state in EmergencyTransferMapper.WAITING }.mapTo(mutableSetOf()) { it.tokenQueryId }

/** The engine may still send, or something sent waits: deleting the source now could lose track of it. */
internal fun EmergencyTransferWithDetails.isUnconfirmed(): Boolean = !transfer.engineFinished || isWaiting()

/** Some asset can still be moved by "transfer the rest": the user has not seen every unsent one moved. */
internal fun EmergencyTransferWithDetails.hasRemaining(): Boolean = assets.any { isRemaining(it) }

internal fun EmergencyTransferWithDetails.isRemaining(asset: EmergencyTransferAsset): Boolean {
    if (asset.skipReason != null && isRetriable(asset.skipReason)) return true
    // The last run skipped it for good: older attempts no longer tell what is left.
    if (asset.plannedAt == null) return false
    val latest = latestAttempt(asset.tokenQueryId) ?: return true
    return latest.state in UNFINISHED
}

/** "Transfer the rest" is offered while something is not confirmed and the source can still send. */
internal fun EmergencyTransferWithDetails.canTransferRest(visibleAccountIds: Set<String>): Boolean =
    transfer.sourceAccountId in visibleAccountIds && (isWaiting() || hasRemaining())

/** Banner and report of the active account: it sent or received the transfer, and both ends are visible. */
internal fun EmergencyTransferWithDetails.isShownFor(activeAccountId: String, visibleAccountIds: Set<String>): Boolean =
    activeAccountId in setOf(transfer.accountId, transfer.sourceAccountId) &&
        transfer.accountId in visibleAccountIds &&
        transfer.sourceAccountId in visibleAccountIds &&
        transfer.dismissedAt == null

// The user has not seen these moved: the record stays until they are, or until dismissed.
private val UNFINISHED = setOf(
    EmergencyTransferMapper.NOT_CONFIRMED,
    EmergencyTransferMapper.NOT_SENT,
    EmergencyTransferMapper.REPLACED,
)

private val RESOLVED = setOf(EmergencyTransferMapper.CONFIRMED, EmergencyTransferMapper.NOT_CONFIRMED)

private fun isRetriable(reasonColumn: String?): Boolean = EmergencyTransferMapper.reason(reasonColumn).reason.retriable

/** Receipts the tracker gave to this record's attempts: no other attempt may take them. */
internal fun EmergencyTransferWithDetails.claimedReceipts(): List<String> =
    attempts.filter { it.state in RESOLVED }.flatMap { it.txHashes }

/**
 * [destinationTransfers]: every record of the same destination. One that claimed a receipt stays while another
 * still waits on an amount match, or that receipt would be free to confirm it too.
 */
internal fun EmergencyTransferWithDetails.shouldDelete(
    nowMs: Long,
    destinationTransfers: List<EmergencyTransferWithDetails>,
): Boolean = shouldDelete(nowMs) && (claimedReceipts().isEmpty() || destinationTransfers.none { other ->
    other.transfer.id != transfer.id &&
        other.attempts.any { it.state in EmergencyTransferMapper.WAITING && it.matchedByAmount }
})

internal fun EmergencyTransferWithDetails.shouldDelete(nowMs: Long): Boolean {
    if (!transfer.engineFinished) return false
    val waiting = isWaiting()
    if (!waiting && !hasRemaining()) return true
    val dismissedAt = transfer.dismissedAt ?: return false
    return !waiting || nowMs - dismissedAt >= KEEP_AFTER_DISMISS.inWholeMilliseconds
}

/** What a restart writes for a transfer the engine did not finish. */
internal data class Normalization(
    val updated: List<EmergencyTransferAttempt>,
    val inserted: List<EmergencyTransferAttempt>,
)

internal fun EmergencyTransferWithDetails.normalization(nowMs: Long): Normalization {
    // The process died inside the send: the network may have the transaction.
    val updated = attempts.filter { it.state == EmergencyTransferMapper.SENDING }
        .map { it.copy(state = EmergencyTransferMapper.UNACKNOWLEDGED) }
    val inserted = assets.mapNotNull { asset ->
        val plannedAt = asset.plannedAt ?: return@mapNotNull null
        val latest = latestAttempt(asset.tokenQueryId)
        // An attempt older than the run belongs to an earlier one: this run never got to the asset.
        if (latest != null && latest.startedAt >= plannedAt) return@mapNotNull null
        val number = (latest?.attempt ?: 0) + 1
        val (state, reason) = EmergencyTransferMapper.attemptColumns(AssetState.NotSent(SkipReason.Interrupted))
        EmergencyTransferAttempt(
            id = attemptId(transfer.id, asset.tokenQueryId, number),
            transferId = transfer.id,
            tokenQueryId = asset.tokenQueryId,
            attempt = number,
            txHashes = emptyList(),
            amount = null,
            fee = null,
            feeTokenQueryId = null,
            feeFiat = null,
            state = state,
            reason = reason,
            startedAt = nowMs,
        )
    }
    return Normalization(updated, inserted)
}

internal fun attemptId(transferId: String, tokenQueryId: String, attempt: Int) = "$transferId|$tokenQueryId|$attempt"

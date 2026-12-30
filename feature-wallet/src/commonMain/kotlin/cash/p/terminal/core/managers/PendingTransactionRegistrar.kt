package cash.p.terminal.core.managers

import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.entities.PendingTransactionDraft
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Marks a failure that provably happened before the transaction bytes reached the network. */
class NotBroadcastException(override val cause: Throwable) : Exception(cause)

/**
 * Holds a pending row across a broadcast. The row is dropped only on [NotBroadcastException] —
 * every other failure, cancellation included, may already have been accepted by the network, and a
 * row removed there would return the amount to the available balance and invite a second send.
 */
suspend fun <T> PendingTransactionRegistrar.broadcasting(
    draft: PendingTransactionDraft,
    txId: (T) -> String,
    broadcast: suspend () -> T,
): T {
    val draftId = register(draft)
    val result = try {
        broadcast()
    } catch (e: NotBroadcastException) {
        deleteFailed(draftId)
        throw e.cause
    } catch (e: TransactionMaybeSentException) {
        updateTxId(draftId, e.transactionHash)
        throw e
    }
    updateTxId(draftId, txId(result))
    return result
}

suspend fun PendingTransactionRegistrar.broadcasting(
    draft: PendingTransactionDraft,
    broadcast: suspend () -> String,
): String = broadcasting(draft, txId = { it }, broadcast)

/** Settles the row of a send that threw [error]; after a cancellation the outcome is unknown, so the row stays. */
suspend fun PendingTransactionRegistrar.settleFailed(draftId: String?, error: Throwable) {
    when {
        draftId == null || error is CancellationException -> Unit
        error is TransactionMaybeSentException -> updateTxId(draftId, error.transactionHash)
        else -> deleteFailed(draftId)
    }
}

interface PendingTransactionRegistrar {
    /**
     * Registers a pending transaction before its broadcast
     * @return ID of the row
     */
    suspend fun register(draft: PendingTransactionDraft): String

    /**
     * Updates the transaction ID. A storage failure is logged, not thrown: the transaction is already out.
     */
    suspend fun updateTxId(draftId: String, txId: String)

    /**
     * Deletes a transaction when broadcast fails. A storage failure is logged, not thrown.
     */
    suspend fun deleteFailed(id: String)
}

class PendingTransactionRegistrarImpl(
    private val repository: PendingTransactionRepository,
    private val pendingBalanceCalculator: PendingBalanceCalculator,
    private val locallyCreatedTransactionRepository: LocallyCreatedTransactionRepository,
) : PendingTransactionRegistrar {

    override suspend fun register(draft: PendingTransactionDraft): String {
        val entity = repository.insert(draft)
        pendingBalanceCalculator.onPendingInserted(entity)
        return draft.id
    }

    override suspend fun updateTxId(draftId: String, txId: String) = settle {
        repository.updateTxId(draftId, txId)?.let { entity ->
            locallyCreatedTransactionRepository.markCreated(entity, txId)
        }
    }

    override suspend fun deleteFailed(id: String) = settle {
        repository.deleteById(id)
    }

    private suspend fun settle(action: suspend () -> Unit) = withContext(NonCancellable) {
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.withTag("PendingTransactionRegistrar").w(e) { "Pending row is not settled" }
        }
    }
}

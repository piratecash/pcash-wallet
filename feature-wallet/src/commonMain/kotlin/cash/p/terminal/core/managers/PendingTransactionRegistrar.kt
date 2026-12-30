package cash.p.terminal.core.managers

import cash.p.terminal.entities.PendingTransactionDraft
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
        withContext(NonCancellable) { deleteFailed(draftId) }
        throw e.cause
    }
    updateTxId(draftId, txId(result))
    return result
}

suspend fun PendingTransactionRegistrar.broadcasting(
    draft: PendingTransactionDraft,
    broadcast: suspend () -> String,
): String = broadcasting(draft, txId = { it }, broadcast)

interface PendingTransactionRegistrar {
    /**
     * Registers a pending transaction after successful broadcast
     * @return Transaction ID
     */
    suspend fun register(draft: PendingTransactionDraft): String

    /**
     * Updates the transaction ID
     */
    suspend fun updateTxId(draftId: String, txId: String)

    /**
     * Deletes a transaction when broadcast fails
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

    override suspend fun updateTxId(draftId: String, txId: String) {
        withContext(NonCancellable) {
            repository.updateTxId(draftId, txId)?.let { entity ->
                locallyCreatedTransactionRepository.markCreated(entity, txId)
            }
        }
    }

    override suspend fun deleteFailed(id: String) {
        repository.deleteById(id)
    }
}

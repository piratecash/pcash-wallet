package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.storage.EmergencyTransferDao
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.core.storage.acrossAccounts
import cash.p.terminal.core.storage.forEachAccount
import cash.p.terminal.core.storage.observeAcrossAccounts
import cash.p.terminal.entities.EmergencyTransfer
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.EmergencyTransferWithDetails
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** A transfer lives in the store of its destination account, so it survives deleting the source. */
class EmergencyTransferStorage(
    private val router: StorageRouter,
    private val dispatcherProvider: DispatcherProvider,
) {
    /** Emits whenever the set of open stores changes: a store opened later may hold an unfinished transfer. */
    val storesChanged: Flow<Unit> get() = router.accountStores.map { }

    fun observeForAccount(destinationAccountId: String): Flow<List<EmergencyTransferWithDetails>> =
        dao(destinationAccountId)?.observeByAccountId(destinationAccountId) ?: flowOf(emptyList())

    /** Transfers the account received or sent; on desktop a sent one lives in another account's store. */
    fun observeInvolving(accountId: String): Flow<List<EmergencyTransferWithDetails>> = combine(
        observeForAccount(accountId),
        router.observeAcrossAccounts { emergencyTransferDao().observeBySourceAccountId(accountId) },
    ) { received, sent -> received + sent }

    /** Destination of an unconfirmed transfer from [sourceAccountId] among [visibleAccountIds], or null. */
    fun observeUnconfirmedDestination(sourceAccountId: String, visibleAccountIds: Set<String>): Flow<String?> =
        router.observeAcrossAccounts { emergencyTransferDao().observeBySourceAccountId(sourceAccountId) }
            .map { sent ->
                sent.firstOrNull { it.transfer.accountId in visibleAccountIds && it.isUnconfirmed() }
                    ?.transfer?.accountId
            }
            .distinctUntilChanged()
            .flowOn(dispatcherProvider.io)

    suspend fun transfersForAccount(destinationAccountId: String): List<EmergencyTransferWithDetails> =
        withContext(dispatcherProvider.io) {
            dao(destinationAccountId)?.observeByAccountId(destinationAccountId)?.first().orEmpty()
        }

    /** Every store: on desktop each destination has its own. */
    suspend fun transfersFromSource(sourceAccountId: String): List<EmergencyTransferWithDetails> =
        withContext(dispatcherProvider.io) {
            router.acrossAccounts { emergencyTransferDao().getBySourceAccountId(sourceAccountId) }
        }

    suspend fun unfinishedTransfers(): List<EmergencyTransferWithDetails> =
        withContext(dispatcherProvider.io) { router.acrossAccounts { emergencyTransferDao().getUnfinished() } }

    suspend fun insert(transfer: EmergencyTransfer, assets: List<EmergencyTransferAsset>) =
        write(transfer.accountId) { insert(transfer, assets) }

    suspend fun upsertAsset(destinationAccountId: String, asset: EmergencyTransferAsset) =
        write(destinationAccountId) { upsertAsset(asset) }

    suspend fun insertAttempt(destinationAccountId: String, attempt: EmergencyTransferAttempt) =
        write(destinationAccountId) { insertAttempt(attempt) }

    suspend fun updateAttempt(destinationAccountId: String, attempt: EmergencyTransferAttempt) =
        write(destinationAccountId) { updateAttempt(attempt) }

    suspend fun setEngineFinished(destinationAccountId: String, transferId: String, finished: Boolean) =
        write(destinationAccountId) { setEngineFinished(transferId, finished) }

    suspend fun setDismissedAt(destinationAccountId: String, transferId: String, at: Long) =
        write(destinationAccountId) { setDismissedAt(transferId, at) }

    suspend fun delete(destinationAccountId: String, transferId: String) =
        write(destinationAccountId) { delete(listOf(transferId)) }

    suspend fun deleteByAccountIds(accountIds: List<String>) = withContext(dispatcherProvider.io) {
        router.forEachAccount {
            val dao = emergencyTransferDao()
            accountIds.forEach { accountId ->
                dao.delete(dao.observeByAccountId(accountId).first().map { it.transfer.id })
            }
        }
    }

    private fun dao(accountId: String): EmergencyTransferDao? = router.account(accountId)?.emergencyTransferDao()

    private suspend fun write(destinationAccountId: String, action: suspend EmergencyTransferDao.() -> Unit) {
        withContext(dispatcherProvider.io) { dao(destinationAccountId)?.action() }
    }
}

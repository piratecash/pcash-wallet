package cash.p.terminal.tangem.domain.usecase

import cash.p.terminal.wallet.AccountDeletionBlockedException
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

interface IClearPendingTangemImportUseCase {
    suspend fun clear(accountId: String)
    fun clearSync(accountId: String)
    suspend fun clearAllOrThrow()
}

class ClearPendingTangemImportUseCase(
    private val backupSession: ITangemBackupSession,
    private val pendingStore: IPendingTangemImportStore,
    private val dispatcherProvider: DispatcherProvider,
) : IClearPendingTangemImportUseCase {

    override suspend fun clear(accountId: String) {
        withContext(dispatcherProvider.io) {
            backupSession.discardSavedBackup(accountId)
            pendingStore.clear(accountId)
        }
    }

    override fun clearSync(accountId: String) {
        backupSession.discardSavedBackup(accountId)
        pendingStore.clearSync(accountId)
    }

    override suspend fun clearAllOrThrow() {
        withContext(dispatcherProvider.io) {
            val backupCleared = try {
                backupSession.clearAllScopedBackups()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw AccountDeletionBlockedException(e)
            }
            if (!backupCleared) {
                throw AccountDeletionBlockedException(
                    IllegalStateException("Failed to clear Tangem import backup storage"),
                )
            }
            val pendingCleared = try {
                pendingStore.clearAll()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw AccountDeletionBlockedException(e)
            }
            if (!pendingCleared) {
                throw AccountDeletionBlockedException(
                    IllegalStateException("Failed to clear pending Tangem import store"),
                )
            }
        }
    }
}

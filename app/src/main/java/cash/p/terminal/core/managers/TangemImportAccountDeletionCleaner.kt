package cash.p.terminal.core.managers

import cash.p.terminal.tangem.domain.usecase.IClearPendingTangemImportUseCase
import cash.p.terminal.tangem.domain.usecase.IPendingTangemImportStore
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAccountsStorage
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactive.asFlow
import java.util.concurrent.atomic.AtomicBoolean

private val logger = Logger.withTag("TangemImportCleanup")

class TangemImportAccountDeletionCleaner(
    private val accountManager: IAccountManager,
    private val accountsStorage: IAccountsStorage,
    private val pendingStore: IPendingTangemImportStore,
    private val clearPendingTangemImportUseCase: IClearPendingTangemImportUseCase,
    private val dispatcherProvider: DispatcherProvider,
) {
    private val started = AtomicBoolean(false)

    fun start() {
        if (!started.compareAndSet(false, true)) return
        dispatcherProvider.applicationScope.launch(dispatcherProvider.io) {
            accountManager.accountsDeletedFlowable.asFlow().collect {
                clearDeletedPendingImports()
            }
        }
    }

    private suspend fun clearDeletedPendingImports() {
        val pendingIds = pendingStore.getAllPending().map { it.sourceAccountId }
        if (pendingIds.isEmpty()) return
        val liveIds = accountsStorage.allStoredAccountIds.toSet()
        pendingIds
            .filter { it !in liveIds }
            .forEach { accountId ->
                try {
                    clearPendingTangemImportUseCase.clear(accountId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.w(e) { "Failed clearing pending Tangem import for deleted account $accountId" }
                }
            }
    }
}

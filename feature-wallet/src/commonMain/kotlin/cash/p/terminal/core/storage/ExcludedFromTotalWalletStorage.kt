package cash.p.terminal.core.storage

import cash.p.terminal.entities.ExcludedFromTotalWallet
import cash.p.terminal.wallet.ActiveAccountState
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val SQLITE_BIND_CHUNK_SIZE = 500

class ExcludedFromTotalWalletStorage(
    private val router: StorageRouter,
    private val dispatcherProvider: DispatcherProvider,
) {
    private val writeMutex = Mutex()

    fun observeTokenQueryIds(accountId: String): Flow<Set<String>> {
        val source = router.account(accountId)
            ?.excludedFromTotalWalletDao()
            ?.observeTokenQueryIds(accountId)
            ?: flowOf(emptyList())
        return source
            .map { it.toSet() }
            .distinctUntilChanged()
            .flowOn(dispatcherProvider.io)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeForActiveAccount(
        activeAccountStateFlow: Flow<ActiveAccountState>,
    ): Flow<Pair<String?, Set<String>>> = activeAccountStateFlow.flatMapLatest { state ->
        val accountId = (state as? ActiveAccountState.ActiveAccount)?.account?.id
        if (accountId != null) {
            observeTokenQueryIds(accountId).map { accountId to it }
        } else {
            flowOf(null to emptySet())
        }
    }

    suspend fun setExcluded(
        accountId: String,
        tokenQueryId: String,
        excluded: Boolean,
    ): Boolean = withContext(dispatcherProvider.io) {
        writeMutex.withLock {
            val accountDaos = router.account(accountId) ?: return@withLock false
            if (excluded) {
                accountDaos.excludedFromTotalWalletDao().insert(
                    ExcludedFromTotalWallet(accountId = accountId, tokenQueryId = tokenQueryId)
                )
            } else {
                accountDaos.walletsDao().deleteExcludedByTokenQueryId(accountId, tokenQueryId)
            }
            true
        }
    }

    suspend fun deleteByAccountIds(accountIds: List<String>) {
        if (accountIds.isEmpty()) return
        withContext(dispatcherProvider.io) {
            writeMutex.withLock {
                for (chunk in accountIds.chunked(SQLITE_BIND_CHUNK_SIZE)) {
                    router.forEachAccount {
                        excludedFromTotalWalletDao().deleteByAccountIds(chunk)
                    }
                }
            }
        }
    }
}

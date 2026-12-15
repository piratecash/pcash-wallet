package cash.p.terminal.core.managers

import cash.p.terminal.core.TransactionRescanAdapter
import cash.p.terminal.core.isEvm
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.transaction.TransactionSource
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface HistoryRescanState {
    /** One instance per run: a run writes its result only while its own instance is the state. */
    class Running : HistoryRescanState
    data object Completed : HistoryRescanState
    data object Failed : HistoryRescanState
}

val BlockchainType.supportsHistoryRescan: Boolean
    get() = isEvm || this == BlockchainType.Ton || this == BlockchainType.Stellar

/** Re-downloads the history of a whole (account, blockchain) pair, whichever screen is open. */
class HistoryRescanManager(
    private val walletManager: IWalletManager,
    private val transactionAdapterManager: TransactionAdapterManager,
    private val offlineModeManager: OfflineModeManager,
    dispatcherProvider: DispatcherProvider,
) {
    private val logger = Logger.withTag("HistoryRescanManager")
    private val coroutineScope = CoroutineScope(SupervisorJob() + dispatcherProvider.io)

    private val _states = MutableStateFlow<Map<OfflineKey, HistoryRescanState>>(emptyMap())
    val states: StateFlow<Map<OfflineKey, HistoryRescanState>> = _states.asStateFlow()

    init {
        coroutineScope.launch {
            walletManager.activeWalletsFlow.collect { wallets ->
                val activeKeys = wallets.mapTo(HashSet()) { it.offlineKey }
                _states.update { states -> states.filterKeys { it in activeKeys } }
            }
        }
        coroutineScope.launch {
            offlineModeManager.effectiveFlow.collect {
                _states.update { states ->
                    states.mapValues { (key, state) ->
                        if (state is HistoryRescanState.Running && offlineModeManager.isNetworkPaused(key)) {
                            HistoryRescanState.Failed
                        } else {
                            state
                        }
                    }
                }
            }
        }
    }

    /** Every source of the pair has an adapter, and each of them is ready for a rescan. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun readyFlow(key: OfflineKey): Flow<Boolean> =
        adaptersFlow(key).flatMapLatest { it.allReadyFlow() }.distinctUntilChanged()

    fun start(key: OfflineKey) {
        val run = HistoryRescanState.Running()
        val previousStates = _states.getAndUpdate { states ->
            if (states[key] is HistoryRescanState.Running) states else states + (key to run)
        }
        if (previousStates[key] is HistoryRescanState.Running) return

        coroutineScope.launch { rescanWhileOwned(key, run) }
    }

    /** The result was shown; a failure stays until the next start. */
    fun clearCompleted(key: OfflineKey) =
        _states.update { if (it[key] == HistoryRescanState.Completed) it - key else it }

    fun close() {
        coroutineScope.cancel()
    }

    // Losing the state is what stops a run. A kit request may outlive the cancellation, and nobody waits for it.
    private suspend fun rescanWhileOwned(key: OfflineKey, run: HistoryRescanState.Running) = coroutineScope {
        val work = launch {
            val result = rescan(key)
            _states.update { states ->
                when {
                    states[key] !== run -> states
                    result == null -> states - key
                    else -> states + (key to result)
                }
            }
        }
        _states.first { it[key] !== run }
        work.cancel()
    }

    /** Null when the pair has no wallets left. */
    private suspend fun rescan(key: OfflineKey): HistoryRescanState? {
        if (walletManager.activeWallets.sourcesOf(key).isEmpty()) return null
        if (offlineModeManager.isNetworkPaused(key)) return HistoryRescanState.Failed

        val adapters = adaptersFlow(key).first()
        if (!adapters.allReadyFlow().first()) return HistoryRescanState.Failed

        val failedCount = adapters.count { !rescanSource(it, key) }
        return if (failedCount == 0) HistoryRescanState.Completed else HistoryRescanState.Failed
    }

    private suspend fun rescanSource(adapter: TransactionRescanAdapter, key: OfflineKey): Boolean = try {
        adapter.rescanHistory()
        true
    } catch (e: Throwable) {
        // A cancelled kit may report a network error instead of the cancellation.
        currentCoroutineContext().ensureActive()
        logger.w { "History rescan failed for ${key.blockchainType.uid}: ${e::class.simpleName}" }
        false
    }

    /** Empty while any source of the pair has no adapter able to rescan. */
    private fun adaptersFlow(key: OfflineKey): Flow<List<TransactionRescanAdapter>> = combine(
        walletManager.activeWalletsFlow,
        transactionAdapterManager.adaptersReadyFlow,
    ) { wallets, adapters ->
        val sources = wallets.sourcesOf(key)
        val rescanAdapters = sources.mapNotNull { adapters[it] as? TransactionRescanAdapter }
        rescanAdapters.takeIf { it.size == sources.size }.orEmpty()
    }.distinctUntilChanged()

    private fun List<TransactionRescanAdapter>.allReadyFlow(): Flow<Boolean> =
        if (isEmpty()) flowOf(false) else combine(map { it.historyRescanReadyFlow }) { ready -> ready.all { it } }

    private fun List<Wallet>.sourcesOf(key: OfflineKey): List<TransactionSource> =
        filter { it.offlineKey == key }.map { it.transactionSource }.distinct()
}

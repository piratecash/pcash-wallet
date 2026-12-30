package cash.p.terminal.core.adapters.zcash.session

import cash.p.terminal.core.adapters.zcash.SyncProgressLog
import cash.p.terminal.core.adapters.zcash.ZcashSessionDiagnostics
import cash.p.terminal.core.adapters.zcash.isZcashNetworkFailure
import cash.p.terminal.core.adapters.zcash.pools
import cash.p.terminal.core.adapters.zcash.zcashRestartDelayFor
import cash.p.terminal.core.adapters.zcash.zcashErrorName
import cash.p.terminal.core.adapters.zcash.zcashLogger
import cash.p.terminal.core.managers.NotBroadcastException
import cash.p.terminal.core.managers.sanitizeNetworkUrl
import cash.p.terminal.core.managers.warningSanitized
import cash.p.terminal.wallet.AdapterStoppedException
import cash.p.terminal.wallet.entities.TokenType
import cash.p.zcash.BlockDownload
import cash.p.zcash.BroadcastResult
import cash.p.zcash.BroadcastStatus
import cash.p.zcash.MempoolEvent
import cash.p.zcash.Pool
import cash.p.zcash.PoolBalance
import cash.p.zcash.PoolSet
import cash.p.zcash.PreparedTransaction
import cash.p.zcash.PublicLookupConsent
import cash.p.zcash.ServerConfig
import cash.p.zcash.SyncState
import cash.p.zcash.Transaction
import cash.p.zcash.TransactionPlan
import cash.p.zcash.ZcashException
import cash.p.zcash.ZcashWallet
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.TimeSource

sealed interface ZcashSessionResult<out T> {
    data class Success<T>(val value: T) : ZcashSessionResult<T>
    data object Unavailable : ZcashSessionResult<Nothing>
}

sealed interface ZcashPassOutcome {
    data object Synced : ZcashPassOutcome

    /** Stopped by [ZcashSession.cancelSync] or a drain; never a success. */
    data object Cancelled : ZcashPassOutcome

    /** [published] is false while a network failure is still kept off the screen. */
    data class Failed(val error: Throwable, val published: Boolean) : ZcashPassOutcome
}

/** One walk in flight, and the epoch it was started for. */
internal class DiscoveryRun(val epoch: Int, val deferred: Deferred<Boolean>)

/** The outcome of the scheduler's last discovery attempt, whether it walked or not. */
internal data class ZcashDiscoveryMark(
    val epoch: Int,
    val lastAttemptUptime: Long,
    val succeeded: Boolean,
)

/**
 * Per-account discovery memo — it outlives any one [ZcashSession], because a session closes and
 * reopens on every screen visit while the account's discovery progress must not be forgotten.
 * Owned by [ZcashSessionManager], handed to the [ZcashSession] it opens for the account.
 */
internal class ZcashDiscoveryState {
    val gate = Mutex()
    val discoveredEpoch = MutableStateFlow(0)

    /** Rises on every completed walk, including a revalidation of an already-published epoch. */
    val completedWalks = MutableStateFlow(0)
    var current: DiscoveryRun? = null

    /** The highest epoch demanded so far. Touched only inside [gate]. */
    var demanded: Int = 0

    /** Written by [ZcashSyncScheduler] after every attempt; read off-thread for the diagnostics row. */
    @Volatile
    var mark: ZcashDiscoveryMark? = null

    /** Class name of the last failure of the Receive screen's address selector; null once it succeeds. */
    @Volatile
    var lastSelectorError: String? = null
}

internal data class ZcashSessionState(
    val syncState: SyncState = SyncState.Stopped,
    val balance: PoolBalance = PoolBalance(emptyMap()),
    val maxSpendable: Map<PoolSet, Long> = emptyMap(),
    val latestHeight: Int = 0,
    internal val minedTransactions: List<Transaction> = emptyList(),
    internal val unconfirmedTransactions: Map<String, Transaction> = emptyMap(),
) {
    val transactions: List<Transaction>
        get() = minedTransactions + unconfirmedTransactions.values

    /** A lagging server must not move the chain tip back: it decides the fee and the confirmations. */
    fun withLatestHeight(height: Int) = copy(latestHeight = maxOf(latestHeight, height))
}

/**
 * The only door to a [ZcashWallet]. Every call is counted, because the SDK checks its own closed
 * flag when a call starts and never again — so closing must wait for the calls already inside.
 */
class ZcashSession internal constructor(
    val accountId: String,
    private val wallet: ZcashWallet,
    val dbAccountId: Int,
    networkPaused: Boolean,
    dispatcherProvider: DispatcherProvider,
    internal val supportsTransparent: Boolean,
    /**
     * False for a pristine account: its database already holds every address it ever issued, so
     * only the steady walk is owed.
     */
    private val deepSweepRequired: Boolean,
    internal val discovery: ZcashDiscoveryState,
    private val diagnostics: ZcashSessionDiagnostics,
    /** Why the post-quantum key is not in the database; the other pools sync without it. */
    val postQuantumKeyError: Throwable? = null,
) {
    private enum class Phase { ACTIVE, DRAINING, CLOSED }

    private class Operation(val syncGeneration: Int?)

    private data class LocalState(
        val balance: PoolBalance,
        val maxSpendable: Map<PoolSet, Long>,
        val minedTransactions: List<Transaction>,
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.io)
    private val logger = diagnostics.logger
    val serverUrl: String get() = diagnostics.serverUrl

    /** Server the wallet held when the latest [sync] entered; passes never overlap, so it is that pass's. */
    @Volatile
    var passServerUrl: String = diagnostics.serverUrl
        private set
    private val gate = Mutex()
    private val syncCancelGate = Mutex()
    private var phase = Phase.ACTIVE
    private var syncGeneration = 0
    private var syncCollector: Job? = null
    private val operations = MutableStateFlow(0)

    /**
     * Owns the whole mempool lifecycle. Start, pause, resume and the drain's stop are one
     * linearized transition, and a replacement job may only start once its predecessor has
     * finished — otherwise a cancelled subscription and its successor overlap on the native side.
     */
    private val mempoolGate = Mutex()
    private var mempoolJob: Job? = null
    private var mempoolPaused = networkPaused
    private val reportedMempoolErrors = mutableSetOf<String>()

    /** Backoff state owned by [ZcashSyncScheduler]; it dies together with the session. */
    var syncAttempts: Int = 0

    /** Touched only by the sync pass; passes never overlap. */
    private var networkFailureStreak = 0

    internal val privateLookup = ZcashSessionPrivateLookup(wallet, logger)

    private val transparentIndexGate = Mutex()

    @Volatile
    private var transparentIndexPrepared = false

    /**
     * Sync status and the local snapshot have one publication point. Consumers that react to
     * `Synced` therefore cannot observe the previous balance, history or chain height beside it.
     */
    private val _state = MutableStateFlow(ZcashSessionState())
    internal val state: StateFlow<ZcashSessionState> = _state.asStateFlow()

    /**
     * Depth the account still owes; unknown until the SDK's coverage record has been read, unless
     * the account is pristine.
     */
    @Volatile
    private var deepSweepOwed: Boolean? = if (deepSweepRequired) null else false

    /** Trim generation seen on the previous read, and the one a re-arm has been spent on. */
    private var seenTrim: Long = -1

    /** Written under [ZcashDiscoveryState.gate] by [isCovered], released off it by a failed walk. */
    @Volatile
    private var revalidatedTrim: Long = -1

    init {
        scope.launch { mempoolGate.withLock { startMempool() } }
    }

    suspend fun <T> withOperation(block: suspend (ZcashWallet) -> T): ZcashSessionResult<T> =
        runOperation(block)

    private suspend fun <T> runOperation(
        block: suspend (ZcashWallet) -> T,
    ): ZcashSessionResult<T> {
        if (enter() == null) return ZcashSessionResult.Unavailable
        try {
            return ZcashSessionResult.Success(block(wallet))
        } finally {
            leaveOperation()
            diagnostics.checkDatabase()
        }
    }

    /** Runs one sync pass. Only [ZcashSyncScheduler] calls it — syncs are serialized SDK-wide. */
    suspend fun sync(
        blockDownload: BlockDownload = BlockDownload(),
        publicLookup: PublicLookupConsent? = null,
    ): ZcashSessionResult<ZcashPassOutcome> = supervisorScope {
        var generation = 0
        val collector = async(start = CoroutineStart.LAZY) { collectSync(generation, blockDownload, publicLookup) }
        val operation = enter(collector)
        if (operation == null) {
            collector.cancel()
            return@supervisorScope ZcashSessionResult.Unavailable
        }
        generation = checkNotNull(operation.syncGeneration)
        try {
            collector.start()
            val outcome = collector.await()
            ZcashSessionResult.Success(if (isCurrentSync(generation)) outcome else ZcashPassOutcome.Cancelled)
        } catch (e: CancellationException) {
            if (isCurrentSync(generation)) throw e
            ZcashSessionResult.Success(ZcashPassOutcome.Cancelled)
        } finally {
            leaveSync(collector)
            diagnostics.checkDatabase()
        }
    }

    /** A pass that ends without reaching Synced or Failed was stopped. */
    private suspend fun collectSync(
        generation: Int,
        blockDownload: BlockDownload,
        publicLookup: PublicLookupConsent?,
    ): ZcashPassOutcome {
        logger.info("sync: start gen=$generation")
        val progress = SyncProgressLog(logger)
        var outcome: ZcashPassOutcome = ZcashPassOutcome.Cancelled
        try {
            wallet.sync(listOf(dbAccountId), blockDownload = blockDownload, publicLookup = publicLookup)
                .collect { state -> onSyncState(state, generation, progress)?.let { outcome = it } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            onSyncState(SyncState.Failed(e), generation, progress)?.let { outcome = it }
        }
        return outcome
    }

    /** Republishes what the local database already holds; nothing is fetched from the network. */
    suspend fun refresh(): ZcashSessionResult<Unit> = withOperation {
        readReportingFailure { publishLocalState(readLocalState()) }
    }

    /** Null when the session is unavailable, the account is missing, or the read failed. */
    suspend fun accountBirthHeight(): Int? = (withOperation {
        readReportingFailure { wallet.accounts().firstOrNull { it.id == dbAccountId }?.birthHeight }
    } as? ZcashSessionResult.Success)?.value

    /** A database failure is reported like a failed sync instead of escaping to the caller. */
    private suspend fun <T> readReportingFailure(read: suspend () -> T): T? = try {
        read()
    } catch (e: ZcashException) {
        diagnostics.syncFailed(e)
        _state.update { it.copy(syncState = SyncState.Failed(e)) }
        null
    }

    /**
     * One operation, so a drain cannot split the committed reservation from the broadcast. Only a failed
     * reservation is marked [NotBroadcastException]: past it, the bytes may already be out.
     */
    suspend fun broadcastReserved(outgoing: ZcashOutgoing): ZcashSessionResult<BroadcastResult> = withOperation {
        when (outgoing) {
            is ZcashOutgoing.Raw -> broadcastRaw(outgoing)
            is ZcashOutgoing.Signed -> broadcastSigned(outgoing)
        }
    }

    private suspend fun broadcastRaw(raw: ZcashOutgoing.Raw): BroadcastResult {
        reserveOrNotBroadcast { wallet.reserveForBroadcast(dbAccountId, raw.transaction, raw.requireOwnInputs) }
        publishLocalState(readLocalState())
        return broadcastAndRepublish {
            wallet.broadcast(dbAccountId, raw.transaction, raw.height, raw.requireOwnInputs)
        }
    }

    /** Once a send with a summary is reserved, a failure to reach the node is [BroadcastStatus.QUEUED]. */
    private suspend fun broadcastSigned(signed: ZcashOutgoing.Signed): BroadcastResult {
        val (signedPackage, plan, summary) = signed
        val txid = reserveOrNotBroadcast { wallet.reserveForBroadcast(dbAccountId, signedPackage, summary) }
        return try {
            rememberSentAddresses(signedPackage, plan, summary?.recipients.orEmpty())
            publishLocalState(readLocalState())
            broadcastAndRepublish { wallet.broadcast(dbAccountId, signedPackage, plan.height, summary) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (summary == null) throw e
            logger.warningSanitized("Kept send not broadcast yet", e)
            BroadcastResult(errorCode = 0, message = txid, status = BroadcastStatus.QUEUED)
        }
    }

    private suspend fun broadcastAndRepublish(broadcast: suspend () -> BroadcastResult): BroadcastResult =
        broadcast().also {
            if (it.inputsReleased) readReportingFailure { publishLocalState(readLocalState()) }
        }

    /**
     * Only history shows these addresses, so failing to keep them must not stop the send. The SDK
     * remembers a two-step TEX payment itself, under its second transaction.
     */
    private suspend fun rememberSentAddresses(
        signedPackage: PreparedTransaction,
        plan: TransactionPlan,
        addresses: List<String>,
    ) {
        if (addresses.isEmpty() || plan.steps > 1) return
        try {
            wallet.rememberSentAddresses(dbAccountId, wallet.extract(signedPackage), addresses)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.warningSanitized("Remembering the sent addresses failed", e)
        }
    }

    private suspend fun <T> reserveOrNotBroadcast(reserve: suspend () -> T): T = try {
        reserve()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        throw NotBroadcastException(e)
    }

    /** Runs [prepare] once per session; a failed run is not remembered, so the next caller retries it. */
    internal suspend fun prepareTransparentIndexOnce(prepare: suspend (ZcashWallet) -> Unit) {
        if (!supportsTransparent || transparentIndexPrepared) return
        transparentIndexGate.withLock {
            if (transparentIndexPrepared) return
            check(withOperation(prepare) is ZcashSessionResult.Success) { "Zcash wallet session is unavailable" }
            transparentIndexPrepared = true
        }
    }

    /**
     * Ensures the account's transparent address space has been walked for [epoch]. Two callers
     * never run the same walk twice — the second joins the first — and a newer epoch chains
     * behind a walk in flight instead of starting a second one beside it, so at most one native
     * walk exists per session at any moment. [publicLookup] is for a walk this call starts.
     */
    suspend fun discoverForEpoch(epoch: Int, publicLookup: PublicLookupConsent? = null): Boolean {
        if (!supportsTransparent) return true
        // A private walk in flight cannot stand in for the public one this call may make.
        if (publicLookup != null) discovery.gate.withLock { discovery.current }?.deferred?.join()
        while (true) {
            val run = discovery.gate.withLock {
                if (isCovered(epoch)) return true
                discovery.demanded = maxOf(discovery.demanded, epoch)
                discovery.current?.takeIf { it.deferred.isActive } ?: newRun(discovery.demanded, publicLookup)
            }
            val outcome = run.deferred.await()
            if (run.epoch >= epoch) return outcome
            // An older run finished: loop and start ONE walk for the newest epoch demanded —
            // never one per waiter, and never beside the run in flight.
        }
    }

    /**
     * Covered means this epoch was walked, at the depth the account owes, over a database no
     * trim has invalidated since. Caller holds [ZcashDiscoveryState.gate].
     */
    private suspend fun isCovered(epoch: Int): Boolean {
        if (discovery.discoveredEpoch.value < epoch || owesDeepSweep()) return false
        val coverage = withOperation { wallet.transparentCoverage(dbAccountId) }
        if (coverage !is ZcashSessionResult.Success) return false
        if (coverage.value.certified) return true
        val trim = coverage.value.trim
        val settled = trim == seenTrim
        seenTrim = trim
        if (!settled || revalidatedTrim == trim) return true
        revalidatedTrim = trim
        return false
    }

    /**
     * Read on first use rather than at session open, so a walk can never start against an
     * unread default — and a failed read stays uncached, to be asked again on the next call.
     * Caller holds [ZcashDiscoveryState.gate].
     */
    private suspend fun owesDeepSweep(): Boolean {
        deepSweepOwed?.let { return it }
        val coverage = withOperation { wallet.transparentCoverage(dbAccountId) }
        if (coverage !is ZcashSessionResult.Success) return true
        return (coverage.value.gap < DEEP_GAP_LIMIT).also { deepSweepOwed = it }
    }

    /** Caller holds [ZcashDiscoveryState.gate]. */
    private suspend fun newRun(epoch: Int, publicLookup: PublicLookupConsent?): DiscoveryRun {
        val deep = owesDeepSweep()
        return DiscoveryRun(epoch, scope.async { runDiscovery(epoch, deep, publicLookup) })
            .also { discovery.current = it }
    }

    private suspend fun runDiscovery(epoch: Int, deep: Boolean, publicLookup: PublicLookupConsent?): Boolean {
        zcashLogger.i { "Transparent discovery started deep=$deep epoch=$epoch" }
        logger.info("discovery: start deep=$deep epoch=$epoch")
        val started = TimeSource.Monotonic.markNow()
        var succeeded = false
        var added = -1
        try {
            val outcome = withOperation {
                added = wallet.discoverTransparentAddresses(
                    dbAccountId,
                    if (deep) DEEP_GAP_LIMIT else STEADY_GAP_LIMIT,
                    DISCOVERY_CONCURRENCY,
                    publicLookup,
                )
                // Read back rather than assumed: the SDK wrote the record, and it is the only
                // thing that decides whether the obligation is discharged. A pristine account owes
                // nothing, so its steady record must not re-arm a deep obligation.
                if (deepSweepRequired) {
                    deepSweepOwed = wallet.transparentCoverage(dbAccountId).gap < DEEP_GAP_LIMIT
                }
                discovery.discoveredEpoch.update { maxOf(it, epoch) }
                // Strictly increasing, unlike the epoch: a revalidation walk of an epoch already
                // published must still reach a Receive screen showing the fallback.
                discovery.completedWalks.update { it + 1 }
            }
            succeeded = outcome is ZcashSessionResult.Success
            return succeeded && deepSweepOwed == false
        } finally {
            // A re-arm that bought nothing is given back, so the retry cadence can spend it again.
            if (!succeeded) revalidatedTrim = -1
            val summary = "deep=$deep succeeded=$succeeded " +
                "elapsed=${started.elapsedNow().inWholeMilliseconds}ms added=$added"
            zcashLogger.i { "Transparent discovery finished $summary" }
            logger.info("discovery: finish $summary")
        }
    }

    /**
     * Moves the open wallet to [server] in place. The caller serializes this with [close]; a pass
     * or a mempool stream started before the switch holds the old server, so both are restarted.
     */
    suspend fun switchServer(server: ServerConfig) {
        try {
            // Under the gate a pass enters by, so no pass runs on one server while reporting another.
            gate.withLock {
                wallet.setServer(server)
                diagnostics.serverUrl = server.url
            }
        } catch (e: ZcashException) {
            logger.warningSanitized("server: switch failed", e)
            return
        }
        stopSync(invalidateState = true)
        mempoolGate.withLock {
            stopMempool()
            startMempool()
        }
        logger.info("server: switched to ${sanitizeNetworkUrl(server.url)}")
    }

    /** Cancellation is SDK-wide, so it may only be issued while this session is syncing. */
    suspend fun cancelSync() = stopSync(invalidateState = true)

    /**
     * Stops taking work, stops the mempool subscription and waits for the calls already inside.
     * A standalone drain returns to service on timeout; the manager can keep it dormant until it
     * has revalidated that an adapter still owns it.
     */
    suspend fun drain(timeoutMs: Long, reactivateOnTimeout: Boolean = true): Boolean {
        gate.withLock {
            if (phase == Phase.CLOSED) return true
            phase = Phase.DRAINING
            syncGeneration++
            // Not Stopped: a holder still observing a draining session must see it go away.
            _state.update { it.copy(syncState = SyncState.Failed(AdapterStoppedException())) }
        }
        stopSync(invalidateState = false)
        val drained = withTimeoutOrNull(timeoutMs) {
            mempoolGate.withLock { stopMempool() }
            operations.first { it == 0 }
        } != null
        if (!drained && reactivateOnTimeout) reactivate()
        return drained
    }

    /** The subscription is network work, so it follows the same offline switch as the sync. */
    suspend fun pauseMempool() = mempoolGate.withLock {
        mempoolPaused = true
        stopMempool()
    }

    suspend fun resumeMempool() = mempoolGate.withLock {
        mempoolPaused = false
        startMempool()
    }

    /** Valid only once [drain] has reported success. */
    suspend fun close() {
        gate.withLock { phase = Phase.CLOSED }
        wallet.close()
        scope.cancel()
    }

    private suspend fun enter(collector: Job? = null): Operation? = gate.withLock {
        if (phase != Phase.ACTIVE) return@withLock null
        operations.update { it + 1 }
        val generation = if (collector != null) {
            _state.update { it.copy(syncState = SyncState.Connecting) }
            syncCollector = collector
            passServerUrl = diagnostics.serverUrl
            syncGeneration
        } else {
            null
        }
        Operation(generation)
    }

    private suspend fun stopSync(invalidateState: Boolean) = syncCancelGate.withLock {
        var closing = false
        val collector = gate.withLock {
            if (invalidateState) {
                syncGeneration++
                _state.update { it.copy(syncState = SyncState.Stopped) }
            }
            // An address walk is not a pass, and left alone it would go on asking for the whole drain.
            closing = phase == Phase.DRAINING && operations.value > 0
            syncCollector
        }
        if (collector == null && !closing) return@withLock
        logger.info("sync: cancelled")
        collector?.cancel()
        withContext(NonCancellable) { wallet.cancelSync() }
    }

    private suspend fun leaveSync(collector: Job) {
        gate.withLock {
            if (syncCollector === collector) syncCollector = null
        }
        leaveOperation()
    }

    private fun leaveOperation() {
        operations.update { it - 1 }
    }

    internal suspend fun reactivate() {
        gate.withLock {
            if (phase != Phase.DRAINING) return
            phase = Phase.ACTIVE
            _state.update { it.copy(syncState = SyncState.Connecting) }
        }
        // The restart waits for the native reader that outlived the timeout; drain() must not wait
        // with it, or the timeout it promised would be void.
        scope.launch { mempoolGate.withLock { startMempool() } }
    }

    /** Returns the pass outcome once [state] settles it. */
    private suspend fun onSyncState(
        state: SyncState,
        generation: Int,
        progress: SyncProgressLog,
    ): ZcashPassOutcome? {
        if (!isCurrentSync(generation)) return null
        return when (state) {
            is SyncState.Syncing -> {
                progress.onSyncing(state)
                publishState(generation) { it.copy(syncState = state).withLatestHeight(state.target) }
                null
            }

            SyncState.Synced -> {
                val localState = readLocalState()
                progress.onSynced()
                networkFailureStreak = 0
                publishState(generation) { it.withLocalState(localState).copy(syncState = state) }
                ZcashPassOutcome.Synced
            }

            is SyncState.Failed -> {
                diagnostics.syncFailed(state.error)
                val published = isFailureShown(state.error)
                if (published) publishState(generation) { it.copy(syncState = state) }
                ZcashPassOutcome.Failed(state.error, published)
            }

            else -> {
                publishState(generation) { it.copy(syncState = state) }
                null
            }
        }
    }

    /** A lone network break is retried quietly; the previous state stays on screen meanwhile. */
    private fun isFailureShown(error: Throwable): Boolean {
        if (!error.isZcashNetworkFailure()) {
            networkFailureStreak = 0
            return true
        }
        networkFailureStreak++
        return networkFailureStreak >= FAILURES_BEFORE_SHOWN
    }

    private suspend fun isCurrentSync(generation: Int): Boolean =
        gate.withLock { syncGeneration == generation }

    private suspend fun publishState(
        generation: Int,
        transform: (ZcashSessionState) -> ZcashSessionState,
    ) {
        gate.withLock {
            if (syncGeneration == generation) _state.update(transform)
        }
    }

    private suspend fun readLocalState() = LocalState(
        balance = wallet.balance(dbAccountId, CONFIRMATIONS),
        maxSpendable = SPENDING_POOL_SETS.associateWith {
            wallet.maxSpendable(dbAccountId, it, CONFIRMATIONS)
        },
        minedTransactions = wallet.transactions(dbAccountId),
    )

    private fun publishLocalState(localState: LocalState) {
        _state.update { it.withLocalState(localState) }
    }

    private fun ZcashSessionState.withLocalState(localState: LocalState) = copy(
        balance = localState.balance,
        maxSpendable = localState.maxSpendable,
        minedTransactions = localState.minedTransactions,
        unconfirmedTransactions = unconfirmedTransactions - localState.minedTransactions.txids(),
    )

    /**
     * Keeps unconfirmed transactions and the chain tip flowing between syncs. It is an ordinary
     * counted operation: the drain is what proves the native reader has actually stopped.
     * A predecessor that is still finishing its cancellation is awaited, never skipped — a
     * cancelled [drain] leaves exactly that state behind and the session must not end up silently
     * unsubscribed. Callers must hold [mempoolGate].
     */
    private suspend fun startMempool() {
        if (mempoolPaused || mempoolJob?.isActive == true) return
        stopMempool()
        mempoolJob = scope.launch {
            var attempt = 0
            while (isActive) {
                val failed = try {
                    val outcome = withOperation { it.mempool().collect { event -> onMempoolEvent(event) } }
                    if (outcome is ZcashSessionResult.Unavailable) return@launch
                    false
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    val errorName = e.zcashErrorName
                    if (reportedMempoolErrors.add(errorName)) {
                        zcashLogger.e { "Mempool subscription failed error=$errorName" }
                        logger.warningSanitized("Mempool subscription failed", e)
                    }
                    true
                }
                attempt = if (failed) attempt + 1 else 0
                delay(zcashRestartDelayFor(attempt, MEMPOOL_RETRY_BASE_MS, MEMPOOL_RETRY_MAX_MS))
            }
        }
    }

    /** Callers must hold [mempoolGate]. */
    private suspend fun stopMempool() {
        mempoolJob?.cancelAndJoin()
        mempoolJob = null
    }

    private fun onMempoolEvent(event: MempoolEvent) {
        when (event) {
            // An epoch only opens a new observation window; it proves nothing about mining, so
            // it must not drop anything from the set.
            is MempoolEvent.Epoch -> _state.update { it.withLatestHeight(event.height) }
            is MempoolEvent.Unconfirmed -> rememberIncoming(event)
        }
    }

    /**
     * Only transactions some pool of ours receives in: an event about our own spend carries neither
     * the recipient nor the fee, and its memo belongs to the note being spent. Outgoing ones are the
     * pending rows' job; a move between our own pools is incoming for the receiving wallet.
     */
    private fun rememberIncoming(event: MempoolEvent.Unconfirmed) {
        val poolValues = event.notes.filter { it.account == dbAccountId }
            .groupingBy { it.pool }
            .fold(0L) { sum, note -> sum + note.value }
        if (poolValues.values.none { it > 0 } || isKnown(event.txid)) return

        val transaction = unconfirmedTransaction(event, poolValues)
        _state.update {
            it.copy(unconfirmedTransactions = it.unconfirmedTransactions + (event.txid to transaction))
        }
        scope.launch {
            delay(UNCONFIRMED_TTL_MS)
            // Only this incarnation expires: a re-announced txid carries its own TTL.
            _state.update { current ->
                if (current.unconfirmedTransactions[event.txid] !== transaction) current
                else current.copy(
                    unconfirmedTransactions = current.unconfirmedTransactions - event.txid
                )
            }
        }
    }

    private fun isKnown(txid: String) = _state.value.let { current ->
        txid in current.unconfirmedTransactions || current.minedTransactions.any { it.txid == txid }
    }

    /**
     * Height `0` is what marks the row unmined for the whole history pipeline, so an unconfirmed
     * transaction needs no separate model and no second mapping.
     */
    private fun unconfirmedTransaction(event: MempoolEvent.Unconfirmed, poolValues: Map<Pool, Long>) =
        Transaction(
            id = 0,
            txid = event.txid,
            height = 0,
            time = Clock.System.now().epochSeconds,
            value = poolValues.values.sum(),
            memo = event.notes.firstOrNull { it.account == dbAccountId && it.value > 0 && it.memo != null }?.memo,
            fee = 0,
            totalReceived = poolValues.values.filter { it > 0 }.sum(),
            isChange = false,
            recipient = null,
            poolValues = poolValues,
        )

    private fun List<Transaction>.txids() = mapTo(mutableSetOf()) { it.txid }

    internal companion object {
        const val CONFIRMATIONS = 10
        const val FAILURES_BEFORE_SHOWN = 2

        /** One per address spec, so a spec added later cannot be left without a maximum. */
        val SPENDING_POOL_SETS: List<PoolSet> =
            TokenType.AddressSpecType.entries.map { it.pools() }.distinct()
        const val MEMPOOL_RETRY_BASE_MS = 5_000L
        const val MEMPOOL_RETRY_MAX_MS = 60_000L
        // Chain expiry is 40 blocks before NU7 and 120 after, about 50 minutes either way, after
        // which the transaction can no longer be mined at all.
        const val UNCONFIRMED_TTL_MS = 60 * 60 * 1000L

        /** Consecutive-unused-index limit for the account's first, recovery-scoped walk. */
        const val DEEP_GAP_LIMIT = 500

        /** Consecutive-unused-index limit for every walk once the deep sweep has landed. */
        const val STEADY_GAP_LIMIT = 20

        /** Probes in flight per batch; the SDK halves it on server errors. */
        const val DISCOVERY_CONCURRENCY = 32
    }
}

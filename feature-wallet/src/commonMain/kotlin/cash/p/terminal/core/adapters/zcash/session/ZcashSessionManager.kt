package cash.p.terminal.core.adapters.zcash.session

import cash.p.terminal.core.NetworkSettingsStorage
import cash.p.terminal.core.adapters.zcash.ZcashSessionDiagnostics
import cash.p.terminal.core.adapters.zcash.zcashAppLogger
import cash.p.terminal.core.managers.NetworkErrorTracker
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.ZcashPrivateLookupManager
import cash.p.terminal.core.managers.ZcashServerManager
import cash.p.terminal.core.managers.isNetworkPaused
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.core.zcashAddressSpecs
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.withContext

/**
 * One [ZcashSession] per account, shared by that account's adapters. Opening the same database
 * twice would hand out two handles onto one native pool, so the registry is the only way in.
 */
class ZcashSessionManager(
    private val walletOpener: ZcashWalletOpener,
    private val scheduler: ZcashSyncScheduler,
    private val offlineModeManager: OfflineModeManager,
    private val dispatcherProvider: DispatcherProvider,
    private val networkErrorTracker: NetworkErrorTracker,
    private val serverManager: ZcashServerManager,
    private val privateLookupManager: ZcashPrivateLookupManager,
    private val failureReporter: ZcashDatabaseFailureReporter,
    private val localStorage: NetworkSettingsStorage,
) {
    private class Entry(val session: ZcashSession, var refCount: Int)

    private val mutex = Mutex()

    /** Serializes closes so a removed-but-still-draining session is never reported as closed. */
    private val closeGate = Mutex()
    private val sessions = mutableMapOf<String, Entry>()

    /**
     * One discovery memo per account, outliving any one session — a session closes on every
     * screen visit, but the account's discovery progress must not be forgotten with it. Removed
     * only when the account's data is dropped ([closeForErase]), never on an ordinary [release].
     */
    private val discoveryStates = ConcurrentHashMap<String, ZcashDiscoveryState>()

    /**
     * The entry a close took out of [sessions]. Adapters release asynchronously, so one may let go
     * during the drain: without this it would find nothing, skip its decrement, and the entry the
     * timeout puts back would count a holder that is already gone.
     */
    private var closing: Entry? = null

    init {
        val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.io)
        scope.launch {
            serverManager.serverSelectedFlow.collect {
                updateSessions { it.switchServer(serverManager.serverConfig(localStorage.torEnabled)) }
            }
        }
        scope.launch {
            privateLookupManager.changedFlow.collect {
                updateSessions { it.setPrivateLookup(privateLookupManager.config) }
            }
        }
    }

    /**
     * An opening waits out a close in progress: the closing session is out of [sessions] while it
     * drains, so opening now would put a second native handle on the database it still reads.
     */
    suspend fun acquire(wallet: Wallet): ZcashSession = closeGate.withLock {
        val accountId = wallet.account.id
        val session = reuse(accountId) ?: open(wallet)
        session.reactivate()
        scheduler.enqueue(session)
        session
    }

    private suspend fun reuse(accountId: String): ZcashSession? = mutex.withLock {
        sessions[accountId]?.let { entry ->
            entry.refCount++
            entry.session
        }
    }

    private suspend fun open(wallet: Wallet): ZcashSession {
        val accountId = wallet.account.id
        val opened = walletOpener.open(wallet)
        val supportsTransparent = wallet.account.type.zcashAddressSpecs().contains(AddressSpecType.Transparent)
        // Offline mode is a property of the account, not of the adapter that happened to ask
        // first: a session opened while paused must not start any network work at all.
        val networkPaused = offlineModeManager.isNetworkPaused(accountId, BlockchainType.Zcash)
        return ZcashSession(
            accountId = accountId,
            wallet = opened.wallet,
            dbAccountId = opened.dbAccountId,
            networkPaused = networkPaused,
            dispatcherProvider = dispatcherProvider,
            supportsTransparent = supportsTransparent,
            deepSweepRequired = opened.deepSweepRequired,
            discovery = discoveryState(wallet),
            diagnostics = ZcashSessionDiagnostics(
                zcashAppLogger(accountId), networkErrorTracker, accountId, opened.serverUrl, failureReporter
            ),
            postQuantumKeyError = opened.postQuantumKeyError,
        ).also { session -> mutex.withLock { sessions[accountId] = Entry(session, 1) } }
    }

    /** The account's memo, with or without an open session: a Receive screen subscribes before one exists. */
    internal fun discoveryState(wallet: Wallet): ZcashDiscoveryState =
        discoveryStates.getOrPut(wallet.account.id) { ZcashDiscoveryState() }

    /** Starts the next pass at once; with [publicLookup] that pass may look the addresses up in public. */
    suspend fun syncNow(accountId: String, publicLookup: Boolean = false) {
        // Under [closeGate]: a wallet still opening is waited for, one being closed is not asked.
        if (publicLookup) {
            closeGate.withLock { mutex.withLock { sessions[accountId] }?.session?.privateLookup?.allowPublicOnce() }
        }
        scheduler.wakeUp()
    }

    /**
     * Takes the session the caller actually holds: an erase drops the entry while adapters still
     * reference it, and their release must not close whatever session replaced it.
     */
    suspend fun release(session: ZcashSession) {
        mutex.withLock {
            val entry = entryOf(session) ?: return
            entry.refCount = (entry.refCount - 1).coerceAtLeast(0)
            if (entry.refCount > 0) return
        }
        withContext(NonCancellable) {
            closeGate.withLock {
                val entry = mutex.withLock {
                    sessions[session.accountId]
                        ?.takeIf { it.session === session && it.refCount == 0 }
                        ?.let(::takeForClose)
                } ?: return@withLock
                close(entry)
            }
        }
    }

    /**
     * Closes the session whoever still holds it — the eraser owns the database next, and an
     * adapter releases asynchronously. False means the drain timed out: nothing was closed and the
     * account is back in service.
     *
     * The account's discovery memo is dropped whenever this reports the session gone — whether an
     * open session was actually drained, or the account had none open at all — because either way
     * the database the memo describes is about to be deleted. So is its native pool released, which
     * outlives the session and on Windows keeps the files from being deleted.
     */
    suspend fun closeForErase(accountId: String): Boolean = closeGate.withLock {
        val entry = mutex.withLock { sessions[accountId]?.let(::takeForClose) }
        val closed = entry?.let { close(it) } ?: true
        if (closed) {
            discoveryStates.remove(accountId)
            releaseDatabase(accountId)
        }
        closed
    }

    /** A failure leaves the files held, and the eraser's own delete then reports it. */
    private suspend fun releaseDatabase(accountId: String) {
        val released = tryOrNull { walletOpener.releaseDatabase(accountId) }
        if (released != true) zcashAppLogger(accountId).warning("erase: database not released ($released)")
    }

    /**
     * Under [closeGate], so a session opened concurrently is either opened with the new setting or
     * already registered here and updated.
     */
    private suspend fun updateSessions(update: suspend (ZcashSession) -> Unit) {
        closeGate.withLock {
            mutex.withLock { sessions.values.map { it.session } }.forEach { update(it) }
        }
        scheduler.wakeUp()
    }

    /**
     * The move out of [sessions] and into [closing] is one critical section: a release that took
     * [mutex] in between would find the entry in neither and lose its decrement.
     * Callers must hold [mutex] and [closeGate].
     */
    private fun takeForClose(entry: Entry): Entry = entry.also {
        sessions.remove(it.session.accountId)
        closing = it
    }

    /**
     * The entry is put back unchanged on timeout: its reference count belongs to adapters that
     * never let go, and a fresh count would let the next release close the session under them.
     * Callers must hold [closeGate] and must have parked the entry with [takeForClose] — an
     * absent entry is what tells the eraser the session is gone, so it may not be observable
     * while a close is still draining.
     */
    private suspend fun close(entry: Entry): Boolean = withContext(NonCancellable) {
        val session = entry.session
        try {
            scheduler.remove(session)
            if (session.drain(DRAIN_TIMEOUT_MS, reactivateOnTimeout = false)) {
                session.close()
                true
            } else {
                mutex.withLock {
                    sessions[session.accountId] = entry
                    if (entry.refCount > 0) {
                        session.reactivate()
                        scheduler.enqueue(session)
                    }
                }
                false
            }
        } finally {
            mutex.withLock { if (closing === entry) closing = null }
        }
    }

    /** Callers must hold [mutex]. */
    private fun entryOf(session: ZcashSession): Entry? =
        (sessions[session.accountId] ?: closing)?.takeIf { it.session === session }

    private companion object {
        const val DRAIN_TIMEOUT_MS = 30_000L
    }
}

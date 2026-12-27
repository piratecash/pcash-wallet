package cash.p.terminal.modules.walletconnect

import cash.p.terminal.core.managers.DeletedAccountsListener
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.core.storage.liveAccountIds
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.core.utils.Utils
import cash.p.terminal.modules.walletconnect.request.WCRequest
import cash.p.terminal.modules.walletconnect.request.WCRequestKey
import cash.p.terminal.modules.walletconnect.request.WCRequestTracker
import cash.p.terminal.modules.walletconnect.request.isExpired
import cash.p.terminal.modules.walletconnect.request.key
import cash.p.terminal.modules.walletconnect.storage.WCSentTransactionStorage
import cash.p.terminal.modules.walletconnect.storage.WCSessionStorage
import cash.p.terminal.modules.walletconnect.storage.WalletConnectSentTransaction
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_Error_RequestNotFoundError
import cash.p.terminal.resources.wallet_connect_request_already_answered
import cash.p.terminal.resources.wallet_connect_request_expired
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import co.touchlab.kermit.Logger
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.Translator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactive.asFlow
import org.jetbrains.compose.resources.StringResource
import java.util.concurrent.atomic.AtomicBoolean

class WCSessionManager(
    private val accountManager: IAccountManager,
    private val storage: WCSessionStorage,
    private val sentTransactions: WCSentTransactionStorage,
    private val router: StorageRouter,
    private val requestHandler: WCWalletRequestHandler,
    private val requestTracker: WCRequestTracker,
    private val availability: WalletConnectAvailability,
    private val dispatcherProvider: DispatcherProvider,
) : DeletedAccountsListener {
    private val logger = Logger.withTag("WCSessionManager")

    private val _sessionsFlow = MutableStateFlow<List<Wallet.Model.Session>>(emptyList())
    val sessionsFlow: StateFlow<List<Wallet.Model.Session>>
        get() = _sessionsFlow

    private val _pendingRequestCountFlow = MutableStateFlow(0)
    val pendingRequestCountFlow: StateFlow<Int>
        get() = _pendingRequestCountFlow

    val sessions: List<Wallet.Model.Session>
        get() {
            if (!availability.isAvailable) return emptyList()
            val accountId = accountManager.activeAccount?.id ?: return emptyList()
            return WCDelegate.getActiveSessions().filter { it.ownerAccountId == accountId }
        }

    private var knownRequests = setOf<WCRequestKey>()

    // Fixed at the first sync: an approval settling later must not pass for a session from before the update.
    private var settledUnrecordedTopics: Set<String>? = null

    private val collectorsStarted = AtomicBoolean(false)

    /** Again after the desktop erased the storage and opened a new one. */
    suspend fun start() {
        // Waiting for WalletKit to be initialized in App
        Utils.waitUntil(5_000, 100) {
            try {
                WCDelegate.getActiveSessions()
                sentTransactions.firstStartMillis()
                syncSessions()
                true
            } catch (e: Exception) {
                false
            }
        }
        if (collectorsStarted.compareAndSet(false, true)) startCollectors()
    }

    private fun startCollectors() {
        val activeAccountFlow = accountManager.activeAccountStateFlow
            .filterIsInstance<ActiveAccountState.ActiveAccount>()

        collectEach(accountManager.activeAccountStateFlow) {
            if (it is ActiveAccountState.ActiveAccount) syncSessions() else hideSessions()
        }
        // The first value is the account loaded at start, not a change.
        collectEach(activeAccountFlow.map { it.account?.id }.distinctUntilChanged().drop(1)) {
            WCDelegate.dropPendingProposal()
        }
        collectEach(WCDelegate.pendingRequestEvents) { syncPendingRequest() }
        collectEach(accountManager.accountsDeletedFlowable.asFlow()) { handleDeletedAccounts() }
        collectEach(WCDelegate.walletEvents) { syncSessions() }
    }

    /** A failed event is skipped: desktop closes the storage under a running collector on a wipe or a switch. */
    private fun <T> collectEach(events: Flow<T>, action: (T) -> Unit) = dispatcherProvider.applicationScope.launch {
        events.collect {
            try {
                action(it)
            } catch (e: Exception) {
                logger.w { "Failed to sync sessions: ${e::class.simpleName}" }
            }
        }
    }

    private fun hideSessions() {
        _sessionsFlow.value = emptyList()
        _pendingRequestCountFlow.value = 0
    }

    private fun syncSessions() {
        migrateOwnerlessSessions()

        val current = sessions
        try {
            knownRequests = syncPendingRequest().keys()
        } finally {
            // After the counter, which must not show the previous account's requests next to new sessions.
            _sessionsFlow.value = current
        }
    }

    /** Sessions approved before the SDK stored their owner. */
    private fun migrateOwnerlessSessions() {
        val ownerless = WalletKit.getAllSessionsForMigration().filter { it.ownerAccountId == null }
        if (ownerless.isEmpty()) return

        val recordedOwners = storage.getAllSessions().associate { it.topic to it.accountId }
        val liveAccountIds = router.liveAccountIds().toSet()
        // While an account is being deleted it stays active for a moment.
        val activeAccountId = accountManager.activeAccount?.id?.takeIf { it in liveAccountIds }
        val settledUnrecorded = settledUnrecordedTopics
            ?: ownerless.filter { it.isAcknowledged && it.topic !in recordedOwners }.map { it.topic }.toSet()
                .also { settledUnrecordedTopics = it }

        ownerless.forEach { (topic) ->
            val recordedOwner = recordedOwners[topic]
            when {
                recordedOwner != null && recordedOwner in liveAccountIds -> migrate(topic, recordedOwner)
                topic in settledUnrecorded -> activeAccountId?.let { migrate(topic, it) }
                else -> migrate(topic, owner = null)
            }
        }
    }

    /** A session that ends up without an [owner] is deleted. */
    private fun migrate(topic: String, owner: String?) {
        try {
            if (owner != null) WalletKit.setSessionOwner(topic, owner) else WalletKit.deleteSessionLocally(topic)
        } catch (e: Exception) {
            // It stays ownerless, so nobody sees it, and the next sync tries again.
            logger.w { "Failed to migrate a session: ${e::class.simpleName}" }
        }
    }

    private fun handleDeletedAccounts() {
        accountManager.getDeletedAccountIds().forEach { accountId ->
            try {
                onAccountDeleted(accountId)
            } catch (e: Exception) {
                // DeletedAccountsCleanup repeats it while the deleted account is still recorded.
                logger.w { "Failed to delete sessions of a deleted account: ${e::class.simpleName}" }
            }
        }
        syncSessions()
    }

    override fun onAccountDeleted(accountId: String) {
        // Thrown, so that the account stays recorded as deleted and its sessions are deleted at the next start.
        check(availability.isAvailable) { "WalletConnect is unavailable" }
        WalletKit.deleteSessionsLocally(accountId)
        sentTransactions.deleteAll(accountId)
    }

    private fun syncPendingRequest(): List<WCRequest> {
        forgetSettledTransactions()
        return pendingRequests().also { _pendingRequestCountFlow.value = it.size }
    }

    /** A request that is no longer pending was answered or has expired: nobody can send for it again. */
    private fun forgetSettledTransactions() {
        val accountId = accountManager.activeAccount?.id ?: return
        try {
            // Read before the pending list, so that a transaction recorded meanwhile cannot look settled.
            val recorded = sentTransactions.getAll(accountId)
            val pending = recorded.map { it.topic }.distinct()
                .flatMap { WalletKit.getPendingListOfSessionRequests(it) }
                .map { it.key }.toSet()
            val settled = recorded.filterNot { it.key in pending || requestTracker.isBusy(it.key) }
            if (settled.isNotEmpty()) sentTransactions.delete(accountId, settled)
        } catch (e: Exception) {
            logger.w { "Failed to clean up sent transactions: ${e::class.simpleName}" }
        }
    }

    private val WalletConnectSentTransaction.key get() = WCRequestKey(topic, requestId)

    private fun pendingRequests(): List<WCRequest> = sessions.flatMap(::pendingRequests)

    /** Requests of the active account's session that wait for the user's decision. */
    fun pendingRequests(topic: String): List<WCRequest> =
        sessions.find { it.topic == topic }?.let(::pendingRequests).orEmpty()

    private fun pendingRequests(session: Wallet.Model.Session): List<WCRequest> {
        val ownerAccountId = session.ownerAccountId ?: return emptyList()
        return WalletKit.getPendingListOfSessionRequests(session.topic)
            .filterNot { requestTracker.isClosed(it.key) || it.isExpired }
            .mapNotNull { requestHandler.screen(it, session, ownerAccountId) }
    }

    /** The first request not seen before; [delivered] may belong to another account or be an older one. */
    fun takeNewRequest(delivered: Wallet.Model.SessionRequest): WCRequest? {
        WCDelegate.getActiveSessions().find { it.topic == delivered.topic }
            ?.let { requestHandler.rejectIfInvalid(delivered, it) }

        val pending = pendingRequests()
        val newRequest = pending.firstOrNull { it.key !in knownRequests }
        knownRequests = pending.keys()
        return newRequest
    }

    /** The first request to show by itself; one that may already be sent waits in its session. */
    fun nextRequestToShow(): WCRequest? = pendingRequests().firstOrNull {
        !requestTracker.isShown(it.key) && !hasSentTransaction(it) && isSiteChecked(it)
    }

    /** The SDK lists a request before it has checked the site, and the page would miss a scam warning. */
    private fun isSiteChecked(request: WCRequest) = WalletKit.getVerifyContext(request.id) != null

    fun onShown(request: WCRequest) = requestTracker.onShown(request.key)

    /** Why the user can no longer decide on [request], or null while they can. */
    fun findRequestError(request: WCRequest): RequestDataError? = when {
        requestTracker.isDecided(request.key) -> RequestDataError.RequestAlreadyAnswered
        sessions.none { it.topic == request.topic && it.ownerAccountId == request.ownerAccountId } ->
            RequestDataError.RequestNotFoundError
        request.sessionRequest.isExpired -> RequestDataError.RequestExpired
        WalletKit.getPendingListOfSessionRequests(request.topic).none { it.key == request.key } ->
            RequestDataError.RequestAlreadyAnswered
        else -> null
    }

    fun ensureRequestValid(request: WCRequest) {
        findRequestError(request)?.let { throw it }
    }

    /** Every decision starts here: it throws unless the request is valid and nobody else is handling it. */
    fun startHandling(request: WCRequest) {
        ensureRequestValid(request)
        if (!requestTracker.startHandling(request.key)) throw RequestDataError.RequestAlreadyAnswered
    }

    fun finishHandling(request: WCRequest) = requestTracker.finishHandling(request.key)

    /** Called as soon as the transaction is sent: from now on the request can only be answered. */
    fun onSubmitted(request: WCRequest) {
        requestTracker.onSubmitted(request.key)
        WCDelegate.refreshPendingRequests()
    }

    /** True when a transaction for [request] was signed and may have reached the network. */
    fun hasSentTransaction(request: WCRequest): Boolean = tryOrNull { sentTransactions.find(request) } != null

    /**
     * For a page that closes right after: a request that can no longer be answered needs no rejection,
     * and one whose transaction may have been sent must not get it.
     */
    fun reject(request: WCRequest) {
        dispatcherProvider.applicationScope.launch {
            try {
                handling(request) {
                    check(sentTransactions.find(request) == null) { "Its transaction may have been sent" }
                    WCDelegate.rejectRequest(request.topic, request.id)
                }
            } catch (e: Throwable) {
                logger.w { "Request ${request.id} was not rejected: ${e::class.simpleName}" }
            }
        }
    }

    /** True while the decision on [request] is being carried out. */
    fun busyFlow(request: WCRequest) = requestTracker.busyFlow(request.key)

    private fun List<WCRequest>.keys() = map { it.key }.toSet()

    open class RequestDataError(private val text: StringResource? = null) : Throwable() {
        override val message: String?
            get() = text?.let { Translator.getString(it) }

        object UnsupportedChainId : RequestDataError()
        object NoSuitableAccount : RequestDataError()
        object NoSuitableEvmKit : RequestDataError()
        object NoSigner : RequestDataError()
        object RequestNotFoundError : RequestDataError(Res.string.WalletConnect_Error_RequestNotFoundError)
        object RequestExpired : RequestDataError(Res.string.wallet_connect_request_expired)
        object RequestAlreadyAnswered : RequestDataError(Res.string.wallet_connect_request_already_answered)
        object InvalidGasPrice: RequestDataError()
        object InvalidNonce: RequestDataError()
    }

}

/** The open page stays while [action] runs, even if the request expires meanwhile. */
internal inline fun <T> WCSessionManager.handling(request: WCRequest, action: () -> T): T {
    startHandling(request)
    try {
        return action()
    } finally {
        finishHandling(request)
    }
}

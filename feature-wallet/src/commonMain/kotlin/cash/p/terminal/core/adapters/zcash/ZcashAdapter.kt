package cash.p.terminal.core.adapters.zcash

import cash.p.terminal.core.BroadcastRawTransactionResult
import cash.p.terminal.core.BroadcastRawTransactionStatus
import cash.p.terminal.core.ISendZcashAdapter
import cash.p.terminal.core.ITransactionsAdapter
import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.OfflineBroadcastMetadata
import cash.p.terminal.core.OfflineSignRequest
import cash.p.terminal.core.OfflineZcashSignRequest
import cash.p.terminal.core.SignedOfflineZcashTransaction
import cash.p.terminal.core.UnsupportedAccountException
import cash.p.terminal.core.ZcashFeeEstimate
import cash.p.terminal.core.ZcashMaxSendable
import cash.p.terminal.core.adapters.zcash.server.ZcashServerSelector
import cash.p.terminal.core.adapters.zcash.session.ZcashDiscoveryState
import cash.p.terminal.core.adapters.zcash.session.ZcashOutgoing
import cash.p.terminal.core.adapters.zcash.session.ZcashSession
import cash.p.terminal.core.adapters.zcash.session.ZcashSessionManager
import cash.p.terminal.core.adapters.zcash.session.ZcashSessionResult
import cash.p.terminal.core.adapters.zcash.session.ZcashSessionState
import cash.p.terminal.core.canonicalTransactionHash
import cash.p.terminal.core.hexToByteArray
import cash.p.terminal.core.isZcashAlreadyCommittedToBestChainError
import cash.p.terminal.core.managers.BackgroundKeepAliveManager
import cash.p.terminal.core.managers.NotBroadcastException
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.RawTransactionHex
import cash.p.terminal.core.managers.RestoreSettingsManager
import cash.p.terminal.core.managers.ZcashServerManager
import cash.p.terminal.core.managers.sanitizeNetworkUrl
import cash.p.terminal.core.managers.isNetworkPaused
import cash.p.terminal.core.managers.warningSanitized
import cash.p.terminal.core.onPollingStarted
import cash.p.terminal.core.onPollingStopped
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.core.HardwareWalletSupport
import cash.p.terminal.modules.pin.core.UptimeProvider
import cash.p.terminal.core.toRawHexString
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.entities.LastBlockInfo
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.modules.transactions.FilterTransactionType
import cash.p.terminal.modules.transactions.TimestampRange
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_Error_SendToSelf
import cash.p.terminal.resources.SwapSettings_Error_InvalidAddress
import cash.p.terminal.resources.Swap_ErrorInsufficientBalance
import cash.p.terminal.resources.send_trezor_zcash_firmware_required
import cash.p.terminal.resources.send_trezor_zcash_memo_not_supported
import cash.p.terminal.resources.send_trezor_zcash_transparent_only
import cash.p.terminal.resources.send_trezor_zcash_unified_no_transparent_receiver
import cash.p.terminal.resources.send_zcash_sapling_pool_closed
import cash.p.terminal.resources.zcash_migration_error_nothing_to_migrate
import cash.p.terminal.resources.zcash_sapling_paused_raw
import cash.p.terminal.resources.send_ledger_zcash_sapling_not_supported
import cash.p.terminal.resources.send_ledger_zcash_transaction_too_large
import cash.p.terminal.resources.send_ledger_zcash_tex_from_shielded
import cash.p.terminal.resources.send_confirmation_syncing_warning
import cash.p.terminal.resources.send_zcash_tex_not_supported
import cash.p.terminal.resources.send_zcash_tex_offline_not_supported
import cash.p.terminal.resources.send_zcash_tex_too_many_pending
import cash.p.terminal.resources.zcash_error_dust_change
import cash.p.terminal.resources.zcash_error_ledger_post_quantum
import cash.p.terminal.resources.zcash_error_post_quantum_dust
import cash.p.terminal.resources.zcash_error_post_quantum_to_tex
import cash.p.terminal.resources.zcash_error_raw_tx_too_large
import cash.p.terminal.resources.zcash_error_signing_failed
import cash.p.terminal.resources.zcash_error_trezor_post_quantum
import cash.p.terminal.resources.zcash_error_tx_too_large
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.AdapterStoppedException
import cash.p.terminal.wallet.isAdapterStopped
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapter
import cash.p.terminal.wallet.IBalanceAdapter
import cash.p.terminal.wallet.IReceiveAdapter
import cash.p.terminal.wallet.OneTimeReceiveAdapter
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import cash.p.terminal.wallet.hardware.HardwareAddressLocator
import cash.p.terminal.wallet.hardware.HardwareAddressPosition
import cash.p.zcash.Addresses
import cash.p.zcash.Balance
import cash.p.zcash.BroadcastResult
import cash.p.zcash.ExternalSigningRefusal
import cash.p.zcash.MaxSendable
import cash.p.zcash.MigrationEvent
import cash.p.zcash.MigrationPhase
import cash.p.zcash.MigrationStatus
import cash.p.zcash.PaymentOptions
import cash.p.zcash.Pool
import cash.p.zcash.PoolBalance
import cash.p.zcash.PoolSet
import cash.p.zcash.PreparedTransaction
import cash.p.zcash.Recipient
import cash.p.zcash.SendSummary
import cash.p.zcash.SyncState
import cash.p.zcash.TexRefusal
import cash.p.zcash.Transaction
import cash.p.zcash.ZcashAddressKind
import cash.p.zcash.ZcashException
import cash.p.zcash.ZcashNetwork
import cash.p.zcash.ZcashSdk
import cash.p.zcash.ZcashWallet
import cash.p.zcash.isSaplingClosed
import cash.p.zcash.orchardOnlyAddress
import cash.p.zcash.transparentAddressOfTex
import cash.p.zcash.transactionId
import io.horizontalsystems.core.IBackgroundManager
import io.horizontalsystems.core.BackgroundManagerState
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.reactivex.BackpressureStrategy
import io.reactivex.Flowable
import io.reactivex.subjects.PublishSubject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactive.asFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.inject
import java.math.BigDecimal
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.Volatile

class ZcashAdapter(
    private val wallet: Wallet,
    private val addressSpecTyped: AddressSpecType?,
    private val backgroundManager: IBackgroundManager,
    private val singleUseAddressManager: ZcashSingleUseAddressManager,
    private val sessionManager: ZcashSessionManager,
    private val ironwoodMigrations: ZcashIronwoodMigrationRegistry,
    addressDeriver: ZcashAddressDeriver,
    private val signer: ZcashTransactionSigner,
    private val dispatcherProvider: DispatcherProvider,
) : IAdapter, IBalanceAdapter, IReceiveAdapter, ITransactionsAdapter, ISendZcashAdapter,
    OneTimeReceiveAdapter, HardwareAddressLocator {

    private val zcashKey = wallet.zcashKey() ?: throw UnsupportedAccountException()
    private val isTrezorAccount = wallet.account.type is AccountType.TrezorDevice
    private val isLedgerAccount = wallet.account.type is AccountType.LedgerDevice
    private val isSaplingKeyAccount = wallet.account.type is AccountType.ZCashSaplingKey

    private val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.io)
    private val logger = zcashAppLogger(wallet.account.id)
    private val transactionsProvider = ZcashTransactionsProvider()
    private val pollingSessionCount = AtomicInteger(0)

    private val restoreSettingsManager: RestoreSettingsManager by inject(RestoreSettingsManager::class.java)
    private val serverManager: ZcashServerManager by inject(ZcashServerManager::class.java)
    private val serverSelector: ZcashServerSelector by inject(ZcashServerSelector::class.java)
    private val backgroundKeepAliveManager: BackgroundKeepAliveManager by inject(
        BackgroundKeepAliveManager::class.java
    )
    private val offlineModeManager: OfflineModeManager by inject(OfflineModeManager::class.java)
    private val uptimeProvider: UptimeProvider by inject(UptimeProvider::class.java)
    private val accountManager: IAccountManager by inject(IAccountManager::class.java)
    private val transparentIndexStore: ZcashTransparentIndexStore by inject(ZcashTransparentIndexStore::class.java)

    private val adapterStateUpdatedSubject: PublishSubject<Unit> = PublishSubject.create()
    private val lastBlockUpdatedSubject: PublishSubject<Unit> = PublishSubject.create()
    private val balanceUpdatedSubject: PublishSubject<Unit> = PublishSubject.create()

    private val sessionMutex = Mutex()

    /**
     * Serializes the two allocators that share the account's transparent address space:
     * [generateOneTimeAddress]'s SDK allocation + reservation write, and [freshReceiveAddress]'s
     * exclusion snapshot + selector call. Discovery is deliberately outside it — the SDK's own
     * `SYNCING` guard already closes that half of the race, and holding this lock across a walk
     * would block a swap payout for its whole duration.
     */
    private val transparentAddressMutex = Mutex()

    @Volatile
    private var session: ZcashSession? = null
    private var bindJob: Job? = null
    private var appliedSessionState: ZcashSessionState? = null
    private var lastDiagLogTimeMs: Long? = null
    private var lastDiagSyncState: String? = null

    @Volatile
    private var stopped = false

    private val ownAddresses: Addresses? = runBlocking {
        tryOrNull { addressDeriver.addresses(zcashKey) }
    }

    override val receiveAddress: String =
        ownAddresses?.let { addressSpecTyped.selectZcashReceiver(it, wallet.account.type) }.orEmpty()
    override val isMainNet: Boolean = true

    /**
     * The account's own holder outlives any one session, so a screen open through a failed
     * acquire still hears about the walk a later foreground runs.
     */
    override val freshReceiveAddressChanges: Flow<Unit>
        get() = if (addressSpecTyped == AddressSpecType.Transparent) {
            discoveryState.completedWalks.map { }
        } else {
            super.freshReceiveAddressChanges
        }

    /**
     * Only the transparent spec risks reuse: shielded and unified addresses are meant to be shown
     * again. A failed discovery, index preparation or selector call falls back to [receiveAddress],
     * since the address already on screen must not be replaced by an error page.
     */
    override suspend fun freshReceiveAddress(): String {
        if (addressSpecTyped != AddressSpecType.Transparent) return super.freshReceiveAddress()
        // The Receive screen outlives the foreground, so a walk finishing in the background must
        // not reopen the session [subscribeToBackground] released — park until it may be held.
        backgroundManager.stateFlow.first { mayHoldSession() }
        acquireSession()
        return try {
            // Before the floor is read: preparation is what sets it after a restore.
            transparentIndexStore.prepare(sessionOrThrow())
            discoverCurrentEpoch()
            val found = transparentAddressMutex.withLock {
                val excluded = singleUseAddressManager.getAllAddresses()
                val floor = transparentIndexStore.recreatedThrough(wallet.account.id)
                requireWallet { zcash, id -> zcash.nextUnusedTransparentAddress(id, excluded, floor) }
            }?.takeIf { it.certified }
            discoveryState.lastSelectorError = null
            found?.address ?: receiveAddress
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            zcashLogger.w { "Fresh receive address selector failed error=${e.zcashErrorName}" }
            discoveryState.lastSelectorError = e.zcashErrorName
            receiveAddress
        }
    }

    /**
     * Walks the foreground epoch current when the call started, then re-checks once: a foreground
     * that arrived while the walk was running gets one more walk, not a chase without end. A
     * discovery failure is swallowed here so the caller still asks the selector rather than
     * abandoning the call. Offline mode suppresses the walk here as it does in the scheduler.
     */
    private suspend fun discoverCurrentEpoch() {
        if (isNetworkPaused) return
        try {
            val epoch = backgroundManager.foregroundEpoch.value
            sessionOrThrow().discoverForEpoch(epoch)
            val laterEpoch = backgroundManager.foregroundEpoch.value
            if (laterEpoch > epoch) sessionOrThrow().discoverForEpoch(laterEpoch)
            transparentIndexStore.raiseFromHistory(sessionOrThrow())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            zcashLogger.w { "Transparent discovery failed error=${e.zcashErrorName}" }
        }
    }

    private fun sessionOrThrow(): ZcashSession = session ?: error("Zcash wallet session is unavailable")

    /** Only this wallet needs the key the session failed to register; the others sync as usual. */
    private val postQuantumKeyError: Throwable?
        get() = session?.postQuantumKeyError?.takeIf { addressSpecTyped == AddressSpecType.PostQuantum }

    private val discoveryState: ZcashDiscoveryState
        get() = sessionManager.discoveryState(wallet)

    @Volatile
    private var poolBalance: PoolBalance? = null

    @Volatile
    private var ironwoodMigrationAmount: Long? = null

    @Volatile
    private var maxSpendableZatoshi: Long = 0L

    @Volatile
    private var latestHeight: Int = 0

    private val _saplingPoolClosedFlow = MutableStateFlow(false)
    override val saplingPoolClosedFlow: StateFlow<Boolean> = _saplingPoolClosedFlow.asStateFlow()

    private val _hasSaplingBalanceFlow = MutableStateFlow(false)

    /** Whether the account has coins in Sapling worth moving out, whichever ZEC token this adapter serves. */
    val hasSaplingBalanceFlow: StateFlow<Boolean> = _hasSaplingBalanceFlow.asStateFlow()

    @Volatile
    private var accountBirthday: Int? = null

    /** Kept for the diagnostic line: only [SyncState.Syncing] carries the scan heights. */
    @Volatile
    private var lastSyncing: SyncState.Syncing? = null

    /** The lowest height the current sync pass started from; progress is measured against it. */
    private var syncAnchor: Int? = null

    private var balanceCheckJob: Job? = null

    val poolName: String
        get() = poolLabel(addressSpecTyped)

    private val syncStateRef = AtomicReference<AdapterState>(AdapterState.Connecting)
    private val syncState: AdapterState
        get() = syncStateRef.get()

    /** A payment from this wallet spends from these pools only; shielding always spends transparent. */
    private val sourcePools: PoolSet = addressSpecTyped.pools()

    private val sendOptions = PaymentOptions(
        sourcePools = sourcePools,
        hardwareSigning = isTrezorAccount,
        externalPcztSigning = isLedgerAccount,
    )

    /** Post-quantum coins are shielded from their own pool; every other wallet shields transparent funds. */
    private val shieldingSource: Pool =
        if (addressSpecTyped == AddressSpecType.PostQuantum) Pool.POST_QUANTUM else Pool.TRANSPARENT

    private val shieldingOptions = PaymentOptions(
        sourcePools = PoolSet.of(shieldingSource),
        confirmations = SHIELDING_CONFIRMATIONS,
        hardwareSigning = isTrezorAccount,
        externalPcztSigning = isLedgerAccount,
    )

    /** ZIP 320: a TEX address is paid from transparent inputs, so shielded funds go through an ephemeral one. */
    private val spendsShielded = PoolSet.SHIELDED.toList().any { it in sourcePools }

    override val spendsPostQuantum: Boolean = Pool.POST_QUANTUM in sourcePools

    private val balance: Balance
        get() = poolBalance?.forSpec(addressSpecTyped) ?: Balance()

    override val maxSpendableBalance: BigDecimal
        get() = maxSpendableZatoshi.convertZatoshiToZec()

    // region lifecycle

    // ISendZcashAdapter also declares `start()` (predating this split), so Kotlin requires an
    // explicit override to resolve the diamond; delegate straight to IAdapter's default composition.
    override fun start() {
        super<IAdapter>.start()
    }

    override fun attachLocalData() {
        scope.launch { acquireSession() }
        subscribeToBackground()
    }

    override fun resumeNetwork() {
        scope.launch {
            logger.info("resumeNetwork")
            acquireSession()
            session?.resumeMempool()
        }
    }

    override fun pauseNetwork() {
        scope.launch { pauseNetworkAndAwait() }
    }

    /** Only the network work stops: the session stays open so balances and history are readable. */
    suspend fun pauseNetworkAndAwait() {
        logger.info("pauseNetwork")
        session?.cancelSync()
        session?.pauseMempool()
    }

    val isNetworkPaused: Boolean
        get() = offlineModeManager.isNetworkPaused(wallet.account.id, BlockchainType.Zcash)

    override fun stop() {
        stopped = true
        publishSyncState(AdapterState.NotSynced(AdapterStoppedException()), terminal = true)
        scope.launch {
            releaseSession()
            scope.cancel()
        }
    }

    override suspend fun refresh() {
        session?.refresh()
    }

    fun startForPolling() {
        pollingSessionCount.onPollingStarted {
            start()
        }
    }

    fun stopForPolling() {
        pollingSessionCount.onPollingStopped(backgroundManager) {
            scope.launch { releaseSession() }
        }
    }

    private fun subscribeToBackground() = scope.launch {
        backgroundManager.stateFlow.collect { state ->
            when (state) {
                BackgroundManagerState.EnterForeground -> acquireSession()
                BackgroundManagerState.EnterBackground ->
                    if (!hasActiveBackgroundSession()) {
                        logger.info("background release")
                        releaseSession()
                    }

                BackgroundManagerState.Unknown,
                BackgroundManagerState.AllActivitiesDestroyed -> Unit
            }
        }
    }

    // ZEC is intentionally kept running in the background during an active polling session or
    // realtime keep-alive, so the session must survive those cases too, not only the foreground.
    private fun hasActiveBackgroundSession(): Boolean =
        pollingSessionCount.get() > 0 || backgroundKeepAliveManager.isKeepAlive(BlockchainType.Zcash)

    // Read from the activity count, not from the emitted state: IBackgroundManager emits
    // asynchronously, so a stale EnterForeground can still be the current value.
    private fun mayHoldSession(): Boolean =
        backgroundManager.inForeground || hasActiveBackgroundSession()

    /**
     * A throw here must never escape: this runs inside [subscribeToBackground]'s collector, and an
     * uncaught exception would cancel it — leaving the adapter permanently deaf to foreground
     * events, including the periodic discovery the scheduler arms on them.
     */
    private suspend fun acquireSession() {
        try {
            sessionMutex.withLock {
                if (stopped || session != null) return
                val acquired = sessionManager.acquire(wallet)
                session = acquired
                bindJob = scope.launch { bind(acquired) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.warningSanitized("acquire session failed", e)
            publishSyncState(AdapterState.NotSynced(e))
            return
        }
        // Opening the wallet takes seconds, and a pause that arrived meanwhile found no session to
        // stop, so the offline state is re-read once the session is reachable.
        if (isNetworkPaused) pauseNetworkAndAwait()
    }

    private suspend fun releaseSession() {
        val released = sessionMutex.withLock {
            val current = session ?: return
            session = null
            accountBirthday = null
            bindJob?.cancel()
            bindJob = null
            feeGeneration++
            current
        }
        logger.info("release session")
        sessionManager.release(released)
    }

    private suspend fun bind(session: ZcashSession) = coroutineScope {
        appliedSessionState = null
        launch { session.state.collect(::onSessionState) }
        launch { recalculateFeeOnChange(session) }
        if (addressSpecTyped == AddressSpecType.PostQuantum) launch { followPostQuantumShieldable(session) }

        accountBirthday = session.accountBirthHeight()
        // A session may never sync — offline, or an account the scheduler is skipping — so the
        // local database is published once on bind, otherwise every screen stays empty.
        session.refresh()
    }

    // endregion

    // region session access

    private suspend fun <T> withWallet(block: suspend (ZcashWallet, Int) -> T): ZcashSessionResult<T> {
        val current = session ?: return ZcashSessionResult.Unavailable
        return current.withOperation { block(it, current.dbAccountId) }
    }

    private suspend fun <T> requireWallet(block: suspend (ZcashWallet, Int) -> T): T =
        when (val result = withWallet(block)) {
            is ZcashSessionResult.Success -> result.value
            ZcashSessionResult.Unavailable -> error("Zcash wallet session is unavailable")
        }

    private suspend fun <T> walletOrNull(block: suspend (ZcashWallet, Int) -> T): T? =
        (withWallet(block) as? ZcashSessionResult.Success)?.value

    private suspend fun <T> withSpendingKey(block: suspend (ByteArray) -> T): T {
        val key = deriveSpendingKeyBytes(zcashKey)
        return try {
            block(key)
        } finally {
            key.fill(0)
        }
    }

    // endregion

    // region state

    private suspend fun onSessionState(state: ZcashSessionState) {
        // Resolved before the balance is published: a later flip would be swallowed by
        // BalanceItem equality suppression and never reach the UI.
        ironwoodMigrationAmount = resolveIronwoodMigrationAmount(state)
        val previous = appliedSessionState
        if (previous?.balance != state.balance || previous.maxSpendable != state.maxSpendable) {
            // A quote stuck in a native call cannot be cancelled; nothing spendable needs no quote.
            if ((state.maxSpendable[sourcePools] ?: 0L) <= 0L) _postQuantumShieldable.value = false
            onLocalState(state)
        }
        if (previous?.transactions != state.transactions) {
            transactionsProvider.onTransactions(state.transactions.mapNotNull { it.inPools(sourcePools) })
        }
        if (previous?.latestHeight != state.latestHeight) onLatestHeight(state.latestHeight)
        appliedSessionState = state
        if (previous?.syncState != state.syncState) onSyncState(state.syncState)
    }

    private fun onSyncState(state: SyncState) {
        lastSyncing = state as? SyncState.Syncing
        if (state !is SyncState.Syncing) syncAnchor = null
        publishSyncState(state.toAdapterState())
        logDiag()
    }

    /** Only [stop] may replace a stopped state: a session callback can still land after it. */
    private fun publishSyncState(state: AdapterState, terminal: Boolean = false) {
        val next = { current: AdapterState -> if (!terminal && current.isAdapterStopped) current else state }
        val previous = syncStateRef.getAndUpdate(next)
        if (next(previous) != previous) adapterStateUpdatedSubject.onNext(Unit)
    }

    private fun SyncState.toAdapterState(): AdapterState {
        postQuantumKeyError?.let { return AdapterState.NotSynced(it) }
        return when {
            isSynced() -> AdapterState.Synced
            this is SyncState.Failed -> AdapterState.NotSynced(error)
            this is SyncState.Syncing -> syncingState(this)
            // In this SDK `Stopped` only means no sync pass has run yet, not a failure.
            else -> AdapterState.Connecting
        }
    }

    private fun SyncState.isCaughtUpPoll(): Boolean =
        this == SyncState.Stopped || this == SyncState.Connecting ||
            this is SyncState.Syncing && current >= target

    /** The only two routes to [AdapterState.Synced]: a finished sync, or a poll that stays caught up. */
    private fun SyncState.isSynced(): Boolean =
        this == SyncState.Synced || (syncState is AdapterState.Synced && isCaughtUpPoll())

    private fun syncingState(state: SyncState.Syncing): AdapterState {
        val anchor = syncAnchor ?: state.current.also { syncAnchor = it }
        val remained = (state.target - state.current).coerceAtLeast(0)
        val total = (state.target - anchor).takeIf { it > 0 }
        val progress = total?.let { ((it - remained).toDouble() / it * 100.0).coerceIn(0.0, 100.0) }
        return AdapterState.Syncing(progress = progress, blocksRemained = remained.toLong())
    }

    private fun onLocalState(state: ZcashSessionState) {
        poolBalance = state.balance
        _hasSaplingBalanceFlow.value = state.balance[Pool.SAPLING].total > SAPLING_EXIT_FEE_ZATOSHI
        maxSpendableZatoshi = state.maxSpendable[sourcePools] ?: 0L
        balanceUpdatedSubject.onNext(Unit)
        startOneTimeAddressBalanceCheck()
        logDiag()
    }

    private fun onLatestHeight(height: Int) {
        latestHeight = height
        _saplingPoolClosedFlow.value = isSaplingClosedAfter(height)
        lastBlockUpdatedSubject.onNext(Unit)
        logDiag()
    }

    private fun isSaplingClosedAfter(height: Int): Boolean =
        height > 0 && ZcashSdk.isSaplingClosed(height + 1, ZcashNetwork.MAIN)

    private fun startOneTimeAddressBalanceCheck() {
        if (balanceCheckJob?.isActive == true) return
        balanceCheckJob = scope.launch { checkTransparentAddressesBalance() }
    }

    private suspend fun checkTransparentAddressesBalance() {
        singleUseAddressManager.getAddressesForBalanceCheck().forEach { address ->
            val balance = try {
                walletOrNull { zcash, id -> zcash.transparentBalance(id, address) }
            } catch (e: CancellationException) {
                throw e
            } catch (error: Throwable) {
                zcashLogger.w { "Transparent balance check failed error=${error.zcashErrorName}" }
                null
            }
            if (balance != null && balance > 0) {
                singleUseAddressManager.updateAddressBalance(address, true)
            }
        }
    }

    // Privacy-safe diagnostic line for the stuck-pending investigation; only coarse
    // booleans/buckets and public block heights are logged, never amounts/keys/addresses.
    private fun logDiag() {
        val snapshot = readDiagSnapshot()
        val now = uptimeProvider.uptime
        val stateChanged = snapshot.syncStateDiscriminator != lastDiagSyncState
        val throttled = lastDiagLogTimeMs?.let { now - it < DIAG_INTERVAL_MS } == true
        if (!stateChanged && throttled) return

        lastDiagLogTimeMs = now
        lastDiagSyncState = snapshot.syncStateDiscriminator
        tryOrNull { zcashLogger.d { diagFields(snapshot).toString() } }
    }

    private fun readDiagSnapshot(): ZcashDiagSnapshot {
        val syncing = lastSyncing
        val balance = poolBalance?.forSpec(addressSpecTyped)
        return ZcashDiagSnapshot(
            pool = poolName,
            syncStateDiscriminator = syncState::class.simpleName ?: "Unknown",
            chainTipHeight = latestHeight.takeIf { it > 0 }?.toLong(),
            scannedHeight = syncing?.current?.toLong(),
            syncTargetHeight = syncing?.target?.toLong(),
            available = balance?.available?.convertZatoshiToZec(),
            changePending = balance?.changePending?.convertZatoshiToZec(),
            valuePending = balance?.valuePending?.convertZatoshiToZec(),
        )
    }

    override val debugInfo: String
        get() = ""

    override val balanceState: AdapterState
        get() = syncState

    override val balanceStateUpdatedFlow: Flow<Unit>
        get() = adapterStateUpdatedSubject.toFlowable(BackpressureStrategy.BUFFER).asFlow()

    override val balanceData: BalanceData
        get() = balance.toBalanceData()

    override val balanceUpdatedFlow: Flow<Unit>
        get() = balanceUpdatedSubject.toFlowable(BackpressureStrategy.BUFFER).asFlow()

    override val statusInfo: Map<String, Any>
        get() = linkedMapOf(
            "Last Block Info" to (lastBlockInfo ?: ""),
            "Sync State" to safeSyncStateLabel(syncState),
            "Server" to sanitizeNetworkUrl(session?.serverUrl ?: serverManager.current.url),
            "Birthday Height" to birthdayLabel(
                configured = restoreSettingsManager.settings(wallet.account, BlockchainType.Zcash).birthdayHeight,
                wallet = accountBirthday,
            ),
            "Transparent discovery" to transparentDiscoveryLabel(),
            "Database" to databaseLabel(),
        ) + serverSelector.statusRows()

    /**
     * Observability without consequence: a failed discovery must not affect [balanceState], so
     * its only visible trace is this diagnostic row. The 3-minute retry cadence is what actually
     * repairs it.
     */
    private fun transparentDiscoveryLabel(): String {
        val state = discoveryState
        val selector = state.lastSelectorError?.let { ", selector failed ($it)" }.orEmpty()
        val mark = state.mark ?: return "not attempted yet$selector"
        val ageSeconds = (uptimeProvider.uptime - mark.lastAttemptUptime) / 1000
        val outcome = if (mark.succeeded) "succeeded" else "failed"
        return "epoch=${mark.epoch} $outcome ${ageSeconds}s ago$selector"
    }

    private fun databaseLabel(): String = tryOrNull {
        val stats = ZcashSdk.databaseStats()
        "opens=${stats.opens} native_cantopen=${stats.nativeCantOpen} acquire_cantopen=${stats.cantOpenFailures} " +
            "recovered=${stats.recoveredByRetry} last=${stats.lastError ?: "none"}"
    } ?: "n/a"

    // endregion

    // region fee

    private val _fee: MutableStateFlow<BigDecimal> = MutableStateFlow(MINERS_FEE)

    private data class FeeKey(
        val balance: PoolBalance,
        val feePerAction: Long,
        val saplingClosed: Boolean,
    )

    /** What the published [_fee] was calculated for; null until one is published. */
    private var feeKey: FeeKey? = null
    private var feeGeneration = 0L
    override val fee: StateFlow<BigDecimal> = _fee.asStateFlow()

    /**
     * Under ZIP-317 the fee depends on which pools and how many notes are spent, and after NU6.3
     * activation funds move between Orchard and Ironwood without changing the total — so the fee
     * follows the balance, not the first sync. [feeKey] is what the published fee was calculated
     * for: a repeated `Synced` on the same key costs nothing, while a calculation that failed is
     * not remembered as done.
     *
     * The rate is part of the key because ZIP 2009 changes it at a height, without touching any
     * balance field.
     */
    private suspend fun recalculateFeeOnChange(session: ZcashSession) {
        coroutineScope {
            var calculation: Job? = null
            session.state.collect { state ->
                if (state.syncState !is SyncState.Synced) return@collect
                val key = FeeKey(
                    balance = state.balance,
                    feePerAction = feePerActionAfter(state.latestHeight) ?: return@collect,
                    saplingClosed = isSaplingClosedAfter(state.latestHeight),
                )
                val generation = sessionMutex.withLock {
                    if (key == feeKey) null else ++feeGeneration
                } ?: return@collect
                calculation?.cancel()
                calculation = launch { publishFee(session, key, generation) }
            }
        }
    }

    private suspend fun feePerActionAfter(height: Int): Long? =
        tryOrNull { walletOrNull { zcash, _ -> zcash.feePerAction(height + 1) } }

    /** Cancelling a planning call in flight is not guaranteed, so a superseded fee is dropped. */
    private suspend fun publishFee(
        session: ZcashSession,
        key: FeeKey,
        generation: Long,
    ) {
        val fee = calculateFee(key.balance.forSpec(addressSpecTyped).available, key.feePerAction) ?: return
        sessionMutex.withLock {
            if (this@ZcashAdapter.session !== session || feeGeneration != generation) return@withLock
            if (session.state.value.balance != key.balance) return@withLock
            _fee.value = fee
            feeKey = key
        }
    }

    /**
     * The fee of spending the whole balance: `recipientPaysFee` keeps that plan solvable, so one
     * planning pass answers what the old probe searched for by stepping the amount down.
     */
    private suspend fun calculateFee(available: Long, feePerAction: Long): BigDecimal? {
        if (available <= 0) return (MIN_ACTIONS * feePerAction).convertZatoshiToZec()
        return tryOrNull {
            walletOrNull { zcash, id ->
                val probeAddress = resolveFeeProbeAddress(zcash, id) ?: return@walletOrNull null
                val prepared = zcash.prepare(
                    account = id,
                    recipients = listOf(Recipient(address = probeAddress, amount = available)),
                    options = PaymentOptions(sourcePools = sourcePools, recipientPaysFee = true),
                )
                zcash.plan(prepared).fee.convertZatoshiToZec()
            }
        }
    }

    private suspend fun resolveFeeProbeAddress(zcash: ZcashWallet, accountId: Int): String? {
        receiveAddress.takeIf { it.isNotBlank() }?.let { return it }
        val addresses = tryOrNull { zcash.addresses(accountId) }
        val own = addresses?.let {
            addressSpecTyped.selectZcashReceiver(it, wallet.account.type)?.takeIf(String::isNotBlank)
                ?: it.unified?.takeIf(String::isNotBlank)
                ?: it.orchard?.takeIf(String::isNotBlank)
                ?: it.transparent?.takeIf(String::isNotBlank)
        }
        return own ?: SharedAppConfig.donateAddresses[BlockchainType.Zcash]
    }

    // endregion

    // region send

    override suspend fun validate(address: String, allowPublicOutput: Boolean): ZCashAddressType {
        val trimmed = address.trim()
        val kind = zcashAddressKind(trimmed) ?: throw ZcashError.InvalidAddress
        recipientRefusal(kind, trimmed, allowPublicOutput)?.let { throw it }
        return kind.toZCashAddressType()
    }

    /** Why this wallet would refuse to pay [address], as [validate] reports it; null when it would pay. */
    fun recipientRefusal(address: String, allowPublicOutput: Boolean = false): ZcashError? {
        val trimmed = address.trim()
        val kind = zcashAddressKind(trimmed) ?: return ZcashError.InvalidAddress
        return recipientRefusal(kind, trimmed, allowPublicOutput)
    }

    private fun recipientRefusal(
        kind: ZcashAddressKind,
        trimmed: String,
        allowPublicOutput: Boolean,
    ): ZcashError? = when {
        isOwnReceiveAddress(trimmed, kind) -> ZcashError.SendToSelfNotAllowed
        isTrezorAccount -> trezorRecipientRefusal(kind, trimmed)
        isLedgerAccount -> ledgerRecipientRefusal(kind, trimmed)
        else -> null
    } ?: texRefusal()?.takeIf { kind == ZcashAddressKind.TEX }
        ?: ZcashError.SaplingPoolClosed.takeIf {
            isClosedSaplingRecipient(trimmed, kind) && !(allowPublicOutput && paysPublicly(trimmed))
        }

    private fun isOwnReceiveAddress(trimmed: String, kind: ZcashAddressKind): Boolean =
        if (kind == ZcashAddressKind.TRANSPARENT) trimmed == receiveAddress
        else trimmed.equals(receiveAddress, ignoreCase = true)

    private fun isClosedSaplingRecipient(trimmed: String, kind: ZcashAddressKind): Boolean {
        if (!saplingPoolClosedFlow.value || sourcePools.contains(Pool.SAPLING)) return false
        return kind == ZcashAddressKind.SAPLING ||
            (kind == ZcashAddressKind.UNIFIED && !isTrezorAccount && isSaplingOnlyZcashRecipient(trimmed))
    }

    override fun paysPublicly(address: String): Boolean {
        val trimmed = address.trim()
        return !isLedgerAccount &&
            zcashAddressKind(trimmed) == ZcashAddressKind.UNIFIED &&
            isClosedSaplingRecipient(trimmed, ZcashAddressKind.UNIFIED) &&
            zcashAddressReceivers(trimmed)?.hasTransparent == true
    }

    /**
     * A Trezor signs a transparent bundle only, so it pays the transparent receiver of a UA. For the others the SDK
     * may pay that receiver once Sapling is closed: pinning Sapling makes it refuse instead.
     */
    private fun recipientPools(address: String, allowPublicOutput: Boolean): PoolSet? = when {
        isTrezorAccount -> PoolSet.of(Pool.TRANSPARENT)
        !allowPublicOutput && isSaplingOnlyZcashRecipient(address) -> PoolSet.of(Pool.SAPLING)
        else -> null
    }

    private fun ZcashAddressKind.toZCashAddressType(): ZCashAddressType = when (this) {
        ZcashAddressKind.TRANSPARENT -> ZCashAddressType.Transparent
        ZcashAddressKind.SAPLING, ZcashAddressKind.TEX -> ZCashAddressType.Shielded
        ZcashAddressKind.UNIFIED -> ZCashAddressType.Unified
        ZcashAddressKind.POST_QUANTUM -> ZCashAddressType.PostQuantum
    }

    /** Ledger shows a shielded recipient as its Orchard receiver, so one without it is refused. */
    private fun ledgerRecipientRefusal(kind: ZcashAddressKind, address: String): ZcashError? = when (kind) {
        ZcashAddressKind.POST_QUANTUM -> ZcashError.LedgerPostQuantumRecipient
        ZcashAddressKind.SAPLING -> ZcashError.LedgerSaplingRecipient
        ZcashAddressKind.UNIFIED -> ZcashError.LedgerSaplingRecipient
            .takeIf { ZcashSdk.orchardOnlyAddress(address, ZcashNetwork.MAIN) == null }
        ZcashAddressKind.TRANSPARENT, ZcashAddressKind.TEX -> null
    }

    private fun texRefusal(): ZcashError? = when {
        isSaplingKeyAccount -> ZcashError.TexNotSupported
        isLedgerAccount && spendsShielded -> ZcashError.LedgerTexFromShielded
        spendsPostQuantum -> ZcashError.PostQuantumToTex
        else -> null
    }

    /** Refuses a TEX recipient this account cannot pay; parses [address] only for such an account. */
    private fun requireTexPayable(address: String) {
        val refusal = texRefusal() ?: return
        if (zcashAddressKind(address) == ZcashAddressKind.TEX) throw refusal
    }

    override fun paysInTwoSteps(address: String): Boolean =
        spendsShielded && zcashAddressKind(address) == ZcashAddressKind.TEX

    override fun addressShownOnDevice(address: String): String {
        val trimmed = address.trim()
        if (!isLedgerAccount) return trimmed
        return ZcashSdk.orchardOnlyAddress(trimmed, ZcashNetwork.MAIN)
            ?: ZcashSdk.transparentAddressOfTex(trimmed, ZcashNetwork.MAIN)
            ?: trimmed
    }

    /** Trezor can only sign a transparent bundle - refuse anything that could route around it. */
    private fun trezorRecipientRefusal(kind: ZcashAddressKind, address: String): ZcashError? = when (kind) {
        ZcashAddressKind.SAPLING, ZcashAddressKind.TEX -> ZcashError.TrezorTransparentOnly
        ZcashAddressKind.UNIFIED -> trezorUnifiedRecipientRefusal(address)
        ZcashAddressKind.TRANSPARENT -> null
        ZcashAddressKind.POST_QUANTUM -> ZcashError.TrezorPostQuantumRecipient
    }

    private fun trezorUnifiedRecipientRefusal(address: String): ZcashError? {
        if (zcashAddressReceivers(address)?.hasTransparent != true) {
            return ZcashError.TrezorUnifiedAddressNoTransparentReceiver
        }
        val trezorDevice = accountManager.account(wallet.account.id)?.type as? AccountType.TrezorDevice
        val supported = trezorDevice != null && HardwareWalletSupport.supportsZcashUnifiedAddress(trezorDevice)
        return if (supported) null else ZcashError.TrezorFirmwareRequired(trezorDevice?.model)
    }

    override suspend fun send(
        amount: BigDecimal,
        address: String,
        memo: String,
        allowPublicOutput: Boolean,
        opReturn: String?,
    ): BroadcastResult {
        val trimmedAddress = address.trim()
        zcashLogger.d { "Send started" }
        val summary = beforeBroadcast { SendSummary(listOf(trimmedAddress), amount.convertZecToZatoshi()) }
        return broadcastSigned(summary) { zcash, id ->
            zcash.preparePayment(id, recipient(amount, trimmedAddress, memo, allowPublicOutput, opReturn))
        }
    }

    override suspend fun estimateFee(
        amount: BigDecimal,
        address: String,
        memo: String,
        allowPublicOutput: Boolean,
        opReturn: String?,
    ): ZcashFeeEstimate = try {
        walletOrNull { zcash, id ->
            val prepared = zcash.preparePayment(id, recipient(amount, address, memo, allowPublicOutput, opReturn))
            ZcashFeeEstimate.Planned(zcash.plan(prepared).fee.convertZatoshiToZec())
        } ?: ZcashFeeEstimate.Unavailable
    } catch (e: CancellationException) {
        throw e
    } catch (_: LocalizedException) {
        ZcashFeeEstimate.InsufficientBalance
    } catch (e: ZcashError) {
        ZcashFeeEstimate.Refused(e)
    } catch (e: Throwable) {
        zcashLogger.d { "Fee estimate failed error=${e.zcashErrorName}" }
        ZcashFeeEstimate.Unavailable
    }

    override suspend fun maxSendable(
        address: String,
        memo: String,
        allowPublicOutput: Boolean,
        opReturn: String?,
    ): ZcashMaxSendable? = walletOrNull { zcash, id ->
        val trimmed = address.trim()
        try {
            val max = zcash.maxSendable(
                account = id,
                address = trimmed,
                memo = memo.takeIf { it.isNotBlank() },
                options = sendOptions,
                pools = recipientPools(trimmed, allowPublicOutput),
                opReturn = opReturn,
            )
            ZcashMaxSendable(max.amount.convertZatoshiToZec(), max.limitedBySize)
        } catch (e: ZcashException) {
            zcashLogger.d { "Max sendable failed error=${e.zcashErrorName}" }
            if (e.saplingPoolClosed || e.postQuantumAddress) throw checkNotNull(e.toZcashError())
            null
        }
    }

    /**
     * A plain plan for the maximum may leave a note behind, so it is sent as amount + fee paid by the
     * recipient. The SDK charges its own fee on that form: only the same fee delivers exactly [amount].
     */
    private suspend fun ZcashWallet.preparePayment(account: Int, recipient: Recipient): PreparedTransaction {
        val max = maxSendableOrNull(account, recipient)
        if (max != null && max.amount > 0 && max.amount == recipient.amount) {
            val sweep = prepareOrInsufficient(
                account,
                listOf(recipient.copy(amount = max.amount + max.fee)),
                sendOptions.copy(recipientPaysFee = true),
            )
            if (plan(sweep).fee == max.fee) return sweep
        }
        return prepareOrInsufficient(account, listOf(recipient), sendOptions)
    }

    /** Spending every note can fail where spending some would not, so this never blocks a send. */
    private suspend fun ZcashWallet.maxSendableOrNull(account: Int, recipient: Recipient): MaxSendable? =
        try {
            maxSendable(account, recipient.address, recipient.memo, sendOptions, recipient.pools, recipient.opReturn)
        } catch (e: ZcashException) {
            zcashLogger.d { "Max sendable failed error=${e.zcashErrorName}" }
            null
        }

    /**
     * Builds, signs and broadcasts in separate steps so a failure that provably precedes the
     * broadcast is marked as such: only then may the caller drop its pending row. A failure on the
     * broadcast itself, cancellation included, stays unmarked — the bytes may already be out.
     * A send with a [summary] is kept and resent by the SDK, so it is sent once reserved.
     */
    private suspend fun broadcastSigned(
        summary: SendSummary?,
        prepare: suspend (ZcashWallet, Int) -> PreparedTransaction,
    ): BroadcastResult {
        val (signed, plan) = beforeBroadcast {
            requireWallet { zcash, id ->
                val prepared = prepare(zcash, id)
                val plan = zcash.plan(prepared)
                sign(zcash, id, prepared) to plan
            }
        }
        val result = broadcastThroughSession(ZcashError.TransactionTooLarge) {
            it.broadcastReserved(ZcashOutgoing.Signed(signed, plan, summary))
        }
        if (result.accepted) return result
        throw result.rejection(IllegalStateException("Broadcast rejected (${result.errorCode}): ${result.message}"))
    }

    /**
     * Plans for whatever signs this account. The native layer reports every planning failure as
     * [ZcashException], message included.
     */
    private suspend fun ZcashWallet.prepareOrInsufficient(
        account: Int,
        recipients: List<Recipient>,
        options: PaymentOptions,
    ): PreparedTransaction = try {
        prepare(
            account,
            recipients,
            options.copy(hardwareSigning = isTrezorAccount, externalPcztSigning = isLedgerAccount),
        )
    } catch (e: ZcashException) {
        if (e.message?.contains(NO_FEASIBLE_SELECTION) == true) {
            throw LocalizedException(Res.string.Swap_ErrorInsufficientBalance)
        }
        throw e.toZcashError() ?: e.externalSigningRefusal?.toZcashError() ?: e.texRefusal?.toZcashError() ?: e
    }

    private suspend fun sign(zcash: ZcashWallet, account: Int, prepared: PreparedTransaction): PreparedTransaction =
        try {
            signer.sign(zcash, account, prepared)
        } catch (e: ZcashException) {
            throw e.toZcashError() ?: e
        }

    /** The SDK's refusals the user can act on; null leaves the failure as it is. */
    private fun ZcashException.toZcashError(): ZcashError? = when {
        saplingPoolClosed -> ZcashError.SaplingPoolClosed
        postQuantumAddress && isLedgerAccount -> ZcashError.LedgerPostQuantumRecipient
        postQuantumAddress -> ZcashError.TrezorPostQuantumRecipient
        transactionTooLarge -> ZcashError.TransactionTooLarge
        dustOutput -> ZcashError.PostQuantumDust
        dustChange -> ZcashError.DustChange
        postQuantumKeyRequired -> ZcashError.SigningFailed
        else -> null
    }

    private suspend fun <T> beforeBroadcast(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        throw e as? NotBroadcastException ?: NotBroadcastException(e)
    }

    /**
     * An unavailable session never started the operation, so nothing was reserved or sent. A TEX
     * payment's address taken by another one is shown like the not-ready refusal: preparing again cures both.
     */
    private suspend fun broadcastThroughSession(
        tooLarge: ZcashError,
        broadcast: suspend (ZcashSession) -> ZcashSessionResult<BroadcastResult>,
    ): BroadcastResult {
        val result = try {
            session?.let { broadcast(it) }
        } catch (e: NotBroadcastException) {
            val refusal = (e.cause as? ZcashException)?.let { cause ->
                if (cause.transactionTooLarge) tooLarge else cause.texRefusal?.toZcashError()
            }
            throw refusal?.let(::NotBroadcastException) ?: e
        }
        return (result as? ZcashSessionResult.Success)?.value
            ?: throw NotBroadcastException(IllegalStateException("Zcash wallet session is unavailable"))
    }

    override suspend fun signOffline(request: OfflineSignRequest): SignedOfflineZcashTransaction {
        require(request is OfflineZcashSignRequest) { "OfflineZcashSignRequest is required" }
        return requireWallet { zcash, id ->
            val recipient = recipient(request.amount, request.address, request.memo, request.allowPublicOutput)
            val prepared = zcash.preparePayment(id, recipient)
            val plan = zcash.plan(prepared)
            if (plan.steps > 1) throw ZcashError.TexOfflineNotSupported
            val raw = zcash.extract(sign(zcash, id, prepared))
            SignedOfflineZcashTransaction(
                rawHex = raw.toRawHexString(),
                txHash = ZcashSdk.transactionId(raw).canonicalTransactionHash(),
                fee = plan.fee.convertZatoshiToZec(),
            )
        }
    }

    override suspend fun broadcastRawTransaction(
        rawTransactionHex: String,
        metadata: OfflineBroadcastMetadata?,
    ): BroadcastRawTransactionResult {
        val (txHash, raw, height) = beforeBroadcast {
            val normalizedRawHex = rawTransactionHex.trim()
            require(RawTransactionHex.isValid(normalizedRawHex)) {
                "Valid raw transaction hex is required"
            }
            val rawBytes = normalizedRawHex.hexToByteArray()
            val hash = (metadata as? OfflineBroadcastMetadata.Zcash)?.txHash
                ?: ZcashSdk.transactionId(rawBytes)
            Triple(hash, rawBytes, requireWallet { zcash, _ -> zcash.latestHeight() })
        }
        return broadcastThroughSession(tooLarge = ZcashError.RawTransactionTooLarge) {
            it.broadcastReserved(ZcashOutgoing.Raw(raw, height, requireOwnInputs = false))
        }.toBroadcastResult(txHash)
    }

    private fun recipient(
        amount: BigDecimal,
        address: String,
        memo: String,
        allowPublicOutput: Boolean,
        opReturn: String? = null,
    ): Recipient {
        val trimmed = address.trim()
        // A memo rides in a shielded output the planner silently drops for a transparent one.
        if (isTrezorAccount && memo.isNotBlank()) {
            throw ZcashError.TrezorMemoNotSupported
        }
        requireTexPayable(trimmed)
        return Recipient(
            address = trimmed,
            amount = amount.convertZecToZatoshi(),
            memo = memo.takeIf { it.isNotBlank() },
            pools = recipientPools(trimmed, allowPublicOutput),
            opReturn = opReturn,
        )
    }

    override suspend fun getOwnAddresses(): List<String> =
        listOfNotNull(ownAddresses?.sapling, ownAddresses?.unified, ownAddresses?.orchard).distinct()

    override suspend fun locate(address: String): HardwareAddressPosition? =
        walletOrNull { zcash, id -> zcash.transparentAddressIndex(id, address) }
            ?.let { HardwareAddressPosition(change = false, index = it) }

    /** Resolved before the pending row is registered, so the caller knows what is about to move. */
    suspend fun shieldingTarget(): ShieldingTarget = requireWallet { zcash, id ->
        val shielded = requireNotNull(shieldingAddress) { "No shielded receiver to shield into" }
        val amount = zcash.shieldingAmount(id, shieldingSource, shielded, shieldingOptions)
        if (amount <= 0) throw LocalizedException(Res.string.Swap_ErrorInsufficientBalance)
        ShieldingTarget(address = shielded, amount = amount)
    }

    private val shieldingAddress: String?
        get() = ownAddresses?.unified ?: ownAddresses?.orchard

    /** False once the server refused post-quantum lookups, so incoming payments to that address go unseen. */
    suspend fun postQuantumHistoryAvailable(): Boolean =
        walletOrNull { zcash, _ -> zcash.postQuantumHistoryAvailable() } ?: true

    /** Only a hint: a failed lookup must not turn a valid recipient into an address error. */
    override suspend fun isUnseenOwnPostQuantum(address: String): Boolean {
        if (ownAddresses?.postQuantum?.equals(address.trim(), ignoreCase = true) != true) return false
        return try {
            !postQuantumHistoryAvailable()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private val _postQuantumShieldable = MutableStateFlow(false)

    /** Whether Shield Funds has anything to move from this post-quantum wallet; false for any other one. */
    val postQuantumShieldableFlow: StateFlow<Boolean> = _postQuantumShieldable.asStateFlow()

    val postQuantumShieldable: Boolean
        get() = _postQuantumShieldable.value

    private var postQuantumShieldableUnknown = false

    /**
     * Apart from the balance collector: the quote needs the network, and waiting for it would hold back
     * this wallet's debit while another pool already shows the incoming side of the same send.
     */
    private suspend fun followPostQuantumShieldable(session: ZcashSession) {
        var quoted: ZcashSessionState? = null
        var lastSyncState: SyncState? = null
        var retryOnSynced = false
        session.state.collectLatest { state ->
            if (lastSyncState != state.syncState && state.syncState == SyncState.Synced) retryOnSynced = true
            lastSyncState = state.syncState
            val changed = quoted?.balance != state.balance || quoted?.maxSpendable != state.maxSpendable
            if (!changed && !(retryOnSynced && postQuantumShieldableUnknown)) return@collectLatest
            refreshPostQuantumShieldable(state)
            quoted = state
            retryOnSynced = false
        }
    }

    private suspend fun refreshPostQuantumShieldable(state: ZcashSessionState) {
        val resolved = resolvePostQuantumShieldable(state)
        postQuantumShieldableUnknown = resolved == null
        if (resolved != null) _postQuantumShieldable.value = resolved
    }

    /** Null when unknown: the quote needs the network, so offline or failed it proves nothing. */
    private suspend fun resolvePostQuantumShieldable(state: ZcashSessionState): Boolean? {
        if (addressSpecTyped != AddressSpecType.PostQuantum) return false
        if ((state.maxSpendable[sourcePools] ?: 0L) <= 0L) return false
        val shielded = shieldingAddress ?: return false
        if (isNetworkPaused) return null
        return try {
            walletOrNull { zcash, id ->
                zcash.shieldingAmount(id, shieldingSource, shielded, shieldingOptions)
            }?.let { it > 0 }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            zcashLogger.w { "Shielding amount failed error=${e.zcashErrorName}" }
            null
        }
    }

    suspend fun proposeShielding(target: ShieldingTarget): String = broadcastSigned(summary = null) { zcash, id ->
        zcash.prepareShielding(id, target)
    }.message

    /** Prepared once: confirming it broadcasts exactly what the user saw, whatever a later sync selects. */
    suspend fun shieldingQuote(target: ShieldingTarget): ShieldingQuote = requireWallet { zcash, id ->
        val prepared = zcash.prepareShielding(id, target)
        val plan = zcash.plan(prepared)
        ShieldingQuote(
            target = target,
            fee = plan.fee,
            // Ironwood actions add zero-value padding inputs; only real source coins count.
            coins = plan.inputs.count { it.pool == shieldingSource && (it.amount ?: 0L) > 0L },
            prepared = prepared,
        )
    }

    suspend fun shield(quote: ShieldingQuote): String =
        broadcastSigned(summary = null) { _, _ -> quote.prepared }.message

    private suspend fun ZcashWallet.prepareShielding(account: Int, target: ShieldingTarget): PreparedTransaction =
        prepareOrInsufficient(
            account,
            recipients = listOf(Recipient(address = target.address, amount = target.amount)),
            options = shieldingOptions.copy(recipientPaysFee = true),
        )

    override suspend fun generateOneTimeAddress(): String? = try {
        // Rows recreated after a restore must exist first, or the SDK would hand out an issued index again.
        transparentIndexStore.prepare(sessionOrThrow())
        transparentAddressMutex.withLock {
            val address = requireWallet { zcash, id -> zcash.nextTransparentAddress(id) }
            address?.also { issued ->
                // The index first: an unsent row is reused after a restart, so the backup must already cover it.
                requireWallet { zcash, id -> zcash.transparentAddressIndex(id, issued) }
                    ?.let { transparentIndexStore.raise(wallet.account.id, it) }
                singleUseAddressManager.saveNewAddress(issued)
            }
        }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        zcashLogger.w { "Single-use transparent address failed error=${error.zcashErrorName}" }
        null
    }

    // endregion

    // region Ironwood migration

    /**
     * The Orchard balance that has to be moved to Ironwood, or `null` when migration is not
     * applicable. Orchard and Ironwood are both surfaced by the unified token, so only that
     * adapter can migrate. Resolved in [onSessionState] before any balance is published.
     */
    val ironwoodMigrationRequiredBalance: BigDecimal?
        get() = ironwoodMigrationAmount?.convertZatoshiToZec()

    private suspend fun resolveIronwoodMigrationAmount(state: ZcashSessionState): Long? {
        if (addressSpecTyped != AddressSpecType.Unified) return null
        if (wallet.account.type !is AccountType.Mnemonic) return null
        if (!state.syncState.isSynced()) return null
        if (state.latestHeight < IRONWOOD_ACTIVATION_HEIGHT) return null
        val orchard = state.balance[Pool.ORCHARD]
        // Migration spends the whole pool and fails while any Orchard note is still pending,
        // so offering it before everything is spendable only produces an unactionable error.
        if (orchard.available <= 0 || orchard.pending > 0) return null
        // Below the SDK's standard-denomination floor migration is already complete: it would
        // plan no transaction at all.
        return orchard.available.takeIf { migrationIncomplete() }
    }

    private suspend fun migrationIncomplete(): Boolean {
        val status = try {
            walletOrNull { zcash, id -> zcash.migrationStatus(id) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            zcashLogger.w { "Ironwood migration status failed error=${error.zcashErrorName}" }
            null
        }
        return status != null && status.phase != MigrationPhase.COMPLETE
    }

    /**
     * The migration moves notes one at a time, so the total fee is only known once every step has
     * run; what is offered up front is the per-step minimum multiplied by the steps still due.
     */
    suspend fun proposeIronwoodMigration(): IronwoodMigrationProposal {
        val available = checkNotNull(poolBalance?.get(Pool.ORCHARD)?.available?.takeIf { it > 0 }) {
            "No spendable Orchard balance"
        }
        val (status, feePerAction) = requireWallet { zcash, id ->
            zcash.migrationStatus(id) to zcash.feePerAction(latestHeight + 1)
        }
        val steps = status.remainingSteps()
        // A zero-step proposal would leave the Migrate button enabled for a migration that
        // plans nothing.
        if (steps == 0L) throw LocalizedException(Res.string.zcash_migration_error_nothing_to_migrate)
        val fee = steps * MIN_ACTIONS * feePerAction
        return IronwoodMigrationProposal(
            amount = (available - fee).coerceAtLeast(0).convertZatoshiToZec(),
            fee = fee.convertZatoshiToZec(),
        )
    }

    /**
     * Runs the migration to completion and reports the first transaction it broadcast. It stops on
     * the first step that changes nothing — the next anchor block has not arrived yet — so what is
     * left is migrated by the next attempt rather than by paying for a step that does not advance.
     */
    suspend fun executeIronwoodMigration(): String = withSpendingKey { key ->
        val txIds = mutableListOf<String>()
        var status = beforeBroadcast { requireWallet { zcash, id -> zcash.migrationStatus(id) } }
        try {
            while (status.phase != MigrationPhase.COMPLETE) {
                val step = migrationStepAndRefresh(
                    step = { requireWallet { zcash, id -> zcash.migrationStep(id, key) } },
                    refresh = this@ZcashAdapter::refresh,
                )
                step.txid?.let(txIds::add)
                if (step.event == MigrationEvent.NOTHING_TO_DO || step.status == status) break
                status = step.status
            }
        } finally {
            rememberIronwoodMigration(txIds)
        }
        txIds.firstOrNull() ?: throw NotBroadcastException(
            LocalizedException(Res.string.zcash_migration_error_nothing_to_migrate)
        )
    }

    /**
     * Once the transaction is mined and rescanned from chain its outputs are reported as change
     * and no longer as recipients of this account, so the "transfer to self" heuristic stops
     * matching. Only the recorded transaction id keeps the migration label.
     */
    private suspend fun rememberIronwoodMigration(transactionHashes: List<String>) =
        ironwoodMigrations.remember(wallet.account.id, transactionHashes)

    data class IronwoodMigrationProposal(val amount: BigDecimal, val fee: BigDecimal)

    /** The shielded source moves as one transaction; the recipient pays the fee out of it. */
    data class ShieldingTarget(val address: String, val amount: Long)

    class ShieldingQuote(
        val target: ShieldingTarget,
        val fee: Long,
        val coins: Int,
        internal val prepared: PreparedTransaction,
    )

    // endregion

    // region transactions

    override val explorerTitle: String
        get() = "blockchair.com"

    override val transactionsState: AdapterState
        get() = syncState

    override val transactionsStateUpdatedFlowable: Flowable<Unit>
        get() = adapterStateUpdatedSubject.toFlowable(BackpressureStrategy.BUFFER)

    override val lastBlockInfo: LastBlockInfo?
        get() = latestHeight.takeIf { it > 0 }?.let { LastBlockInfo(it) }

    override val lastBlockUpdatedFlowable: Flowable<Unit>
        get() = lastBlockUpdatedSubject.toFlowable(BackpressureStrategy.BUFFER)

    override suspend fun getTransactions(
        from: TransactionRecord?,
        token: Token?,
        limit: Int,
        transactionType: FilterTransactionType,
        address: String?,
        period: TimestampRange?,
    ): List<TransactionRecord> {
        val fromParams = from?.let { Triple(it.transactionHash, it.timestamp, it.transactionIndex) }
        return transactionsProvider
            .getTransactions(fromParams, transactionType, address, limit, period)
            .map(::getTransactionRecord)
    }

    override suspend fun getOldestTransactionTimestamp(
        token: Token?,
        transactionType: FilterTransactionType,
        address: String?,
    ): Long? = transactionsProvider.oldestTimestamp(transactionType, address)

    override fun getTransactionRecordsFlow(
        token: Token?,
        transactionType: FilterTransactionType,
        address: String?,
    ): Flow<List<TransactionRecord>> =
        transactionsProvider.getNewTransactionsFlowable(transactionType, address)
            .map { transactions -> transactions.map(::getTransactionRecord) }

    override fun getTransactionsReloadSignalFlow(): Flow<Unit> =
        transactionsProvider.transactionsReloadSignalFlow

    override fun getTransactionUrl(transactionHash: String): String =
        "https://blockchair.com/zcash/transaction/$transactionHash"

    private fun getTransactionRecord(transaction: Transaction): TransactionRecord {
        val isIronwoodMigration = !transaction.isIncoming &&
            ironwoodMigrations.contains(wallet.account.id, transaction.txid)
        // A migration keeps the funds in the wallet, so the moved amount is what was received
        // back rather than the net change of the balance. Everything else excludes the fee from
        // an actual send; a fee-only transaction (e.g. Shield Funds) keeps its net spend.
        val amount = when {
            isIronwoodMigration -> transaction.totalReceived.convertZatoshiToZec()
            else -> transaction.amountWithoutFee.convertZatoshiToZec()
        }
        return BitcoinTransactionRecord(
            token = wallet.token,
            uid = transaction.txid,
            transactionHash = transaction.txid,
            transactionIndex = transaction.id,
            blockHeight = transaction.height.takeIf { it > 0 },
            confirmationsThreshold = CONFIRMATIONS_THRESHOLD,
            timestamp = transaction.time,
            fee = transaction.fee.takeIf { it > 0 }
                ?.let { TransactionValue.CoinValue(wallet.token, it.convertZatoshiToZec()) },
            failed = transaction.failed,
            lockInfo = null,
            conflictingHash = null,
            showRawTransaction = false,
            amount = amount,
            from = null,
            to = transaction.recipient?.let(::listOf),
            changeAddresses = null,
            sentToSelf = !isIronwoodMigration && !transaction.isIncoming && transaction.keptInAccount,
            memo = transaction.memo,
            source = wallet.transactionSource,
            replaceable = false,
            transactionRecordType = if (transaction.isIncoming) {
                TransactionRecordType.BITCOIN_INCOMING
            } else {
                TransactionRecordType.BITCOIN_OUTGOING
            },
            isIronwoodMigration = isIronwoodMigration,
        ).also { it.missingDetails = transaction.missingDetails }
    }

    /** The server that learns from [fetchDetailsPublicly] whose transaction it is. */
    val detailsServer: String
        get() = (session?.serverUrl ?: serverManager.current.url).substringAfter("://").substringBeforeLast(":")

    /**
     * Asks [server], the one the user agreed to, and fails when the wallet has moved to another. The SDK
     * writes the answer even for a page that is gone, so the history is reread then too.
     */
    suspend fun fetchDetailsPublicly(txid: String, server: String) = withContext(NonCancellable) {
        requireWallet { wallet, accountId ->
            check(server == detailsServer) { "The server has changed" }
            wallet.fetchDetailsPublicly(accountId, txid)
        }
        refresh()
    }

    /** The SDK's value counts the fee when funds leave; a transaction that only pays the fee keeps it. */
    private val Transaction.amountWithoutFee: Long
        get() = (value + fee).takeIf { it < 0 } ?: value

    /** Nothing left the account but the fee: the funds only moved between its own pools or addresses. */
    private val Transaction.keptInAccount: Boolean
        get() = fee > 0 && poolValues.isNotEmpty() && poolValues.values.sum() + fee >= 0

    // endregion

    enum class ZCashAddressType {
        Shielded, Transparent, Unified, PostQuantum
    }

    sealed class ZcashError : Exception() {
        object InvalidAddress : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.SwapSettings_Error_InvalidAddress)
        }

        object SendToSelfNotAllowed : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.Send_Error_SendToSelf, "ZEC")
        }

        object TrezorPostQuantumRecipient : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.zcash_error_trezor_post_quantum)
        }

        object LedgerPostQuantumRecipient : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.zcash_error_ledger_post_quantum)
        }

        object PostQuantumToTex : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.zcash_error_post_quantum_to_tex)
        }

        object TransactionTooLarge : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.zcash_error_tx_too_large)
        }

        object RawTransactionTooLarge : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.zcash_error_raw_tx_too_large)
        }

        object PostQuantumDust : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.zcash_error_post_quantum_dust)
        }

        object DustChange : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.zcash_error_dust_change)
        }

        object SigningFailed : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.zcash_error_signing_failed)
        }

        object SaplingPoolClosed : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.send_zcash_sapling_pool_closed)
        }

        object TrezorTransparentOnly : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.send_trezor_zcash_transparent_only)
        }

        object TrezorMemoNotSupported : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.send_trezor_zcash_memo_not_supported)
        }

        object TrezorUnifiedAddressNoTransparentReceiver : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.send_trezor_zcash_unified_no_transparent_receiver)
        }

        object LedgerSaplingRecipient : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.send_ledger_zcash_sapling_not_supported)
        }

        object LedgerTexFromShielded : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.send_ledger_zcash_tex_from_shielded)
        }

        /** An account without a transparent key cannot fund the transparent step ZIP 320 requires. */
        object TexNotSupported : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.send_zcash_tex_not_supported)
        }

        object TexOfflineNotSupported : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.send_zcash_tex_offline_not_supported)
        }

        object TexNotReady : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.send_confirmation_syncing_warning)
        }

        object TexTooManyPending : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.send_zcash_tex_too_many_pending)
        }

        /** Too many inputs or outputs for the Ledger app to sign at once. */
        object LedgerTransactionTooLarge : ZcashError() {
            override val message: String
                get() = Translator.getString(Res.string.send_ledger_zcash_transaction_too_large)
        }

        /** [deviceModel] is the account's stored internal model id; null when metadata is absent or unrecognized. */
        class TrezorFirmwareRequired(private val deviceModel: String?) : ZcashError() {
            override val message: String
                get() = Translator.getString(
                    Res.string.send_trezor_zcash_firmware_required,
                    HardwareWalletSupport.trezorDisplayName(deviceModel) ?: DEFAULT_TREZOR_DEVICE_NAME,
                    HardwareWalletSupport.zcashUnifiedAddressFirmware,
                )
        }
    }

    companion object {
        private const val CONFIRMATIONS_THRESHOLD = 10
        private const val SHIELDING_CONFIRMATIONS = 1
        private const val DIAG_INTERVAL_MS = 30_000L
        private const val DEFAULT_TREZOR_DEVICE_NAME = "Trezor"

        /** NU6.3 activation on mainnet. */
        private const val IRONWOOD_ACTIVATION_HEIGHT = 3_428_143

        private const val NO_FEASIBLE_SELECTION = "No feasible note selection found"

        /** ZIP-317 charges at least this many actions for any transaction. */
        private const val MIN_ACTIONS = 2

        private const val MINERS_FEE_ZATOSHI = 10_000L
        val MINERS_FEE: BigDecimal = MINERS_FEE_ZATOSHI.convertZatoshiToZec()

        /** The least a transfer from Sapling to a Unified address costs: a remainder up to it cannot be moved there. */
        private const val SAPLING_EXIT_FEE_ZATOSHI = 4_000L
    }
}

private fun TexRefusal.toZcashError(): ZcashAdapter.ZcashError? = when (this) {
    TexRefusal.EPHEMERAL_NOT_READY, TexRefusal.ADDRESS_TAKEN -> ZcashAdapter.ZcashError.TexNotReady
    TexRefusal.TOO_MANY_PENDING -> ZcashAdapter.ZcashError.TexTooManyPending
    else -> null
}

private fun ExternalSigningRefusal.toZcashError(): ZcashAdapter.ZcashError =
    if (this == ExternalSigningRefusal.SAPLING) {
        ZcashAdapter.ZcashError.LedgerSaplingRecipient
    } else {
        ZcashAdapter.ZcashError.LedgerTransactionTooLarge
    }

/** Which pools an address spec spends from; Unified holds Orchard and its Ironwood change. */
/** The wallet's own view of an account transaction; null when it never touched the wallet's pools. */
internal fun Transaction.inPools(pools: PoolSet): Transaction? {
    if (poolValues.isEmpty()) return this
    val own = poolValues.filterKeys { it in pools }
    if (own.isEmpty()) return null
    val value = own.values.sum()
    // Unconfirmed rows are incoming-only: the paying wallet's pending draft stands for its side.
    if (height == 0 && value <= 0) return null
    return copy(value = value, isChange = isChange && own.size == poolValues.size)
}

internal fun AddressSpecType?.pools(): PoolSet = when (this) {
    null, AddressSpecType.Shielded -> PoolSet.of(Pool.SAPLING)
    AddressSpecType.Transparent -> PoolSet.of(Pool.TRANSPARENT)
    AddressSpecType.Unified -> PoolSet.of(Pool.ORCHARD, Pool.IRONWOOD)
    AddressSpecType.PostQuantum -> PoolSet.of(Pool.POST_QUANTUM)
}

internal fun PoolBalance.forSpec(spec: AddressSpecType?): Balance =
    spec.pools().toList().fold(Balance()) { total, pool -> total + get(pool) }

// `locked` holds inputs of our own unconfirmed sends: they may already be spent, so they are not shown.
internal fun Balance.toBalanceData() = BalanceData(
    available = available.convertZatoshiToZec(),
    pending = pending.convertZatoshiToZec(),
)

private operator fun Balance.plus(other: Balance) = Balance(
    available = available + other.available,
    locked = locked + other.locked,
    changePending = changePending + other.changePending,
    valuePending = valuePending + other.valuePending,
)

/** Every remaining Orchard standard note needs one step, plus one to split the non-standard ones. */
private fun MigrationStatus.remainingSteps(): Long =
    standardNotes.toLong() + if (nonStandardNotes > 0) 1 else 0

internal fun BroadcastResult.toBroadcastResult(txHash: String): BroadcastRawTransactionResult = when {
    // An accepted broadcast reports the txid it assigned; a rejection reports the node's reason.
    accepted -> BroadcastRawTransactionResult(
        txHash = message.canonicalTransactionHash(),
        status = BroadcastRawTransactionStatus.Submitted,
    )

    message.isZcashAlreadyCommittedToBestChainError() -> BroadcastRawTransactionResult(
        txHash = txHash.canonicalTransactionHash(),
        status = BroadcastRawTransactionStatus.AlreadyKnown,
    )

    saplingFrozen -> throw rejection(LocalizedException(Res.string.zcash_sapling_paused_raw))

    else -> throw rejection(ZcashException("Zcash raw transaction broadcast failed ($errorCode): $message"))
}

/** Only released inputs prove the transaction is dead, so that its pending row may go. */
private fun BroadcastResult.rejection(failure: Exception): Exception =
    if (inputsReleased) NotBroadcastException(failure) else failure

internal fun zcashRestartDelayFor(attempt: Int, baseMs: Long, maxMs: Long): Long =
    (baseMs shl attempt.coerceAtMost(3)).coerceAtMost(maxMs)

internal suspend fun <T> migrationStepAndRefresh(
    step: suspend () -> T,
    refresh: suspend () -> Unit,
): T = try {
    step()
} finally {
    refresh()
}

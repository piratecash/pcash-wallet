package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.entities.EmergencyTransfer
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.EmergencyTransferWithDetails
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.entities.nativeTokenQuery
import cash.p.terminal.wallet.tokenQueryId
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Runs one transfer at a time in the application scope, so leaving the screen does not stop it. */
class EmergencyTransferEngine(
    private val accountManager: IAccountManager,
    private val walletManager: IWalletManager,
    private val adapterManager: IAdapterManager,
    private val planner: EmergencyTransferPlanner,
    private val preparer: EmergencyDestinationPreparer,
    private val resolver: DestinationAddressResolver,
    private val destinationFilter: EmergencyDestinationFilter,
    private val storage: EmergencyTransferStorage,
    private val dispatcherProvider: DispatcherProvider,
) {
    private val logger = Logger.withTag("EmergencyTransferEngine")
    private val _state = MutableStateFlow(EmergencyTransferState())
    val state: StateFlow<EmergencyTransferState> = _state.asStateFlow()

    @Volatile
    private var running: Job? = null

    // A running transfer looks unfinished in storage: normalising must never overlap a run.
    private val storeLock = Mutex()

    // Switching accounts during a run would interrupt its remaining sends: a hand-off waits here for its end.
    @OptIn(ExperimentalAtomicApi::class)
    private val pendingHandOff = AtomicReference<HandOff?>(null)

    private class HandOff(val destinationId: String, val promptBackup: Boolean)

    init {
        // A store opened later (another desktop vault) may hold a transfer a dead process left unfinished.
        dispatcherProvider.applicationScope.launch(dispatcherProvider.io) {
            accountManager.accountsLoadedFlow.first { it }
            storage.storesChanged.collect {
                failureOf {
                    storeLock.withLock { normalizeUnfinished() }
                    cleanup()
                }?.let { logger.w(it) { "Restoring unfinished transfers failed" } }
            }
        }
    }

    private class Run(
        val plan: EmergencyTransferPlan,
        val transferId: String,
        val startedAt: Long,
        val lastAttempts: Map<String, Int>,
    )

    /** While a transfer runs, its job: [state] keeps describing that transfer, [plan] is not started. */
    @OptIn(ExperimentalUuidApi::class)
    fun start(plan: EmergencyTransferPlan): Job {
        running?.takeIf { it.isActive }?.let { return it }
        val transferId = plan.transferId ?: Uuid.random().toString()
        _state.value = EmergencyTransferState(
            transferId = transferId,
            assets = plan.assets.associate { it.wallet.tokenQueryId to it.state },
            running = true,
        )
        return dispatcherProvider.applicationScope.launch(dispatcherProvider.io) {
            try {
                failureOf {
                    storeLock.withLock {
                        normalizeUnfinished()
                        execute(plan, transferId)
                    }
                }?.let(::stopAfterFailure)
            } finally {
                _state.update { it.copy(running = false) }
            }
        }.also { job ->
            running = job
            job.invokeOnCompletion { dispatcherProvider.applicationScope.launch(dispatcherProvider.io) { handOff() } }
        }
    }

    /**
     * The destination, if it still exists, becomes active; [promptBackup] asks for a backup it lacks.
     * While a transfer runs, this happens when it ends.
     */
    @OptIn(ExperimentalAtomicApi::class)
    suspend fun handOffToDestination(destinationId: String, promptBackup: Boolean) {
        pendingHandOff.store(HandOff(destinationId, promptBackup))
        if (running?.isActive != true) handOff()
    }

    /** Drops a hand-off still waiting for the end of a run. */
    @OptIn(ExperimentalAtomicApi::class)
    fun cancelHandOff() = pendingHandOff.store(null)

    // Taken atomically: the caller and the end of a run may both get here, only one hands off.
    @OptIn(ExperimentalAtomicApi::class)
    private suspend fun handOff() {
        val handOff = pendingHandOff.exchange(null) ?: return
        val destination = accountManager.account(handOff.destinationId) ?: return
        withContext(dispatcherProvider.io) { accountManager.setActiveAccountId(destination.id) }
        if (handOff.promptBackup && !destination.hasAnyBackup) accountManager.requestBackupPrompt(destination)
    }

    /** The planner reads the active account's adapters: [source] becomes active and its adapters are built. */
    suspend fun activateSource(source: Account) {
        withContext(dispatcherProvider.io) {
            if (accountManager.activeAccount?.id != source.id) accountManager.setActiveAccountId(source.id)
        }
        walletManager.activeWalletsAccountIdFlow.first { it == source.id }
    }

    /** A retry that found nothing to send still settles the assets its record keeps open. */
    fun reconcile(plan: EmergencyTransferPlan): Job =
        dispatcherProvider.applicationScope.launch(dispatcherProvider.io) {
            val transferId = plan.transferId ?: return@launch
            failureOf {
                storeLock.withLock {
                    storedTransfer(plan.destination.id, transferId)?.let { markNothingLeft(it, plan) }
                }
            }?.let { error -> logger.w { "Reconcile stopped by ${error::class.simpleName}" } }
        }

    /** Deletes the records the retention rules no longer keep. */
    suspend fun cleanup() {
        val now = nowMs()
        accountManager.accounts.forEach { account ->
            val transfers = storage.transfersForAccount(account.id)
            transfers.filter { it.shouldDelete(now, transfers) }.forEach { storage.delete(account.id, it.transfer.id) }
        }
    }

    private suspend fun execute(plan: EmergencyTransferPlan, transferId: String) {
        failureOf { preparer.prepare(plan) }?.let { error ->
            logger.w(error) { "Destination preparation failed" }
            plan.assets.filter { it.state is AssetState.Planned }.forEach { setState(it, errorOutcome()) }
            _state.update { it.copy(preparationFailed = true) }
            return
        }
        val startedAt = nowMs()
        val run = Run(plan, transferId, startedAt, persistPlan(plan, transferId, startedAt))
        // One group per kit instance: the wallet whose native coin pays the fees (on TON, each wallet version).
        val groups = plan.assets.filter { it.state is AssetState.Planned }.groupBy { it.wallet.token.nativeTokenQuery }
        coroutineScope { groups.values.map { async { sendGroup(run, it) } }.awaitAll() }
        storage.setEngineFinished(plan.destination.id, transferId, finished = true)
        cleanup()
    }

    /** Returns the last attempt number of every asset stored before this run. */
    private suspend fun persistPlan(
        plan: EmergencyTransferPlan,
        transferId: String,
        runStartedAt: Long,
    ): Map<String, Int> {
        val destinationId = plan.destination.id
        val assets = plan.assets.map { it.toEntity(transferId, runStartedAt) }
        // Unfinished first: cleanup leaves an unfinished record alone, so the one read next stays.
        if (plan.transferId != null) storage.setEngineFinished(destinationId, transferId, finished = false)
        // A retry whose record was cleaned up meanwhile records the transfer anew before anything is sent.
        val stored = plan.transferId?.let { storedTransfer(destinationId, it) }
        if (stored == null) {
            storage.insert(newTransfer(plan, transferId, runStartedAt), assets)
            return emptyMap()
        }
        markNothingLeft(stored, plan)
        assets.forEach { storage.upsertAsset(destinationId, it) }
        return stored.attempts
            .groupBy { it.tokenQueryId }
            .mapValues { (_, attempts) -> attempts.maxOf { it.attempt } }
    }

    private suspend fun storedTransfer(destinationId: String, transferId: String): EmergencyTransferWithDetails? =
        storage.transfersForAccount(destinationId).find { it.transfer.id == transferId }

    private fun newTransfer(plan: EmergencyTransferPlan, transferId: String, createdAt: Long) = EmergencyTransfer(
        id = transferId,
        accountId = plan.destination.id,
        sourceAccountId = plan.source.id,
        createdAt = createdAt,
        feeLevel = plan.feeLevel.name,
        engineFinished = false,
        dismissedAt = null,
    )

    // The planner leaves out an enabled wallet with nothing on it: whatever kept that asset open is done.
    // A disabled wallet is left out too, but nothing says its balance is gone.
    private suspend fun markNothingLeft(stored: EmergencyTransferWithDetails, plan: EmergencyTransferPlan) {
        val planned = plan.assets.map { it.wallet.tokenQueryId }.toSet()
        val enabled = walletManager.getWallets(plan.source).map { it.tokenQueryId }.toSet()
        stored.assets.filter {
            it.tokenQueryId in enabled && it.tokenQueryId !in planned && stored.isRemaining(it)
        }.forEach {
            val skipped = EmergencyTransferMapper.skipColumn(AssetState.Skipped(SkipReason.NothingLeft))
            storage.upsertAsset(plan.destination.id, it.copy(skipReason = skipped, plannedAt = null))
        }
    }

    private suspend fun sendGroup(run: Run, assets: List<PlannedAsset>) {
        val (natives, tokens) = assets.partition { it.paysOwnFee }
        // The tokens' fee coin: the native wallet's balance, or a token's view of it when that wallet is off.
        val budget = tokens.firstOrNull()?.let { adapterManager.feeBalance(natives.firstOrNull() ?: it) }
            ?.let(::NativeBudget)
        val ordered = tokens + natives
        ordered.forEachIndexed { index, asset ->
            budget?.awaitDebit()
            if (sendAsset(run, asset, budget) == INTERRUPTED) {
                ordered.drop(index + 1).forEach { record(run, it, nextAttempt(run, it), INTERRUPTED) }
                return
            }
        }
    }

    // The source must still be what the user confirmed, and the destination still one the picker would offer.
    private suspend fun canSend(run: Run): Boolean {
        val source = accountManager.account(run.plan.source.id) ?: return false
        return accountManager.activeAccount?.id == source.id &&
            destinationFilter.destinations(source).any { it.id == run.plan.destination.id }
    }

    /** A refusal the next balance update can lift is quoted and checked once more, then sent once more. */
    private suspend fun sendAsset(run: Run, asset: PlannedAsset, budget: NativeBudget?): SendOutcome {
        val number = nextAttempt(run, asset)
        val outcome = attemptSend(run, asset, budget, number)
        if (!outcome.isRetriableRefusal(asset)) return outcome
        adapterManager.feeBalance(asset)?.let { it.awaitChange(it.read()) }
        return attemptSend(run, asset, budget, number + 1)
    }

    private fun SendOutcome.isRetriableRefusal(asset: PlannedAsset): Boolean =
        when ((this as? AssetState.NotSent)?.reason) {
            SkipReason.StaleSequence -> true
            SkipReason.InsufficientFunds -> asset.paysOwnFee
            else -> false
        }

    private suspend fun attemptSend(run: Run, asset: PlannedAsset, budget: NativeBudget?, number: Int): SendOutcome {
        if (!canSend(run)) return record(run, asset, number, INTERRUPTED)
        val address = destinationAddress(run, asset)
            ?: return record(run, asset, number, AssetState.NotSent(SkipReason.AddressUnavailable))
        val ready = when (val quote = requote(run, asset, address, budget)) {
            is AssetState.Skipped -> return record(run, asset, number, AssetState.NotSent(quote.reason, quote.detail))
            is Quote.Ready -> quote
        }
        // The quote may have waited on the network for a minute: the accounts are checked again.
        if (!canSend(run)) return record(run, asset, number, INTERRUPTED)
        keepLockedPart(run, asset.copy(destinationAddress = address), ready)
        val attempt = recordAttempt(run, asset, number, AssetState.Sending, ready)
        var signedHash: String? = null
        val recorder = SignedTransactionRecorder { hash ->
            signedHash = hash
            storage.updateAttempt(run.plan.destination.id, attempt.copy(txHashes = listOf(hash)))
        }
        val outcome = send(ready, recorder)
        if (budget != null && outcome !is AssetState.NotSent && ready.feeToken != asset.wallet.token) {
            budget.debit(ready.nativeCost)
        }
        update(run, attempt, ready, outcome, signedHash)
        return outcome
    }

    // The send-time quote decides what stays locked: the planned marker may be stale by now.
    private suspend fun keepLockedPart(run: Run, asset: PlannedAsset, ready: Quote.Ready) {
        val sent = asset.copy(lockedAmount = ready.lockedAmount, heldReason = ready.heldReason)
        if (sent.holdsPart == asset.holdsPart && sent.heldReason == asset.heldReason) return
        storage.upsertAsset(run.plan.destination.id, sent.toEntity(run))
    }

    // A new destination's BEAM wallet exists only once the account is saved: its address is read and kept now.
    private suspend fun destinationAddress(run: Run, asset: PlannedAsset): String? {
        asset.destinationAddress?.let { return it }
        val address = (resolver.destination(run.plan.destination, asset.wallet.token) as? DestinationAddress)?.address
            ?.takeIf { it != asset.sourceAddress } ?: return null
        storage.upsertAsset(run.plan.destination.id, asset.copy(destinationAddress = address).toEntity(run))
        return address
    }

    private suspend fun requote(run: Run, asset: PlannedAsset, address: String, budget: NativeBudget?): Quote {
        return when (val quote = planner.quote(asset.wallet, address, run.plan.feeLevel, asset.confirmedParams)) {
            is AssetState.Skipped -> quote
            is Quote.Ready -> quote.cappedBy(budget)
        }
    }

    /** An exception after the send started does not prove that nothing reached the network. */
    private suspend fun send(quote: Quote.Ready, recorder: SignedTransactionRecorder): SendOutcome =
        outcomeOf { requireNotNull(planner.sender(quote.wallet)).send(quote, recorder) }.getOrElse { e ->
            logger.w(e) { "Send ended without an answer for ${quote.wallet.token.blockchainType.uid}" }
            AssetState.Unacknowledged(emptyList())
        }

    // A token goes by its own quote; only the native send is capped while a token debit has not shown.
    private fun Quote.Ready.cappedBy(budget: NativeBudget?): Quote {
        if (budget == null || feeToken != wallet.token) return this
        return budget.cap(amount, fee)?.let { copy(amount = it) } ?: AssetState.Skipped(SkipReason.BelowFee)
    }

    private fun nextAttempt(run: Run, asset: PlannedAsset): Int = (run.lastAttempts[asset.wallet.tokenQueryId] ?: 0) + 1

    private suspend fun record(run: Run, asset: PlannedAsset, number: Int, outcome: AssetState.NotSent): SendOutcome {
        recordAttempt(run, asset, number, outcome)
        return outcome
    }

    private suspend fun recordAttempt(
        run: Run,
        asset: PlannedAsset,
        number: Int,
        state: AssetState,
        quote: Quote.Ready? = null,
    ): EmergencyTransferAttempt {
        val (column, reason) = EmergencyTransferMapper.attemptColumns(state)
        val attempt = EmergencyTransferAttempt(
            id = attemptId(run.transferId, asset.wallet.tokenQueryId, number),
            transferId = run.transferId,
            tokenQueryId = asset.wallet.tokenQueryId,
            attempt = number,
            txHashes = emptyList(),
            amount = quote?.amount,
            fee = quote?.fee,
            feeTokenQueryId = quote?.feeToken?.tokenQuery?.id,
            feeFiat = quote?.let { planner.feeFiat(it) },
            state = column,
            reason = reason,
            startedAt = nowMs(),
        )
        storage.insertAttempt(run.plan.destination.id, attempt)
        setState(asset, state)
        quote?.let { setAmount(attempt.tokenQueryId, it.amount) }
        return attempt
    }

    /** [signedHash] keeps a hash recorded before broadcast when the outcome itself carries none. */
    private suspend fun update(
        run: Run,
        attempt: EmergencyTransferAttempt,
        quote: Quote.Ready,
        outcome: SendOutcome,
        signedHash: String?,
    ) {
        val (column, reason) = EmergencyTransferMapper.attemptColumns(outcome)
        val (hashes, totals) = when (outcome) {
            is AssetState.Sent -> outcome.txHashes to outcome.totals
            is AssetState.Unacknowledged -> outcome.txHashes.ifEmpty { listOfNotNull(signedHash) } to outcome.totals
            is AssetState.NotSent -> emptyList<String>() to null
        }
        val updated = attempt.copy(txHashes = hashes, state = column, reason = reason)
        storage.updateAttempt(run.plan.destination.id, totals?.let { updated.withTotals(quote, it) } ?: updated)
        _state.update { it.copy(assets = it.assets + (attempt.tokenQueryId to outcome)) }
        totals?.let { setAmount(attempt.tokenQueryId, it.amount) }
    }

    private fun EmergencyTransferAttempt.withTotals(quote: Quote.Ready, totals: SendTotals) = copy(
        amount = totals.amount,
        fee = totals.fee,
        feeFiat = planner.feeFiat(quote.copy(fee = totals.fee)),
    )

    private fun setState(asset: PlannedAsset, state: AssetState) {
        _state.update { it.copy(assets = it.assets + (asset.wallet.tokenQueryId to state)) }
    }

    // A storage failure must not crash the app mid-run: unsent assets end interrupted, an open send unacknowledged.
    private fun stopAfterFailure(error: Throwable) {
        logger.w { "Transfer stopped by ${error::class.simpleName}" }
        _state.update { state -> state.copy(assets = state.assets.mapValues { (_, asset) -> asset.afterFailure() }) }
    }

    private fun AssetState.afterFailure(): AssetState = when (this) {
        is AssetState.Planned -> INTERRUPTED
        AssetState.Sending -> AssetState.Unacknowledged(emptyList())
        else -> this
    }

    private fun setAmount(tokenQueryId: String, amount: BigDecimal) {
        _state.update { it.copy(amounts = it.amounts + (tokenQueryId to amount)) }
    }

    private suspend fun normalizeUnfinished() {
        val now = nowMs()
        storage.unfinishedTransfers().forEach { record ->
            val destinationId = record.transfer.accountId
            val normalization = record.normalization(now)
            normalization.updated.forEach { storage.updateAttempt(destinationId, it) }
            normalization.inserted.forEach { storage.insertAttempt(destinationId, it) }
            storage.setEngineFinished(destinationId, record.transfer.id, finished = true)
        }
    }

    private fun PlannedAsset.toEntity(run: Run) = toEntity(run.transferId, run.startedAt)

    // A locked part is stored with the plan: a restart during the send must not lose it.
    private fun PlannedAsset.toEntity(transferId: String, runStartedAt: Long) = EmergencyTransferAsset(
        transferId = transferId,
        tokenQueryId = wallet.tokenQueryId,
        destinationAddress = destinationAddress,
        sourceAddress = sourceAddress,
        skipReason = when (state) {
            is AssetState.Skipped -> EmergencyTransferMapper.skipColumn(state)
            else -> lockedReason.name.takeIf { holdsPart }
        },
        destinationTokenQueryId = destinationTokenQueryId,
        plannedAt = runStartedAt.takeIf { state is AssetState.Planned },
    )

    private fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

    private companion object {
        /** The engine's own outcome: the accounts stopped allowing sends. */
        val INTERRUPTED = AssetState.NotSent(SkipReason.Interrupted)
    }
}

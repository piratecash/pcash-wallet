package cash.p.terminal.modules.emergencytransfer.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.modules.emergencytransfer.AssetState
import cash.p.terminal.modules.emergencytransfer.EmergencyDestinationFilter
import cash.p.terminal.modules.emergencytransfer.EmergencyDestinationPreparer
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferEngine
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferPlan
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferPlanner
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferState
import cash.p.terminal.modules.emergencytransfer.FeeLevel
import cash.p.terminal.modules.emergencytransfer.PlanProgress
import cash.p.terminal.modules.emergencytransfer.PlannedAsset
import cash.p.terminal.modules.emergencytransfer.busyWait
import cash.p.terminal.modules.premium.premiumCoin
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.tokenQueryId
import io.horizontalsystems.core.entities.Currency
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

/** One instance serves the flow from the destination step to the progress step. */
class EmergencyTransferViewModel(
    private val input: EmergencyTransferInput,
    private val accountManager: IAccountManager,
    private val destinationFilter: EmergencyDestinationFilter,
    private val preparer: EmergencyDestinationPreparer,
    private val planner: EmergencyTransferPlanner,
    private val engine: EmergencyTransferEngine,
    private val itemFactory: EmergencyTransferItemFactory,
) : ViewModel() {
    // Gone by the time a stored retry input reaches the flow: the flow closes.
    private val source: Account? = accountManager.account(input.sourceAccountId)

    // One in-memory account for the whole flow: going back and forth must not change its words or name.
    private var newAccount: Account? = null
    private var plan: EmergencyTransferPlan? = null
    // Each wallet's last quote: a re-plan for the same fee level and destination shows it until the new one comes.
    private var earlierQuotes: Map<Wallet, PlannedAsset> = emptyMap()
    // Wallets asked and those with a quote of their own, and those whose balance, sync state or fee coin moved
    // since the round began.
    private var asked: Set<Wallet> = emptySet()
    private var answered: Set<Wallet> = emptySet()
    private var changed: Set<Wallet> = emptySet()
    private var planJob: Job? = null
    private var transferId: String? = null

    var uiState by mutableStateOf(initialState())
        private set

    init {
        if (source == null) {
            uiState = uiState.copy(closed = true)
        } else {
            viewModelScope.launch { engine.state.collect(::onEngineState) }
            if (input.retry != null) loadPlan() else loadDestinations(source)
        }
    }

    /** [id] null is the new wallet. */
    fun selectDestination(id: String?) {
        uiState = uiState.copy(
            selectedDestinationId = id,
            termsRequired = id?.let(accountManager::account)?.hasAnyBackup != true,
            checkedTerms = emptySet(),
        )
    }

    fun toggleTerm(index: Int) {
        val checked = uiState.checkedTerms
        uiState = uiState.copy(checkedTerms = if (index in checked) checked - index else checked + index)
    }

    fun setHighFee(enabled: Boolean) {
        uiState = uiState.copy(highFee = enabled)
        loadPlan()
    }

    /** Quotes every funded wallet of the source against the chosen destination, again whenever a balance moves. */
    @OptIn(FlowPreview::class)
    fun loadPlan() {
        val source = source ?: return
        planJob?.cancel()
        plan = null
        earlierQuotes = emptyMap()
        asked = emptySet()
        answered = emptySet()
        changed = emptySet()
        uiState = uiState.copy(
            planning = true,
            quoting = emptyList(),
            planned = emptyList(),
            skipped = emptyList(),
            fee = FeeSummary(),
            destinationUnavailable = false,
        )
        planJob = viewModelScope.launch {
            // Switching the active wallet would stop a transfer that is still sending from another one.
            engine.state.first { !it.running }
            engine.activateSource(source)
            val destination = destination(source)
            if (destination == null) {
                uiState = uiState.copy(
                    planning = false,
                    planned = emptyList(),
                    skipped = emptyList(),
                    destinationUnavailable = true,
                )
                return@launch
            }
            launch {
                planner.syncProgress(source).conflate().collect {
                    refreshSkipped()
                    delay(SYNC_REFRESH)
                }
            }
            // A wallet that finishes syncing after the first quote must still reach the plan before the start.
            planner.changes(source).onEach { changed += it }
                .debounce(REPLAN_DELAY)
                .map { }
                .onStart { emit(Unit) }
                .collectLatest { planUntilNotBusy(source, destination) }
        }
    }

    /** A retry with nothing left to send still settles what its record keeps open. */
    fun finishEmpty() {
        plan?.takeIf { uiState.planned.isEmpty() }?.let(engine::reconcile)
    }

    /** False when nothing was started: no plan yet, already started, or another transfer is running. */
    fun start(): Boolean {
        val plan = plan
        if (plan == null || !uiState.canStart) return false
        planJob?.cancel()
        engine.start(plan)
        transferId = engine.state.value.transferId
        uiState = uiState.copy(started = true, preparationFailed = false)
        onEngineState(engine.state.value)
        return true
    }

    // A busy wallet is freed when its earlier message expires, and no balance event tells when that is.
    private suspend fun planUntilNotBusy(source: Account, destination: Account) {
        var wait = plan(source, destination).busyWait()
        while (wait != null) {
            delay(wait)
            wait = plan(source, destination).busyWait()
        }
    }

    private suspend fun plan(source: Account, destination: Account): List<PlannedAsset> {
        val feeLevel = if (uiState.highFee) FeeLevel.High else FeeLevel.Normal
        val isNew = isNewDestination()
        var assets = emptyList<PlannedAsset>()
        val stored = input.retry?.storedAssets.orEmpty()
        val stillAsked = asked - answered - changed
        answered -= changed
        changed = emptySet()
        val progresses = planner.plan(source, destination, feeLevel, stored, isNew, earlierQuotes, answered, stillAsked)
        progresses.collect { progress ->
            assets = progress.assets
            asked = assets.map { it.wallet }.toSet()
            answered = progress.answered
            earlierQuotes = assets.filter { it.wallet !in progress.quoting }.associateBy { it.wallet }
            plan = EmergencyTransferPlan(source, destination, isNew, feeLevel, assets, input.retry?.transferId)
            show(progress, destination)
        }
        return assets
    }

    /** Leaving the confirm step: nothing keeps asking the networks for fees nobody looks at. */
    fun stopPlanning() {
        planJob?.cancel()
    }

    private fun show(progress: PlanProgress, destination: Account) {
        val assets = progress.assets
        val answered = assets.filter { it.wallet !in progress.quoting }
        uiState = uiState.copy(
            planning = !progress.complete,
            destinationName = destination.name,
            quoting = itemFactory.quoting(progress),
            planned = itemFactory.planned(assets),
            skipped = itemFactory.skipped(answered),
            fee = itemFactory.fee(assets),
            premiumCoins = assets.filter { it.state is AssetState.Planned && it.wallet.token.premiumCoin() != null }
                .map { it.wallet.token.coin.code }
                .distinct(),
        )
    }

    private fun refreshSkipped() {
        val plan = plan ?: return
        uiState = uiState.copy(skipped = itemFactory.withSyncProgress(uiState.skipped, plan.assets))
    }

    private fun onEngineState(state: EmergencyTransferState) {
        val ours = transferId != null && state.transferId == transferId
        val plan = plan
        val finished = ours && !state.running
        // Nothing was sent or recorded: the confirm step shows the failure and can start again.
        val failed = finished && state.preparationFailed
        uiState = uiState.copy(
            engineBusy = state.running && !ours,
            progress = if (ours && plan != null) progressItems(plan, state) else uiState.progress,
            sending = ours && state.running,
            started = uiState.started && !failed,
            preparationFailed = uiState.preparationFailed || failed,
            report = if (finished && plan != null && !failed) {
                EmergencyReportInput(plan.destination.id, checkNotNull(transferId), uiState.stepsTotal)
            } else {
                null
            },
        )
    }

    private fun progressItems(plan: EmergencyTransferPlan, state: EmergencyTransferState) =
        plan.assets.mapNotNull { asset ->
            val planned = asset.state as? AssetState.Planned ?: return@mapNotNull null
            val id = asset.wallet.tokenQueryId
            itemFactory.item(asset.wallet.token, state.amounts[id] ?: planned.amount, state.assets[id].progressStatus())
        }

    private fun loadDestinations(source: Account) {
        viewModelScope.launch {
            val items = destinationFilter.destinations(source).map {
                DestinationItem(it.id, it.name, it.type.detailedDescription)
            }
            uiState = uiState.copy(destinations = items)
        }
    }

    private fun isNewDestination() = input.retry == null && uiState.selectedDestinationId == null

    // An existing wallet only while the picker would still offer it: a retry's levels may have changed since.
    private suspend fun destination(source: Account): Account? = if (isNewDestination()) {
        newAccount ?: preparer.newAccount(source)?.also { newAccount = it }
    } else {
        uiState.selectedDestinationId?.let { id -> destinationFilter.destinations(source).find { it.id == id } }
    }

    private fun initialState(): EmergencyTransferUiState {
        val retry = input.retry
        return EmergencyTransferUiState(
            sourceName = source?.name.orEmpty(),
            destinations = emptyList(),
            selectedDestinationId = retry?.destinationAccountId,
            termsRequired = retry == null,
            highFee = retry?.feeLevel == FeeLevel.High,
            currency = itemFactory.currency,
        )
    }
}

private fun AssetState?.progressStatus(): AssetStatus = when (this) {
    AssetState.Sending -> AssetStatus.Sending
    is AssetState.Sent, AssetState.Confirmed -> AssetStatus.Sent
    is AssetState.Unacknowledged -> AssetStatus.Unacknowledged
    is AssetState.NotSent, is AssetState.Skipped, AssetState.NotConfirmed, AssetState.Replaced -> AssetStatus.NotSent
    is AssetState.Planned, null -> AssetStatus.Pending
}

data class EmergencyTransferUiState(
    val sourceName: String,
    val destinations: List<DestinationItem>,
    val selectedDestinationId: String?,
    val termsRequired: Boolean,
    val currency: Currency,
    val checkedTerms: Set<Int> = emptySet(),
    val highFee: Boolean = false,
    val planning: Boolean = false,
    val destinationName: String = "",
    /** Wallets whose network has not answered yet: they do not hold the start back. */
    val quoting: List<TransferAssetItem> = emptyList(),
    val planned: List<TransferAssetItem> = emptyList(),
    val skipped: List<TransferAssetItem> = emptyList(),
    val fee: FeeSummary = FeeSummary(),
    val premiumCoins: List<String> = emptyList(),
    val engineBusy: Boolean = false,
    val started: Boolean = false,
    val sending: Boolean = false,
    val progress: List<TransferAssetItem> = emptyList(),
    /** Set once the engine has processed every asset of this flow's transfer. */
    val report: EmergencyReportInput? = null,
    val preparationFailed: Boolean = false,
    /** The chosen wallet can no longer receive from the source: nothing is planned. */
    val destinationUnavailable: Boolean = false,
    /** The source account is gone: the flow has nothing to show. */
    val closed: Boolean = false,
) {
    val stepsTotal: Int = if (termsRequired) STEPS_WITH_TERMS else STEPS_WITH_TERMS - 1
    val termsAccepted: Boolean = checkedTerms.size == TERMS_COUNT
    val canStart: Boolean = planned.isNotEmpty() && !started && !engineBusy

    /** Nothing to send yet: the first quotes have not come back. */
    val waitingForQuotes: Boolean = planning && planned.isEmpty()

    companion object {
        const val TERMS_COUNT = 7
        private const val STEPS_WITH_TERMS = 5
    }
}

private val REPLAN_DELAY = 2.seconds
private val SYNC_REFRESH = 1.seconds

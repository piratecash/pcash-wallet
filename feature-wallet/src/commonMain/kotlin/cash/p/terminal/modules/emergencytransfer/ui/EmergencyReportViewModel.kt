package cash.p.terminal.modules.emergencytransfer.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.EmergencyTransferWithDetails
import cash.p.terminal.modules.emergencytransfer.AssetState
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferEngine
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferMapper
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferStorage
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferTracker
import cash.p.terminal.modules.emergencytransfer.FeeLevel
import cash.p.terminal.modules.emergencytransfer.SkipReason
import cash.p.terminal.modules.emergencytransfer.manualAction
import cash.p.terminal.modules.emergencytransfer.canTransferRest
import cash.p.terminal.modules.emergencytransfer.destinationQueryId
import cash.p.terminal.modules.emergencytransfer.isWaiting
import cash.p.terminal.modules.emergencytransfer.latestAttempt
import cash.p.terminal.modules.transactions.TransactionItem
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.tokenQueryId
import io.horizontalsystems.core.entities.Currency
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import java.math.BigDecimal
import kotlin.time.Clock

/** The stored transfer as it is now: the tracker keeps confirming it while the report is open. */
class EmergencyReportViewModel(
    private val input: EmergencyReportInput,
    private val accountManager: IAccountManager,
    private val walletManager: IWalletManager,
    private val marketKit: MarketKitWrapper,
    private val storage: EmergencyTransferStorage,
    private val engine: EmergencyTransferEngine,
    private val itemFactory: EmergencyTransferItemFactory,
    private val tracker: EmergencyTransferTracker,
) : ViewModel() {

    private var record: EmergencyTransferWithDetails? = null

    // Opened from the source's banner: the user only looks at the report and stays in that wallet.
    private val staysOnSource =
        input.stepsTotal == null && accountManager.activeAccount?.id != input.destinationAccountId

    var uiState by mutableStateOf(EmergencyReportUiState(itemFactory.currency, input.stepsTotal))
        private set

    init {
        if (staysOnSource) engine.cancelHandOff()
        viewModelScope.launch {
            // Once everything is confirmed the record is deleted: the report keeps what it showed last.
            combine(
                storage.observeForAccount(input.destinationAccountId),
                accountManager.accountsFlow.onStart { emit(accountManager.accounts) },
            ) { records, _ -> records.find { it.transfer.id == input.transferId } }
                .collect { record -> record?.let { update(it) } }
        }
    }

    /** The destination's backup screen replaces the standard backup sheet. */
    fun openBackup() {
        viewModelScope.launch { handOff(promptBackup = false) }
    }

    fun leave() {
        viewModelScope.launch { handOffAndClose() }
    }

    fun hide() {
        viewModelScope.launch {
            val now = Clock.System.now().toEpochMilliseconds()
            storage.setDismissedAt(input.destinationAccountId, input.transferId, now)
            handOffAndClose()
        }
    }

    private suspend fun handOffAndClose() {
        handOff(promptBackup = true)
        uiState = uiState.copy(closed = true)
    }

    private suspend fun handOff(promptBackup: Boolean) {
        if (!staysOnSource) engine.handOffToDestination(input.destinationAccountId, promptBackup)
    }

    /** Looked up on tap: the history is the active account's at that moment. */
    suspend fun transaction(item: TransferAssetItem): TransactionItem? {
        val record = record ?: return null
        val id = item.token.tokenQuery.id
        // A row may carry the destination's token when the source one is gone.
        val asset = record.assets.find { it.tokenQueryId == id } ?: record.assets.find { it.destinationQueryId == id }
            ?: return null
        val found = tracker.record(record.transfer.sourceAccountId, asset, item.txHashes) ?: return null
        return TransactionItem(found, currencyValue = null, lastBlockInfo = null)
    }

    private suspend fun update(record: EmergencyTransferWithDetails) {
        this.record = record
        val source = accountManager.account(record.transfer.sourceAccountId)
        val destination = accountManager.account(record.transfer.accountId)
        val wallets = walletsOf(source)
        val tokenOf = { id: String -> wallets[id]?.token ?: TokenQuery.fromId(id)?.let(marketKit::token) }
        // A custom token disabled on the source keeps its metadata only in the destination's wallet.
        val received = walletsOf(destination)
        val canTransferRest = record.canTransferRest(accountManager.visibleAccounts?.accountIds.orEmpty())
        val rows = record.assets.mapNotNull { asset ->
            val token = tokenOf(asset.tokenQueryId) ?: received[asset.destinationQueryId]?.token
            token?.let { row(record, asset, it, wallets[asset.tokenQueryId]) }
        }
        val notSent = rows.mapNotNull { it.second }
        uiState = uiState.copy(
            loading = false,
            sourceName = source?.name.orEmpty(),
            destinationName = destination?.name.orEmpty(),
            sent = rows.flatMap { it.first }.sortedBy { it.status.reportOrder() },
            notSent = notSent,
            fee = itemFactory.feeSummary(fees(record, tokenOf)),
            manualHints = notSent.mapNotNull { item ->
                val skipped = item.status as? AssetStatus.Skipped ?: return@mapNotNull null
                val action = skipped.reason.manualAction(canTransferRest) ?: return@mapNotNull null
                ManualTransferHint(item.token, skipped.reason, skipped.detail, action)
            },
            waiting = record.isWaiting(),
            backupRequired = destination?.hasAnyBackup == false,
            retry = source?.takeIf { canTransferRest }?.let { retryInput(record) },
        )
    }

    private suspend fun walletsOf(account: Account?): Map<String, Wallet> =
        account?.let { walletManager.getWallets(it) }.orEmpty().associateBy { it.tokenQueryId }

    /** The asset under "transferred" by its attempts and under "not transferred" by its reason. */
    private fun row(
        record: EmergencyTransferWithDetails,
        asset: EmergencyTransferAsset,
        token: Token,
        wallet: Wallet?,
    ): Pair<List<TransferAssetItem>, TransferAssetItem?> {
        val latest = record.latestAttempt(asset.tokenQueryId)
        val attemptState = latest?.let(EmergencyTransferMapper::state)
        val sent = sentRows(record.attempts.filter { it.tokenQueryId == asset.tokenQueryId }, latest, token)
        // A run that skipped the asset leaves its earlier attempts behind: then the skip reason tells why.
        val failed = (attemptState as? AssetState.NotSent)?.takeIf { asset.plannedAt != null }
            ?.let { AssetStatus.Skipped(it.reason, it.detail) }
        val skipped = asset.skipReason?.let(EmergencyTransferMapper::reason)
            ?.takeIf { it.reason != SkipReason.NothingLeft }
            ?.let { AssetStatus.Skipped(it.reason, it.detail) }
        val notSent = (failed ?: skipped)?.let { itemFactory.item(token, wallet?.let(itemFactory::balance), it) }
        return sent to notSent
    }

    // Confirmed and waiting amounts add up over the attempts; a refuted or replaced one only while it is the latest.
    private fun sentRows(
        attempts: List<EmergencyTransferAttempt>,
        latest: EmergencyTransferAttempt?,
        token: Token,
    ): List<TransferAssetItem> {
        val summed = SUMMED.mapNotNull { status ->
            val group = attempts.filter { EmergencyTransferMapper.state(it).reportStatus() == status }
                .takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            itemFactory.item(token, group.mapNotNull { it.amount }.sumOrNull(), status)
                .copy(txHashes = group.sortedByDescending { it.attempt }.flatMap { it.txHashes })
        }
        val ended = latest?.let { attempt ->
            EmergencyTransferMapper.state(attempt).reportStatus()?.takeIf { it in ENDED }
                ?.let { itemFactory.item(token, attempt.amount, it).copy(txHashes = attempt.txHashes) }
        }
        return summed + listOfNotNull(ended)
    }

    // A replaced TON message never applied: only one of the messages that shared its seqno paid a fee.
    private fun fees(record: EmergencyTransferWithDetails, tokenOf: (String) -> Token?): List<FeeLine> =
        record.attempts.filter { it.state !in UNPAID }.mapNotNull { attempt ->
            val fee = attempt.fee ?: return@mapNotNull null
            val token = attempt.feeTokenQueryId?.let(tokenOf) ?: return@mapNotNull null
            FeeLine(token, fee, attempt.feeFiat)
        }

    private fun retryInput(record: EmergencyTransferWithDetails) = EmergencyTransferInput(
        sourceAccountId = record.transfer.sourceAccountId,
        retry = EmergencyTransferRetry(
            transferId = record.transfer.id,
            destinationAccountId = record.transfer.accountId,
            storedAssets = record.assets.associateBy { it.tokenQueryId },
            feeLevel = FeeLevel.entries.find { it.name == record.transfer.feeLevel } ?: FeeLevel.Normal,
        ),
    )
}

private fun List<BigDecimal>.sumOrNull(): BigDecimal? = takeIf { it.isNotEmpty() }?.reduce(BigDecimal::add)

private val SUMMED = listOf(AssetStatus.Confirmed, AssetStatus.Waiting, AssetStatus.Unacknowledged, AssetStatus.Sending)
private val ENDED = setOf(AssetStatus.NotConfirmed, AssetStatus.Replaced)
private val UNPAID = setOf(EmergencyTransferMapper.NOT_SENT, EmergencyTransferMapper.REPLACED)

/** Rows that need a look come first, confirmed ones last. */
private fun AssetStatus.reportOrder(): Int = when (this) {
    AssetStatus.NotConfirmed, AssetStatus.Replaced -> 0
    AssetStatus.Confirmed -> 2
    else -> 1
}

private fun AssetState.reportStatus(): AssetStatus? = when (this) {
    AssetState.Sending -> AssetStatus.Sending
    is AssetState.Sent -> AssetStatus.Waiting
    is AssetState.Unacknowledged -> AssetStatus.Unacknowledged
    AssetState.Confirmed -> AssetStatus.Confirmed
    AssetState.NotConfirmed -> AssetStatus.NotConfirmed
    AssetState.Replaced -> AssetStatus.Replaced
    is AssetState.NotSent, is AssetState.Planned, is AssetState.Skipped -> null
}

data class EmergencyReportUiState(
    val currency: Currency,
    val stepsTotal: Int?,
    val loading: Boolean = true,
    val sourceName: String = "",
    val destinationName: String = "",
    val sent: List<TransferAssetItem> = emptyList(),
    val notSent: List<TransferAssetItem> = emptyList(),
    val fee: FeeSummary = FeeSummary(),
    val manualHints: List<ManualTransferHint> = emptyList(),
    /** Something was handed to the network and is not confirmed yet: the source must stay. */
    val waiting: Boolean = false,
    val backupRequired: Boolean = false,
    /** Opens the flow for what is left; null when "transfer the rest" cannot help. */
    val retry: EmergencyTransferInput? = null,
    val closed: Boolean = false,
)

package cash.p.terminal.modules.transactionInfo

import co.touchlab.kermit.Logger
import org.jetbrains.compose.resources.StringResource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.RebroadcastOutcome
import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.managers.AddressLabelManager
import cash.p.terminal.core.managers.BeamSendCoordinator.Reason
import cash.p.terminal.core.managers.BeamSendCoordinator.SendException
import cash.p.terminal.core.managers.PendingTransactionRepository
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.entities.transactionrecords.PendingTransactionRecord
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.transactions.addressMetadataChangesFlow
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.transaction.TransactionSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.beam_cancel_too_late
import cash.p.terminal.resources.beam_send_not_ready
import cash.p.terminal.resources.beam_wallet_operation_failed

class TransactionInfoViewModel(
    private val service: TransactionInfoService,
    private val factory: TransactionInfoViewItemFactory,
    private val contactsRepository: ContactsRepository,
    private val balanceHiddenManager: IBalanceHiddenManager,
    private val pendingTransactionRepository: PendingTransactionRepository,
    private val poisonAddressManager: PoisonAddressManager,
    private val addressLabelManager: AddressLabelManager,
    private val offlineOperationGate: OfflineOperationGate,
    private val transactionSettings: TransactionSettingsStorage,
    private val wallet: Wallet? = null,
) : ViewModel() {

    private val logger = Logger.withTag("TransactionInfoViewModel")

    val smartMiddleEnabled: StateFlow<Boolean> = transactionSettings.smartMiddleEnabledFlow

    val balanceHidden: Boolean
        get() = balanceHiddenManager.isTransactionInfoHidden(service.transactionRecord.uid, service.walletUid)

    val source: TransactionSource by service::source
    val transactionRecord by service::transactionRecord

    var viewItems by mutableStateOf<List<List<TransactionInfoViewItem>>>(listOf())
        private set

    /** String resource of the last cancel outcome worth showing; null while there is nothing to show. */
    var beamCancelMessage by mutableStateOf<StringResource?>(null)
        private set

    private val _rescanning = MutableStateFlow(false)
    val rescanning: StateFlow<Boolean> = _rescanning.asStateFlow()

    /** Outcome of the last rescan; null while there is nothing to show. */
    var rescanResult by mutableStateOf<TransactionRescanResult?>(null)
        private set

    var rebroadcastInProgress by mutableStateOf(false)
        private set

    /** Result of the last resend press on this screen; null until the first one. */
    var lastRebroadcastOutcome by mutableStateOf<RebroadcastOutcome?>(null)
        private set

    var lastRebroadcastAt by mutableStateOf<Instant?>(null)
        private set

    var detailsLoading by mutableStateOf(false)
        private set

    /** One-shot: the details could not be loaded. */
    var detailsFailed by mutableStateOf(false)
        private set

    val detailsServer: String by service::detailsServer

    /** One-shot message to show; null while there is nothing to show. */
    var deliveryMessage by mutableStateOf<TransactionDeliveryMessage?>(null)
        private set

    private var deliveryPollingJob: Job? = null

    init {
        viewModelScope.launch {
            combine(
                service.transactionInfoItemFlow,
                addressMetadataChangesFlow(
                    contactsFlow = contactsRepository.contactsFlow,
                    poisonAddressesChangedFlow = poisonAddressManager.poisonDbChangedFlow,
                    labelsChangedFlow = addressLabelManager.labelsChangedFlow,
                ),
                rescanning,
                // Rebuilds the resend row's Offline Mode availability.
                wallet?.let(offlineOperationGate::blockedFlow) ?: flowOf(false),
            ) { transactionInfoItem, _, rescanning, _ ->
                val updatedItem = transactionInfoItem.copy(
                    poisonStatus = service.computePoisonStatus(transactionInfoItem.record),
                    rescanState = transactionInfoItem.rescanState
                        ?.let { if (rescanning) TransactionRescanState.Running else it },
                )
                factory.getViewItemSections(updatedItem)
            }.collect { items ->
                viewItems = items
            }
        }

        viewModelScope.launch {
            service.start()
        }
    }

    val isPending: Boolean
        get() = transactionRecord is PendingTransactionRecord

    val canSendOffline: Boolean
        get() = viewItems.any { section -> section.any { it is TransactionInfoViewItem.OfflineSend } }

    fun cancelBeamTransaction(transactionHash: String) {
        viewModelScope.launch {
            beamCancelMessage = try {
                if (service.cancelBeam(transactionHash)) null else Res.string.beam_cancel_too_late
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                beamCancelErrorMessage(error)
            }
        }
    }

    fun onBeamCancelMessageShown() {
        beamCancelMessage = null
    }

    fun rescan() {
        if (!_rescanning.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            rescanResult = service.rescan()
            _rescanning.value = false
            // The rescan may have changed the date or the coins; a slow price server must not hold its result.
            if (rescanResult != TransactionRescanResult.Failed) service.fetchRates()
        }
    }

    fun onRescanResultShown() {
        rescanResult = null
    }

    fun deletePendingTransaction() {
        if (!isPending) return
        viewModelScope.launch {
            pendingTransactionRepository.deleteById(transactionRecord.uid)
        }
    }

    fun rebroadcast() {
        val wallet = wallet ?: return
        // Offline Mode is handled by the tap's recovery sheet; a blocked call is a silent no-op.
        if (rebroadcastInProgress || offlineOperationGate.isBlocked(wallet)) return
        rebroadcastInProgress = true
        viewModelScope.launch {
            val outcome = try {
                service.rebroadcast()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                RebroadcastOutcome.Failed(error)
            }
            lastRebroadcastOutcome = outcome
            lastRebroadcastAt = Clock.System.now()
            deliveryMessage = TransactionDeliveryMessage.Rebroadcast(outcome)
            rebroadcastInProgress = false
        }
    }

    fun loadDetailsPublicly(server: String) {
        val wallet = wallet ?: return
        // Offline Mode is handled by the tap's recovery sheet; a blocked call is a silent no-op.
        if (detailsLoading || offlineOperationGate.isBlocked(wallet)) return
        detailsLoading = true
        viewModelScope.launch {
            try {
                service.fetchDetailsPublicly(server)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // The message is the server's and may name the transaction.
                logger.w { "Failed to load transaction details: ${error::class.simpleName}" }
                detailsFailed = true
            }
            detailsLoading = false
        }
    }

    fun onDetailsFailedShown() {
        detailsFailed = false
    }

    fun onDeliveryMessageShown() {
        deliveryMessage = null
    }

    /** Peer counts and the stage change without any record signal, so poll while the sheet is open. */
    fun onDeliverySheetShown() {
        deliveryPollingJob?.cancel()
        deliveryPollingJob = viewModelScope.launch {
            while (true) {
                service.refreshDelivery()
                delay(DELIVERY_REFRESH_INTERVAL)
            }
        }
    }

    fun onDeliverySheetHidden() {
        deliveryPollingJob?.cancel()
        deliveryPollingJob = null
    }

    fun getRawTransaction(): String? {
        val rawTransaction = service.getRawTransaction()
        if (rawTransaction == null) {
            deliveryMessage = TransactionDeliveryMessage.RawTransactionUnavailable
            viewModelScope.launch { service.refreshDelivery() }
        }
        return rawTransaction
    }

    fun toggleBalanceVisibility() {
        balanceHiddenManager.toggleTransactionInfoHidden(service.transactionRecord.uid)
    }
}

sealed interface TransactionDeliveryMessage {
    data class Rebroadcast(val outcome: RebroadcastOutcome) : TransactionDeliveryMessage

    /** The stored transaction is gone (e.g. expired), so there is nothing to copy. */
    data object RawTransactionUnavailable : TransactionDeliveryMessage
}

private val DELIVERY_REFRESH_INTERVAL = 2.seconds

/** The critical-operation gate reports an unusable BEAM network as [IllegalStateException]. */
private fun beamCancelErrorMessage(error: Exception): StringResource =
    if (error is IllegalStateException || (error as? SendException)?.reason == Reason.NotReady) {
        Res.string.beam_send_not_ready
    } else {
        Res.string.beam_wallet_operation_failed
    }

package cash.p.terminal.modules.transactionInfo

import org.jetbrains.compose.resources.StringResource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.managers.AddressLabelManager
import cash.p.terminal.core.managers.BeamSendCoordinator.Reason
import cash.p.terminal.core.managers.BeamSendCoordinator.SendException
import cash.p.terminal.core.managers.PendingTransactionRepository
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.entities.transactionrecords.PendingTransactionRecord
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.transactions.addressMetadataChangesFlow
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.transaction.TransactionSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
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
) : ViewModel() {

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
            ) { transactionInfoItem, _, rescanning ->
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

    fun getRawTransaction(): String? = service.getRawTransaction()

    fun toggleBalanceVisibility() {
        balanceHiddenManager.toggleTransactionInfoHidden(service.transactionRecord.uid)
    }
}

/** The critical-operation gate reports an unusable BEAM network as [IllegalStateException]. */
private fun beamCancelErrorMessage(error: Exception): StringResource =
    if (error is IllegalStateException || (error as? SendException)?.reason == Reason.NotReady) {
        Res.string.beam_send_not_ready
    } else {
        Res.string.beam_wallet_operation_failed
    }

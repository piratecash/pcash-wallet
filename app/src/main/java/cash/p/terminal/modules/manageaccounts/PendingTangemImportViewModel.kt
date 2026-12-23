package cash.p.terminal.modules.manageaccounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.tangem.domain.usecase.IClearPendingTangemImportUseCase
import cash.p.terminal.tangem.domain.usecase.INfcStatusProvider
import cash.p.terminal.tangem.domain.usecase.IPendingTangemImportStore
import cash.p.terminal.tangem.domain.usecase.PendingTangemImport
import cash.p.terminal.tangem.domain.usecase.TangemImportStage
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.isEligibleForTangemImport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PendingTangemImportBannerState(
    val accountId: String,
    val accountName: String,
    val stage: TangemImportStage,
)

class PendingTangemImportViewModel(
    private val accountManager: IAccountManager,
    private val nfcStatusProvider: INfcStatusProvider,
    private val pendingStore: IPendingTangemImportStore,
    private val clearPendingTangemImportUseCase: IClearPendingTangemImportUseCase,
) : ViewModel() {

    private val dismissedKeys = MutableStateFlow<Set<Pair<String, TangemImportStage>>>(emptySet())

    val uiState: StateFlow<PendingTangemImportBannerState?> = combine(
        accountManager.accountsFlow
            .map { Unit }
            .onStart { emit(Unit) }
            .onEach { pendingStore.refresh() },
        pendingStore.pendingMapFlow,
        dismissedKeys,
    ) { _, pendingMap, dismissed ->
        resolveCandidate(accountManager.accounts, pendingMap, dismissed)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = null,
    )

    fun onDismiss(accountId: String, stage: TangemImportStage) {
        dismissedKeys.update { it + (accountId to stage) }
    }

    fun onCancelTransfer(accountId: String) {
        viewModelScope.launch {
            clearPendingTangemImportUseCase.clear(accountId)
        }
    }

    private fun resolveCandidate(
        visibleAccounts: List<Account>,
        pendingMap: Map<String, PendingTangemImport>,
        dismissed: Set<Pair<String, TangemImportStage>>,
    ): PendingTangemImportBannerState? {
        if (!nfcStatusProvider.hasNfcHardware()) return null
        return visibleAccounts.firstNotNullOfOrNull { account ->
            val pending = pendingMap[account.id] ?: return@firstNotNullOfOrNull null
            val eligible = account.isEligibleForTangemImport() && account.hasAnyBackup
            if (!eligible || (account.id to pending.stage) in dismissed) {
                return@firstNotNullOfOrNull null
            }
            PendingTangemImportBannerState(
                accountId = account.id,
                accountName = account.name,
                stage = pending.stage,
            )
        }
    }
}

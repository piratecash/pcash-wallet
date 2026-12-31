package cash.p.terminal.modules.resettofactorysettings

import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.tangem.domain.TangemConfig
import cash.p.terminal.tangem.domain.usecase.ResetToFactorySettingsUseCase
import cash.p.terminal.tangem.ui.HardwareWalletError
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.AccountDeletionPreflight
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.modules.manageaccount.AccountDeletionState
import com.tangem.common.core.TangemError
import com.tangem.common.core.TangemSdkError
import com.tangem.common.doOnFailure
import com.tangem.common.doOnSuccess
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

internal class ResetToFactorySettingsViewModel(
    private val resetToFactorySettingsUseCase: ResetToFactorySettingsUseCase,
    private val accountManager: IAccountManager,
    private val deletionPreflight: AccountDeletionPreflight,
    hardwareCardVerificationManager: HardwareCardVerificationManager,
) : ViewModel() {

    val deletionState = AccountDeletionState()
    val isAppLockedFlow = hardwareCardVerificationManager.isAppLockedFlow

    private val _uiState =
        mutableStateOf(ResetToFactorySettingsViewUIState())
    val uiState: State<ResetToFactorySettingsViewUIState> get() = _uiState

    private val _errorEvents = Channel<HardwareWalletError>(capacity = 1)
    val errorEvents = _errorEvents.receiveAsFlow()

    var closeScreen by mutableStateOf(false)
        private set

    var account: Account? = null
        set(value) {
            field = value

            val accountType = (value?.type as AccountType.HardwareCard)
            _uiState.value = uiState.value.copy(
                primaryCardId = accountType.cardId,
                backupCards = accountType.backupCardsCount
            )
        }

    // To match backup cards for reset
    private var firstWalletPublicKey: ByteArray? = null

    private var resetJob: Job? = null

    fun resetCards() {
        // The sheet can deliver its click after the lock; the SDK window would cover the lock screen.
        if (isAppLockedFlow.value || resetJob?.isActive == true) return
        onDialogDismissed()
        resetJob = viewModelScope.launch {
            val accountId = account?.id ?: return@launch
            if (!deletionState.run { deletionPreflight.ensureCanDelete(listOf(accountId)) }) return@launch
            when {
                !uiState.value.primaryCardWasReset -> resetPrimaryCard()
                uiState.value.hasBackupCardsLeft -> resetBackupCard()
                else -> onCardReset()
            }
        }
    }

    fun onResetInterrupted() {
        _uiState.value = uiState.value.copy(dialog = ResetCardsDialog.InterruptedReset)
    }

    fun onDialogDismissed() {
        _uiState.value = uiState.value.copy(dialog = null)
    }

    private suspend fun resetPrimaryCard() {
        resetToFactorySettingsUseCase.resetPrimaryCard(uiState.value.primaryCardId, false)
            .doOnSuccess { (walletPublicKey, success) ->
                firstWalletPublicKey = walletPublicKey
                if (success) {
                    _uiState.value = uiState.value.copy(
                        primaryCardWasReset = true,
                        currentBackupCard = 1
                    )
                    onCardReset()
                }
            }.doOnFailure {
                handleTangemError(it)
            }
    }

    private suspend fun resetBackupCard() {
        val firstWalletPublicKey = firstWalletPublicKey
        if (firstWalletPublicKey == null) {
            _errorEvents.trySend(HardwareWalletError.UnknownError)
            return
        }
        resetToFactorySettingsUseCase.resetBackupCard(
            cardNumber = uiState.value.currentBackupCard,
            firstWalletPublicKey = firstWalletPublicKey
        ).doOnSuccess { (_, success) ->
            if (success) {
                _uiState.value = uiState.value.copy(
                    currentBackupCard = uiState.value.currentBackupCard + 1
                )
                onCardReset()
            }
        }.doOnFailure {
            onResetInterrupted()
        }
    }

    private suspend fun onCardReset() {
        delay(TangemConfig.SCAN_DELAY)
        _uiState.value = if (uiState.value.hasBackupCardsLeft) {
            uiState.value.copy(dialog = ResetCardsDialog.ContinueReset)
        } else {
            uiState.value.copy(success = true, dialog = null)
        }
    }

    fun deleteAccount() = viewModelScope.launch {
        val accountId = account?.id ?: return@launch
        closeScreen = deletionState.run { accountManager.delete(accountId) }
    }

    private fun handleTangemError(error: TangemError) {
        if(error !is TangemSdkError.UserCancelled) {
            _errorEvents.trySend(HardwareWalletError.UnknownError)
        }
    }
}

internal data class ResetToFactorySettingsViewUIState(
    val primaryCardWasReset: Boolean = false,
    val primaryCardId: String? = null,
    val currentBackupCard: Int = 0,
    val backupCards: Int = 0,
    val success: Boolean = false,
    val dialog: ResetCardsDialog? = null
) {
    val hasBackupCardsLeft: Boolean
        get() = currentBackupCard <= backupCards
}

internal enum class ResetCardsDialog {
    ContinueReset,
    InterruptedReset
}

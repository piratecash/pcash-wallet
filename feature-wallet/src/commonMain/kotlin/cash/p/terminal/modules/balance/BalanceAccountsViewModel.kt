package cash.p.terminal.modules.balance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.wallet.hardware.HardwareCardVerificationResult
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import io.horizontalsystems.core.collectWith
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

class BalanceAccountsViewModel(
    private val accountManager: IAccountManager,
    private val hardwareCardVerificationManager: HardwareCardVerificationManager,
    balanceHiddenManager: IBalanceHiddenManager,
) : ViewModel() {

    var balanceScreenState by mutableStateOf<BalanceScreenState?>(null)
        private set

    var cardLockState by mutableStateOf(hardwareCardVerificationManager.activeAccountLockStateFlow.value)
        private set

    val nfcEnabledFlow: StateFlow<Boolean> = hardwareCardVerificationManager.nfcEnabledFlow
    val balanceHiddenFlow: StateFlow<Boolean> = balanceHiddenManager.balanceHiddenFlow

    var isScanningCard by mutableStateOf(false)
        private set

    private val _cardVerificationEvents = MutableSharedFlow<CardVerificationEvent>(extraBufferCapacity = 1)
    val cardVerificationEvents: SharedFlow<CardVerificationEvent> = _cardVerificationEvents.asSharedFlow()

    init {
        accountManager.activeAccountStateFlow.collectWith(viewModelScope) {
            handleAccount(it)
        }
        hardwareCardVerificationManager.activeAccountLockStateFlow.collectWith(viewModelScope) {
            cardLockState = it
        }
    }

    fun verifyActiveCard() {
        if (isScanningCard) return
        val account = accountManager.activeAccount ?: return
        isScanningCard = true
        viewModelScope.launch {
            val result = try {
                hardwareCardVerificationManager.verifyCard(account)
            } finally {
                isScanningCard = false
            }
            when (result) {
                HardwareCardVerificationResult.SUCCESS ->
                    _cardVerificationEvents.tryEmit(CardVerificationEvent.Verified)

                HardwareCardVerificationResult.CANCELLED_OR_FAILED ->
                    _cardVerificationEvents.tryEmit(CardVerificationEvent.NotScanned)

                HardwareCardVerificationResult.WRONG_CARD,
                HardwareCardVerificationResult.NFC_DISABLED,
                HardwareCardVerificationResult.ALREADY_IN_PROGRESS -> Unit
            }
        }
    }

    private fun handleAccount(activeAccountState: ActiveAccountState) {
        when (activeAccountState) {
            ActiveAccountState.NotLoaded -> {}
            is ActiveAccountState.ActiveAccount -> {
                val account = activeAccountState.account
                cardLockState = if (hardwareCardVerificationManager.isAccountLocked(account)) {
                    val sameAccount =
                        (balanceScreenState as? BalanceScreenState.HasAccount)?.accountViewItem?.id == account?.id
                    if (sameAccount && cardLockState == HardwareCardLockState.WRONG_CARD) {
                        HardwareCardLockState.WRONG_CARD
                    } else {
                        HardwareCardLockState.LOCKED
                    }
                } else {
                    HardwareCardLockState.UNLOCKED
                }
                balanceScreenState = if (account != null) {
                    BalanceScreenState.HasAccount(
                        AccountViewItem(
                            isWatchAccount = account.isWatchAccount,
                            isCoinManagerEnabled = account.type.supportsCoinManager,
                            name = account.name,
                            id = account.id,
                            type = account.type
                        )
                    )
                } else {
                    BalanceScreenState.NoAccount
                }
            }
        }
    }

    sealed interface CardVerificationEvent {
        data object Verified : CardVerificationEvent
        data object NotScanned : CardVerificationEvent
    }
}

val AccountType.supportsCoinManager: Boolean
    get() = this !is AccountType.MnemonicMonero

data class AccountViewItem(
    val isWatchAccount: Boolean,
    val isCoinManagerEnabled: Boolean,
    val name: String = "",
    val id: String,
    val type: AccountType
)

sealed class BalanceScreenState() {
    class HasAccount(val accountViewItem: AccountViewItem) : BalanceScreenState()
    object NoAccount : BalanceScreenState()
}

package cash.p.terminal.core.managers

import cash.p.terminal.core.PreferencesReloadable
import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.feature.wallet.PinStateInfo
import cash.p.terminal.wallet.entities.EncryptedString
import cash.p.terminal.wallet.managers.ITransactionHiddenManager
import cash.p.terminal.wallet.managers.TransactionDisplayLevel
import cash.p.terminal.wallet.managers.TransactionHiddenState
import io.horizontalsystems.core.BackgroundManagerState
import io.horizontalsystems.core.IBackgroundManager
import io.horizontalsystems.core.IEncryptionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class TransactionHiddenManager(
    private val localStorage: TransactionSettingsStorage,
    private val encryptionManager: IEncryptionManager,
    private val pinStateInfo: PinStateInfo,
    backgroundManager: IBackgroundManager,
) : ITransactionHiddenManager, PreferencesReloadable {
    private val _transactionHiddenFlow = MutableStateFlow(storedState())
    override val transactionHiddenFlow: StateFlow<TransactionHiddenState> =
        _transactionHiddenFlow.asStateFlow()

    override fun showAllTransactions(show: Boolean) {
        if (!transactionHiddenFlow.value.transactionHideEnabled) return
        _transactionHiddenFlow.update {
            _transactionHiddenFlow.value.copy(
                transactionHidden = !show
            )
        }
    }

    override fun setTransactionHideEnabled(enabled: Boolean) {
        localStorage.transactionHideEnabled = enabled
        _transactionHiddenFlow.update {
            _transactionHiddenFlow.value.copy(
                transactionHideEnabled = enabled,
                transactionHidden = enabled
            )
        }
    }

    /** Turning auto-hide on or off starts over: no separate code, nothing left visible. */
    fun setAutoHideEnabled(enabled: Boolean) {
        setTransactionHideEnabled(enabled)
        clearSeparatePin()
        setTransactionDisplayLevel(TransactionDisplayLevel.NOTHING)
    }

    override fun setTransactionDisplayLevel(displayLevel: TransactionDisplayLevel) {
        localStorage.transactionDisplayLevel = displayLevel
        _transactionHiddenFlow.update {
            _transactionHiddenFlow.value.copy(
                transactionDisplayLevel = displayLevel
            )
        }
    }

    override fun setSeparatePin(pin: String) {
        localStorage.transactionHideSecretPin = EncryptedString(encryptionManager.encrypt(pin))
        _transactionHiddenFlow.update {
            _transactionHiddenFlow.value.copy(
                transactionAutoHidePinExists = true
            )
        }
    }

    override fun clearSeparatePin() {
        localStorage.transactionHideSecretPin = null
        _transactionHiddenFlow.update {
            _transactionHiddenFlow.value.copy(
                transactionAutoHidePinExists = false
            )
        }
    }

    override fun reload() {
        _transactionHiddenFlow.value = storedState()
    }

    private fun storedState() = TransactionHiddenState(
        transactionHidden = localStorage.transactionHideEnabled,
        transactionHideEnabled = localStorage.transactionHideEnabled,
        transactionDisplayLevel = localStorage.transactionDisplayLevel,
        transactionAutoHidePinExists = localStorage.transactionHideSecretPin != null
    )

    override fun isPinMatches(pin: String): Boolean = localStorage.transactionHideSecretPin?.let {
        encryptionManager.decrypt(it.value) == pin
    } ?: pinStateInfo.validateCurrentLevel(pin)

    private val scope = CoroutineScope(Dispatchers.Default)

    init {
        scope.launch {
            backgroundManager.stateFlow.collect { state ->
                if (state == BackgroundManagerState.EnterBackground &&
                    transactionHiddenFlow.value.transactionHideEnabled
                ) {
                    _transactionHiddenFlow.update {
                        _transactionHiddenFlow.value.copy(
                            transactionHidden = true
                        )
                    }
                }
            }
        }
    }
}

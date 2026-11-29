package cash.p.terminal.shared.desktop.lock

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.shared.desktop.vault.ChangePasswordOutcome
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.wallet.PassphraseValidator
import cash.p.terminal.wallet.PasswordRequirement
import io.horizontalsystems.core.ICurrentDateProvider
import kotlinx.coroutines.launch
import java.util.Date

data class ChangePasswordUiState(
    /** No password yet: nothing to ask for, the form sets the first one. */
    val settingFirst: Boolean = false,
    val currentPassword: String = "",
    val newPassword: String = "",
    val confirmation: String = "",
    val unmetRequirements: List<PasswordRequirement> = PasswordRequirement.entries,
    val invalidCharacters: Boolean = false,
    val inProgress: Boolean = false,
    val outcome: ChangePasswordOutcome? = null,
    val lockedOutUntil: Date? = null,
) {
    val mismatch: Boolean get() = confirmation.isNotEmpty() && confirmation != newPassword

    val canSubmit: Boolean
        get() = (settingFirst || currentPassword.isNotEmpty()) &&
            newPassword.isNotEmpty() &&
            !invalidCharacters &&
            confirmation == newPassword &&
            !inProgress &&
            lockedOutUntil == null
}

class ChangePasswordViewModel(
    private val vault: DesktopVault,
    private val passphraseValidator: PassphraseValidator,
    private val currentDateProvider: ICurrentDateProvider,
) : ViewModel() {

    var uiState by mutableStateOf(ChangePasswordUiState(settingFirst = vault.passwordEmpty.value))
        private set

    val riskConsent = PasswordRiskConsent()

    init {
        viewModelScope.launch { showLockout() }
    }

    fun onCurrentPasswordChange(value: String) {
        uiState = uiState.copy(currentPassword = value, outcome = null)
    }

    fun onNewPasswordChange(value: String) {
        uiState = uiState.copy(
            newPassword = value,
            unmetRequirements = passphraseValidator.unmetRequirements(value),
            invalidCharacters = !passphraseValidator.containsValidCharacters(value),
            outcome = null,
        )
    }

    fun onConfirmationChange(value: String) {
        uiState = uiState.copy(confirmation = value, outcome = null)
    }

    fun onChangeClick() {
        if (!uiState.canSubmit || !riskConsent.allows(uiState.newPassword, uiState.unmetRequirements)) return
        uiState = uiState.copy(inProgress = true, outcome = null)
        viewModelScope.launch {
            // The vault takes ownership of both arrays and wipes them, whatever the outcome.
            val outcome = vault.changePassword(
                old = uiState.currentPassword.toCharArray(),
                new = uiState.newPassword.toCharArray(),
            )
            uiState = uiState.copy(inProgress = false, outcome = outcome)
            if (outcome == ChangePasswordOutcome.LOCKED_OUT) showLockout()
        }
    }

    /** The form becomes usable again by itself once the deadline passes. */
    private suspend fun showLockout() {
        val until = vault.lockedOutUntil() ?: return
        uiState = uiState.copy(lockedOutUntil = until)
        currentDateProvider.awaitWallTime { until.time }
        if (uiState.lockedOutUntil == until) uiState = uiState.copy(lockedOutUntil = null)
    }
}

package cash.p.terminal.shared.desktop.lock

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cash.p.terminal.wallet.PasswordRequirement

enum class PasswordRisk { WEAK, EMPTY }

data class PasswordRiskWarning(val risk: PasswordRisk, val accepted: Boolean = false)

/** Lets a weak or empty password through only after the user accepted the warning for it. */
class PasswordRiskConsent {
    var warning by mutableStateOf<PasswordRiskWarning?>(null)
        private set

    /** True when [password] may be used now; otherwise shows the warning, unaccepted. */
    fun allows(password: String, unmet: List<PasswordRequirement>): Boolean {
        if (warning?.accepted == true) {
            warning = null
            return true
        }
        val risk = when {
            password.isEmpty() -> PasswordRisk.EMPTY
            unmet.isNotEmpty() -> PasswordRisk.WEAK
            else -> null
        }
        warning = risk?.let(::PasswordRiskWarning)
        return risk == null
    }

    fun onAcceptedChange(accepted: Boolean) {
        warning = warning?.copy(accepted = accepted)
    }

    fun onBack() {
        warning = null
    }
}

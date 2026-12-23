package cash.p.terminal.tangem.ui.importwallet

import androidx.lifecycle.ViewModel
import cash.p.terminal.tangem.domain.usecase.TangemAccessCodeValidationError
import cash.p.terminal.tangem.domain.usecase.TangemAccessCodeValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class AccessCodeValidationError {
    TOO_SHORT,
    WHITESPACE,
    DEFAULT_CODE,
    MISMATCH,
}

internal data class TangemImportAccessCodeUiState(
    val code: String = "",
    val confirmation: String = "",
    val codeError: AccessCodeValidationError? = null,
    val confirmationError: AccessCodeValidationError? = null,
    val confirmEnabled: Boolean = false,
)

internal class TangemImportAccessCodeViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(TangemImportAccessCodeUiState())
    val uiState: StateFlow<TangemImportAccessCodeUiState> = _uiState.asStateFlow()

    fun onCodeChange(value: String) {
        updateValidation(code = value, confirmation = _uiState.value.confirmation)
    }

    fun onConfirmationChange(value: String) {
        updateValidation(code = _uiState.value.code, confirmation = value)
    }

    fun onConfirmClick(): String? {
        val state = _uiState.value
        if (!isValid(state.code, state.confirmation)) return null
        return state.code
    }

    fun reset() {
        _uiState.value = TangemImportAccessCodeUiState()
    }

    override fun onCleared() {
        reset()
        super.onCleared()
    }

    private fun updateValidation(code: String, confirmation: String) {
        val codeError = validatePrimaryCode(code)
        val confirmationError = when {
            codeError == null && confirmation.isNotEmpty() && code != confirmation -> {
                AccessCodeValidationError.MISMATCH
            }

            else -> null
        }
        _uiState.value = TangemImportAccessCodeUiState(
            code = code,
            confirmation = confirmation,
            codeError = codeError,
            confirmationError = confirmationError,
            confirmEnabled = isValid(code, confirmation),
        )
    }

    private fun validatePrimaryCode(code: String): AccessCodeValidationError? =
        when (TangemAccessCodeValidator.validate(code)) {
            null,
            TangemAccessCodeValidationError.EMPTY,
            -> null

            TangemAccessCodeValidationError.WHITESPACE -> AccessCodeValidationError.WHITESPACE
            TangemAccessCodeValidationError.TOO_SHORT -> AccessCodeValidationError.TOO_SHORT
            TangemAccessCodeValidationError.DEFAULT_CODE -> AccessCodeValidationError.DEFAULT_CODE
        }

    private fun isValid(code: String, confirmation: String): Boolean =
        TangemAccessCodeValidator.validate(code) == null && code == confirmation
}

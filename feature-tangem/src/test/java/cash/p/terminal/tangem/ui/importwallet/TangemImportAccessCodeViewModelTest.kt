package cash.p.terminal.tangem.ui.importwallet

import com.tangem.common.UserCodeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TangemImportAccessCodeViewModelTest {

    private val viewModel = TangemImportAccessCodeViewModel()

    @Test
    fun initialState_hasNoErrorsAndDisabledConfirm() {
        val state = viewModel.uiState.value

        assertEquals("", state.code)
        assertEquals("", state.confirmation)
        assertNull(state.codeError)
        assertNull(state.confirmationError)
        assertFalse(state.confirmEnabled)
        assertNull(viewModel.onConfirmClick())
    }

    @Test
    fun onCodeChange_shortCode_setsTooShortErrorAndDisablesConfirm() {
        viewModel.onCodeChange("123")
        viewModel.onConfirmationChange("123")

        val state = viewModel.uiState.value
        assertEquals(AccessCodeValidationError.TOO_SHORT, state.codeError)
        assertNull(state.confirmationError)
        assertFalse(state.confirmEnabled)
        assertNull(viewModel.onConfirmClick())
    }

    @Test
    fun onCodeChange_leadingOrTrailingWhitespace_setsWhitespaceErrorAndDisablesConfirm() {
        viewModel.onCodeChange(" 1234")
        viewModel.onConfirmationChange(" 1234")
        assertEquals(AccessCodeValidationError.WHITESPACE, viewModel.uiState.value.codeError)
        assertFalse(viewModel.uiState.value.confirmEnabled)
        assertNull(viewModel.onConfirmClick())

        viewModel.onCodeChange("1234 ")
        viewModel.onConfirmationChange("1234 ")
        assertEquals(AccessCodeValidationError.WHITESPACE, viewModel.uiState.value.codeError)
        assertFalse(viewModel.uiState.value.confirmEnabled)
        assertNull(viewModel.onConfirmClick())
    }

    @Test
    fun onCodeChange_reservedDefaultCode_setsDefaultCodeErrorAndDisablesConfirm() {
        val defaultCode = UserCodeType.AccessCode.defaultValue
        viewModel.onCodeChange(defaultCode)
        viewModel.onConfirmationChange(defaultCode)

        val state = viewModel.uiState.value
        assertEquals(AccessCodeValidationError.DEFAULT_CODE, state.codeError)
        assertFalse(state.confirmEnabled)
        assertNull(viewModel.onConfirmClick())
    }

    @Test
    fun onConfirmationChange_mismatch_setsMismatchErrorAndDisablesConfirm() {
        viewModel.onCodeChange("1234")
        viewModel.onConfirmationChange("1235")

        val state = viewModel.uiState.value
        assertNull(state.codeError)
        assertEquals(AccessCodeValidationError.MISMATCH, state.confirmationError)
        assertFalse(state.confirmEnabled)
        assertNull(viewModel.onConfirmClick())
    }

    @Test
    fun validMatchingCode_enablesConfirmAndReturnsCode() {
        viewModel.onCodeChange("my-secret-42")
        viewModel.onConfirmationChange("my-secret-42")

        val state = viewModel.uiState.value
        assertNull(state.codeError)
        assertNull(state.confirmationError)
        assertTrue(state.confirmEnabled)
        assertEquals("my-secret-42", viewModel.onConfirmClick())
    }

    @Test
    fun reset_clearsInputsErrorsAndDisablesConfirm() {
        viewModel.onCodeChange("1234")
        viewModel.onConfirmationChange("1234")
        assertTrue(viewModel.uiState.value.confirmEnabled)

        viewModel.reset()

        val state = viewModel.uiState.value
        assertEquals("", state.code)
        assertEquals("", state.confirmation)
        assertNull(state.codeError)
        assertNull(state.confirmationError)
        assertFalse(state.confirmEnabled)
    }
}

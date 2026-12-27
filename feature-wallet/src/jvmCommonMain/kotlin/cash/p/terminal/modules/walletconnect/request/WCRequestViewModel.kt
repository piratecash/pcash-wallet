package cash.p.terminal.modules.walletconnect.request

import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.userMessage
import cash.p.terminal.modules.send.signingErrorText
import cash.p.terminal.modules.sendevmtransaction.SectionViewItem
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WCVerifyAlert
import cash.p.terminal.modules.walletconnect.handling
import cash.p.terminal.strings.helpers.TranslatableString
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.ViewModelUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class WCRequestViewModel(
    private val request: WCRequest,
    private val wcAction: AbstractWCAction,
    private val wcManager: WCManager,
    private val sessionManager: WCSessionManager,
    private val dispatcherProvider: DispatcherProvider,
) : ViewModelUiState<WCRequestUiState>() {

    private var approveInProgress = false
    private var finish: Boolean = false
    private var errorText: String? = null
    private var verifyAlert: WCVerifyAlert? = null
    private var verifyChecked = false

    private var actionState = wcAction.stateFlow.value

    init {
        viewModelScope.launch {
            wcAction.stateFlow.collect {
                actionState = it

                emitState()
            }
        }

        viewModelScope.launch {
            verifyAlert = wcManager.getRequestVerifyAlert(request.id)
            verifyChecked = true
            emitState()
        }

        wcAction.start(viewModelScope)
    }

    override fun createState() = WCRequestUiState(
        title = wcAction.getTitle(),
        finish = finish,
        // Approve waits for the Verify result so a fast tap cannot beat a phishing alert.
        runnable = verifyChecked && !approveInProgress && !finish && actionState.runnable,
        approveButtonTitle = wcAction.getApproveButtonTitle(),
        contentItems = actionState.items,
        errorText = errorText,
        verifyAlert = verifyAlert,
    )

    fun errorShown() {
        errorText = null
        emitState()
    }

    fun approve() = viewModelScope.launch(dispatcherProvider.default) {
        errorText = null
        approveInProgress = true
        emitState()

        try {
            sessionManager.handling(request) { performAndRespond() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            onApproveFailed(e)
        }
    }

    private suspend fun performAndRespond() {
        val actionResult = wcAction.performAction()
        val submitted = wcAction.submitsTransaction
        if (submitted) sessionManager.onSubmitted(request) else sessionManager.ensureRequestValid(request)

        WCDelegate.respondPendingRequest(
            request.id,
            request.topic,
            actionResult,
            onSuccessResult = ::finishApproved,
            // The sent transaction is the result the user asked for, whether or not the dApp hears of it.
            onErrorResult = { if (submitted) finishApproved() else onApproveFailed(it) }
        )
    }

    private fun finishApproved() {
        approveInProgress = false
        finish = true
        emitState()
    }

    private fun onApproveFailed(error: Throwable) {
        approveInProgress = false
        showError(error)
    }

    fun reject() = viewModelScope.launch(dispatcherProvider.default) {
        errorText = null

        try {
            sessionManager.handling(request) {
                WCDelegate.rejectRequest(
                    request.topic,
                    request.id,
                    onSuccessResult = {
                        finish = true
                        emitState()
                    },
                    onErrorResult = ::showError
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            showError(e)
        }

        emitState()
    }

    // A cancellation on the device resets the screen without a message.
    private fun showError(error: Throwable) {
        errorText = error.signingErrorText(error.userMessage)
        emitState()
    }
}

data class WCRequestUiState(
    val title: TranslatableString,
    val finish: Boolean,
    val runnable: Boolean,
    val approveButtonTitle: TranslatableString,
    val contentItems: List<SectionViewItem>,
    val errorText: String? = null,
    val verifyAlert: WCVerifyAlert? = null,
)

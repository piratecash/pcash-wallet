package cash.p.terminal.modules.walletconnect.request

import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.ViewModelUiState
import io.horizontalsystems.core.entities.BlockchainType
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Owns the request of the open page and closes the page once the user can no longer decide on it. */
class WCRequestRouterViewModel(
    private val evmBlockchainManager: EvmBlockchainManager,
    private val sessionManager: WCSessionManager,
    private val dispatcherProvider: DispatcherProvider,
) : ViewModelUiState<WCRequestRouterUiState>() {
    private val request = WCDelegate.sessionRequestEvent
    private val blockchainType = determineBlockchainType()
    private var checked = false
    private var closeError: RequestDataError? = null
    private var transactionMayBeSent = false

    init {
        request?.let {
            sessionManager.onShown(it)
            viewModelScope.launch { closeWhenInvalid(it) }
        }
    }

    private suspend fun closeWhenInvalid(request: WCRequest) {
        // Only now can "already answered" come from elsewhere: later it is this page's own answer.
        closeError = findRequestError(request)
        checked = true
        emitState()

        val busyFlow = sessionManager.busyFlow(request)
        // Also after every attempt to send: by the expiry the record may already be gone.
        val attempts = busyFlow.drop(1).filter { !it }.map { }
        merge(expiration(request), sessionManager.sessionsFlow.map { }, attempts).collect {
            // A decision in progress checks the validity itself and may have already sent the transaction.
            busyFlow.first { !it }
            // Remembered, because the record goes away together with the expired request.
            transactionMayBeSent = transactionMayBeSent || hasSentTransaction(request)
            val error = findRequestError(request)
            if (error != null && !isLeftToPage(error)) {
                closeError = error
                emitState()
            }
        }
    }

    private fun isLeftToPage(error: RequestDataError) = when (error) {
        // The page that answered closes by itself, after showing the result.
        RequestDataError.RequestAlreadyAnswered -> true
        // "Expired" would read as "not sent", so the page keeps telling what is known about the transaction.
        RequestDataError.RequestExpired -> transactionMayBeSent
        else -> false
    }

    // When the storage cannot be read the page stays: every decision checks the request again.
    private suspend fun findRequestError(request: WCRequest) =
        withContext(dispatcherProvider.io) { tryOrNull { sessionManager.findRequestError(request) } }

    private suspend fun hasSentTransaction(request: WCRequest) =
        withContext(dispatcherProvider.io) { sessionManager.hasSentTransaction(request) }

    // Checked every second because delay() does not count the time the device sleeps.
    private fun expiration(request: WCRequest) = flow {
        if (request.sessionRequest.expiry == null) return@flow
        while (!request.sessionRequest.isExpired) delay(1.seconds)
        emit(Unit)
    }

    private fun determineBlockchainType(): BlockchainType? {
        val chainId = request?.sessionRequest?.chainId ?: return null
        val reference = chainId.substringAfter(":")

        return when (chainId.substringBefore(":")) {
            "eip155" -> reference.toIntOrNull()?.let(evmBlockchainManager::getBlockchain)?.type
            "stellar" -> BlockchainType.Stellar.takeIf { reference == "pubnet" }
            else -> null
        }
    }

    override fun createState() = WCRequestRouterUiState(
        request = request,
        blockchainType = blockchainType,
        checked = checked,
        closeError = closeError,
    )
}

data class WCRequestRouterUiState(
    val request: WCRequest?,
    val blockchainType: BlockchainType?,
    val checked: Boolean,
    val closeError: RequestDataError?,
)

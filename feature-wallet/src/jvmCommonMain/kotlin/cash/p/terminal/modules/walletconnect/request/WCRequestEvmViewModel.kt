package cash.p.terminal.modules.walletconnect.request

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.core.managers.EvmMessageSigning
import cash.p.terminal.core.to0xHexString
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError
import cash.p.terminal.modules.walletconnect.WCVerifyAlert
import cash.p.terminal.modules.walletconnect.handling
import cash.p.terminal.wallet.IAccountManager
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.ethereumkit.core.signer.Signer
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val logger = Logger.withTag("WCRequestEvmViewModel")

class WCRequestEvmViewModel(
    private val request: WCRequest,
    private val accountManager: IAccountManager,
    private val evmBlockchainManager: EvmBlockchainManager,
    private val wcManager: WCManager,
    private val sessionManager: WCSessionManager,
    private val dispatcherProvider: DispatcherProvider,
) : ViewModel() {

    private val blockchainType = wcManager.getBlockchainType(request.sessionRequest.chainId)
    private val chainData = wcManager.getChainData(request.sessionRequest.chainId)
    private val chainName = chainData?.name
    private val chainAddress = chainData?.address

    var evmKitWrapper: EvmKitWrapper? = null
        private set

    var sessionRequestUi: SessionRequestUI by mutableStateOf(SessionRequestUI.Loading)
        private set

    init {
        viewModelScope.launch {
            val evmKitWrapper = getEthereumKitWrapper()
            this@WCRequestEvmViewModel.evmKitWrapper = evmKitWrapper
            try {
                sessionRequestUi = generateSessionRequestUI(wcManager.getRequestVerifyAlert(request.id))
                awaitCancellation()
            } finally {
                evmKitWrapper?.let(::release)
            }
        }
    }

    // Outlives the ViewModel: by now its own scope is cancelled.
    private fun release(evmKitWrapper: EvmKitWrapper) {
        dispatcherProvider.applicationScope.launch {
            evmBlockchainManager.getEvmKitManager(evmKitWrapper.blockchainType).unlink(evmKitWrapper)
        }
    }

    // Claimed synchronously before any suspension, so a second Allow/Reject finds nothing to answer.
    private fun claimPendingRequest(): SessionRequestUI.Content? {
        val request = (sessionRequestUi as? SessionRequestUI.Content)
            ?.takeIf { it.status == RequestStatus.Pending } ?: return null
        sessionRequestUi = request.copy(status = RequestStatus.Responding)
        return request
    }

    private fun markResponded(request: SessionRequestUI.Content) {
        sessionRequestUi = request.copy(status = RequestStatus.Responded)
    }

    // The screen stays open after a failed response, so drop the actions it can no longer perform.
    private fun clearSessionRequest() {
        sessionRequestUi = SessionRequestUI.Initial
    }

    private fun generateSessionRequestUI(verifyAlert: WCVerifyAlert?): SessionRequestUI {
        if (evmKitWrapper == null) return SessionRequestUI.Initial

        val peerMetaData = request.sessionRequest.peerMetaData
        return SessionRequestUI.Content(
            peerUI = PeerUI(
                peerName = peerMetaData?.name ?: "",
                peerIcon = peerMetaData?.icons?.firstOrNull() ?: "",
                peerUri = peerMetaData?.url ?: "",
                peerDescription = peerMetaData?.description ?: "",
            ),
            request = request,
            message = request.payload.displayText(),
            chainName = chainName,
            chainAddress = chainAddress,
            status = RequestStatus.Pending,
            verifyAlert = verifyAlert,
        )
    }

    private fun WCRequestPayload.displayText(): String = when (this) {
        is WCRequestPayload.PersonalMessage -> String(bytes)
        is WCRequestPayload.TypedData -> json
        else -> ""
    }

    private suspend fun getEthereumKitWrapper(): EvmKitWrapper? {
        val blockchainType = blockchainType ?: return null
        val account = accountManager.activeAccount?.takeIf { it.id == request.ownerAccountId } ?: return null
        val evmKitManager = evmBlockchainManager.getEvmKitManager(blockchainType)

        return try {
            evmKitManager.getEvmKitWrapper(account, blockchainType)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w {
                "Failed to create EVM kit for request ${request.id}: ${e::class.simpleName}"
            }
            null
        }
    }

    suspend fun allow() {
        val evmKit = evmKitWrapper ?: throw RequestDataError.NoSuitableEvmKit
        val signer = evmKit.signer ?: throw RequestDataError.NoSigner
        val content = claimPendingRequest() ?: return

        handleOrClear(content) {
            val signature = try {
                sign(signer)
            } catch (e: Throwable) {
                respondSigningFailed(e)
            }
            sessionManager.ensureRequestValid(request)
            suspendCoroutine { continuation ->
                WCDelegate.respondPendingRequest(
                    request.id,
                    request.topic,
                    signature.to0xHexString().normalizeSignature(),
                    onSuccessResult = { onResponded(content, continuation) },
                    onErrorResult = { onRespondFailed(it, continuation) },
                )
            }
        }
    }

    // A request that became invalid cannot be answered, so its actions are dropped too.
    private suspend fun handleOrClear(content: SessionRequestUI.Content, action: suspend () -> Unit) = try {
        withContext(dispatcherProvider.io) { sessionManager.handling(request) { action() } }
    } catch (e: RequestDataError) {
        clearSessionRequest()
        throw e
    } catch (e: Exception) {
        // Nothing was answered, for example because the storage could not be read: the user may decide again.
        if (sessionRequestUi is SessionRequestUI.Content) sessionRequestUi = content
        throw e
    }

    private fun onResponded(content: SessionRequestUI.Content, continuation: Continuation<Unit>) {
        markResponded(content)
        continuation.resume(Unit)
    }

    private fun onRespondFailed(error: Throwable, continuation: Continuation<*>) {
        clearSessionRequest()
        continuation.resumeWithException(error)
    }

    // Signing failed or is unsupported by the hardware wallet (e.g. typed data on Trezor, or the user cancelled on
    // the device): the dApp gets a JSON-RPC error so it doesn't hang, and the caller gets the failure.
    private suspend fun respondSigningFailed(error: Throwable): Nothing = suspendCoroutine { continuation ->
        WCDelegate.respondError(
            request.topic,
            request.id,
            error.message ?: "Signing failed",
            onSuccessResult = { onRespondFailed(error, continuation) },
            onErrorResult = { onRespondFailed(it, continuation) },
        )
    }

    private suspend fun sign(signer: Signer): ByteArray = when (val payload = request.payload) {
        is WCRequestPayload.PersonalMessage -> EvmMessageSigning.signPersonalMessage(signer, payload.bytes)
        is WCRequestPayload.TypedData -> EvmMessageSigning.signTypedData(signer, payload.json)
        else -> throw UnsupportedOperationException("Unsupported method: ${request.sessionRequest.request.method}")
    }

    /***
     * Pancake needs old r standard value in sign
     */
    private fun String.normalizeSignature(): String {
        val v = takeLast(2).lowercase()
        val normalizedV = when (v) {
            "00" -> "1b"
            "01" -> "1c"
            else -> v
        }
        return this.dropLast(2) + normalizedV
    }

    suspend fun reject() {
        val content = claimPendingRequest() ?: return
        handleOrClear(content) {
            suspendCoroutine { continuation ->
                WCDelegate.rejectRequest(
                    request.topic,
                    request.id,
                    onSuccessResult = { onResponded(content, continuation) },
                    onErrorResult = { onRespondFailed(it, continuation) },
                )
            }
        }
    }

}

sealed class SessionRequestUI {
    object Loading : SessionRequestUI()

    object Initial : SessionRequestUI()

    data class Content(
        val peerUI: PeerUI,
        val request: WCRequest,
        val message: String,
        val chainName: String?,
        val chainAddress: String?,
        val status: RequestStatus,
        val verifyAlert: WCVerifyAlert? = null,
    ) : SessionRequestUI()
}

enum class RequestStatus { Pending, Responding, Responded }

data class WCChainData(
    val id: Int,
    val name: String,
    val address: String?
)

data class PeerUI(
    val peerIcon: String,
    val peerName: String,
    val peerUri: String,
    val peerDescription: String,
) {
    companion object {
        val Empty = PeerUI("", "", "", "")
    }
}

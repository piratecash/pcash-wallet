package cash.p.terminal.modules.walletconnect

import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.modules.walletconnect.request.WCRequest
import cash.p.terminal.modules.walletconnect.request.WCRequestDecoder
import cash.p.terminal.modules.walletconnect.request.WCRequestPayload
import com.reown.walletkit.client.Wallet.Model.JsonRpcResponse
import com.reown.walletkit.client.Wallet.Model.Session
import com.reown.walletkit.client.Wallet.Model.SessionRequest

/** Answers the requests that need no decision from the user. */
class WCWalletRequestHandler(
    private val evmBlockchainManager: EvmBlockchainManager,
    private val wcManager: WCManager,
    private val decoder: WCRequestDecoder,
) {
    /** The request the user has to decide on, or null when it was answered here. */
    fun screen(sessionRequest: SessionRequest, session: Session, ownerAccountId: String): WCRequest? {
        val payload = acceptedPayload(sessionRequest, session) ?: return null
        if (payload is WCRequestPayload.SelectChain) {
            WCDelegate.respondAutomatically(sessionRequest.topic, chainSelectionResponse(sessionRequest, payload))
            return null
        }
        return WCRequest(sessionRequest, ownerAccountId, payload)
    }

    fun rejectIfInvalid(sessionRequest: SessionRequest, session: Session) {
        acceptedPayload(sessionRequest, session)
    }

    private fun acceptedPayload(sessionRequest: SessionRequest, session: Session): WCRequestPayload? {
        val (code, message) = when {
            wcManager.isUnsupportedMethod(sessionRequest) -> 4200 to "Method not supported"
            !session.authorizes(sessionRequest) -> 4100 to "Unauthorized method or chain"
            else -> decoder.decode(sessionRequest)?.let { return it } ?: (-32602 to "Invalid params")
        }
        WCDelegate.respondAutomatically(
            sessionRequest.topic,
            JsonRpcResponse.JsonRpcError(sessionRequest.request.id, code, message),
        )
        return null
    }

    private fun chainSelectionResponse(sessionRequest: SessionRequest, payload: WCRequestPayload.SelectChain) =
        if (evmBlockchainManager.getBlockchain(payload.chainId) != null) {
            JsonRpcResponse.JsonRpcResult(sessionRequest.request.id, "null")
        } else {
            JsonRpcResponse.JsonRpcError(sessionRequest.request.id, 4902, "Unrecognized chain ID")
        }
}

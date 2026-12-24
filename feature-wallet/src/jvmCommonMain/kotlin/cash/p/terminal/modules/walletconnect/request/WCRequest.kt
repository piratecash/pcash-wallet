package cash.p.terminal.modules.walletconnect.request

import cash.p.terminal.modules.walletconnect.request.sendtransaction.WalletConnectTransaction
import com.reown.walletkit.client.Wallet
import kotlin.time.Clock
import org.stellar.sdk.Transaction

/** A JSON-RPC id is unique only within its session. */
data class WCRequestKey(val topic: String, val id: Long)

/** A request that passed authorization and decoding: nothing downstream reads its raw params again. */
class WCRequest(
    val sessionRequest: Wallet.Model.SessionRequest,
    val ownerAccountId: String,
    val payload: WCRequestPayload,
) {
    val key = sessionRequest.key
    val topic get() = key.topic
    val id get() = key.id
}

sealed interface WCRequestPayload {
    class PersonalMessage(val bytes: ByteArray) : WCRequestPayload
    class TypedData(val json: String) : WCRequestPayload
    class SendTransaction(val transaction: WalletConnectTransaction) : WCRequestPayload
    class SignTransaction(val transaction: WalletConnectTransaction) : WCRequestPayload
    class SelectChain(val chainId: Int) : WCRequestPayload
    class StellarTransaction(val xdr: String, val transaction: Transaction) : WCRequestPayload
}

val Wallet.Model.SessionRequest.key: WCRequestKey
    get() = WCRequestKey(topic, request.id)

val Wallet.Model.SessionRequest.isExpired: Boolean
    get() = expiry?.let { Clock.System.now().epochSeconds >= it } ?: false

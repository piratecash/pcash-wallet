package cash.p.terminal.modules.walletconnect.request

import cash.p.terminal.core.tryOrNull
import cash.p.terminal.modules.walletconnect.request.sendtransaction.WalletConnectTransaction
import com.reown.walletkit.client.Wallet
import io.horizontalsystems.ethereumkit.core.hexStringToBigIntegerOrNull
import io.horizontalsystems.ethereumkit.core.hexStringToByteArrayOrNull
import io.horizontalsystems.ethereumkit.core.hexStringToIntOrNull
import io.horizontalsystems.ethereumkit.crypto.EIP712Encoder
import io.horizontalsystems.ethereumkit.models.Address
import java.math.BigInteger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.stellar.sdk.Network
import org.stellar.sdk.Transaction

class WCRequestDecoder {

    /** Null when the params do not match what the method requires. */
    fun decode(sessionRequest: Wallet.Model.SessionRequest): WCRequestPayload? = tryOrNull {
        val params = Json.parseToJsonElement(sessionRequest.request.params)
        when (sessionRequest.request.method) {
            "personal_sign" -> personalMessage(params)
            "eth_signTypedData", "eth_signTypedData_v4" -> typedData(params)
            "eth_sendTransaction" -> WCRequestPayload.SendTransaction(transaction(params))
            "eth_signTransaction" -> signTransaction(params)
            "wallet_addEthereumChain", "wallet_switchEthereumChain" -> selectChain(params)
            "stellar_signXDR", "stellar_signAndSubmitXDR" -> stellarTransaction(params)
            else -> null
        }
    }

    // The bytes are signed as received: a round trip through String would corrupt a non-UTF-8 message.
    private fun personalMessage(params: JsonElement): WCRequestPayload {
        val message = params.jsonArray.first().messageText()
        return WCRequestPayload.PersonalMessage(message.hexStringToByteArrayOrNull() ?: message.toByteArray())
    }

    // The SDK turns a plain text message that is itself JSON into the object or array it describes.
    private fun JsonElement.messageText(): String =
        if (this is JsonObject || this is JsonArray) toString() else requireNotNull(stringOrNull())

    private fun typedData(params: JsonElement): WCRequestPayload {
        val json = params.jsonArray.firstNotNullOf(::typedDataJsonOrNull)
        EIP712Encoder().encodeTypedDataHash(json)
        return WCRequestPayload.TypedData(json)
    }

    // The spec passes an object, many dApps pass it serialized to a string.
    private fun typedDataJsonOrNull(param: JsonElement): String? = when (param) {
        is JsonObject -> param.toString()
        else -> param.stringOrNull()?.takeIf { tryOrNull { Json.parseToJsonElement(it) } is JsonObject }
    }

    private fun signTransaction(params: JsonElement): WCRequestPayload {
        val transaction = transaction(params)
        requireNotNull(transaction.nonce)
        requireNotNull(transaction.gasLimit)
        requireNotNull(transaction.getGasPriceObj())
        return WCRequestPayload.SignTransaction(transaction)
    }

    private fun transaction(params: JsonElement): WalletConnectTransaction {
        val fields = params.firstObject()
        return WalletConnectTransaction(
            from = address(fields, "from"),
            to = address(fields, "to"),
            nonce = fields.longQuantity("nonce"),
            gasPrice = fields.longQuantity("gasPrice"),
            gasLimit = fields.longQuantity("gas") ?: fields.longQuantity("gasLimit"),
            maxPriorityFeePerGas = fields.longQuantity("maxPriorityFeePerGas"),
            maxFeePerGas = fields.longQuantity("maxFeePerGas"),
            value = fields.quantity("value") ?: BigInteger.ZERO,
            data = callData(fields),
        )
    }

    // The kit's own conversions pad an odd digit and cut a longer address, changing what gets signed.
    private fun strictBytes(hex: String): ByteArray = hex.removePrefix("0x").hexToByteArray()

    private fun address(fields: JsonObject, name: String): Address {
        val bytes = strictBytes(requireNotNull(fields.string(name)))
        require(bytes.size == 20)
        return Address(bytes)
    }

    // Both names are in use for the call data; dropping either would send a plain transfer instead of the call.
    private fun callData(fields: JsonObject): ByteArray {
        val values = listOfNotNull(fields.string("data"), fields.string("input")).map(::strictBytes)
        require(values.distinctBy { it.toList() }.size <= 1)
        return values.firstOrNull() ?: ByteArray(0)
    }

    private fun selectChain(params: JsonElement): WCRequestPayload {
        val chainId = params.firstObject().string("chainId")?.hexStringToIntOrNull()
        return WCRequestPayload.SelectChain(requireNotNull(chainId))
    }

    private fun stellarTransaction(params: JsonElement): WCRequestPayload {
        val xdr = requireNotNull(params.jsonObject.string("xdr"))
        val transaction = Transaction.fromEnvelopeXdr(xdr, Network.PUBLIC) as Transaction
        return WCRequestPayload.StellarTransaction(xdr, transaction)
    }

    private fun JsonElement.firstObject(): JsonObject = jsonArray.firstNotNullOf { it as? JsonObject }

    /** Absent and null are the same; a value of another type is malformed. */
    private fun JsonObject.string(name: String): String? =
        this[name]?.takeUnless { it is JsonNull }?.let { requireNotNull(it.stringOrNull()) }

    private fun JsonObject.quantity(name: String): BigInteger? = string(name)?.let { hex ->
        if (hex == "0x") return BigInteger.ZERO
        requireNotNull(hex.hexStringToBigIntegerOrNull()).also { require(it.signum() >= 0) }
    }

    private fun JsonObject.longQuantity(name: String): Long? =
        quantity(name)?.also { require(it.bitLength() < Long.SIZE_BITS) }?.toLong()

    private fun JsonElement.stringOrNull(): String? = tryOrNull { jsonPrimitive }?.takeIf { it.isString }?.content
}

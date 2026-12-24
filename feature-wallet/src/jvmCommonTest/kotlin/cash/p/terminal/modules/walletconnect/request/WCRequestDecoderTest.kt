package cash.p.terminal.modules.walletconnect.request

import cash.p.terminal.modules.walletconnect.stellar.WCStellarTxTestBase
import cash.p.terminal.modules.walletconnect.wcSessionRequest
import java.math.BigInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WCRequestDecoderTest : WCStellarTxTestBase() {

    private val decoder = WCRequestDecoder()

    private fun decode(method: String, params: String) =
        decoder.decode(wcSessionRequest(method = method, params = params))

    private fun sendTransaction(fields: String) =
        (decode("eth_sendTransaction", """[{"from":"$ADDRESS",$fields}]""") as? WCRequestPayload.SendTransaction)
            ?.transaction

    @Test
    fun decode_personalSignNonUtf8Hex_keepsBytes() {
        val message = decode("personal_sign", """["0xff00", "$ADDRESS"]""") as WCRequestPayload.PersonalMessage

        assertArrayEquals(byteArrayOf(0xFF.toByte(), 0x00), message.bytes)
    }

    @Test
    fun decode_personalSignPlainText_usesUtf8Bytes() {
        val message =
            decode("personal_sign", """["Not a hex string!", "$ADDRESS"]""") as WCRequestPayload.PersonalMessage

        assertArrayEquals("Not a hex string!".toByteArray(), message.bytes)
    }

    @Test
    fun decode_personalSignJsonText_isSignedAsText() {
        listOf("""{"action":"login"}""", """["login",1]""").forEach {
            val message = decode("personal_sign", """[$it, "$ADDRESS"]""") as WCRequestPayload.PersonalMessage

            assertEquals(it, String(message.bytes))
        }
    }

    @Test
    fun decode_personalSignWithoutMessage_returnsNull() {
        listOf("[]", "[null]", "[1]", "{}", "", "not json").forEach {
            assertNull(it, decode("personal_sign", it))
        }
    }

    @Test
    fun decode_typedDataObjectOrString_returnsJson() {
        val asObject = decode("eth_signTypedData_v4", """["$ADDRESS", $TYPED_DATA]""")
        val asString = decode("eth_signTypedData", """["$ADDRESS", "${TYPED_DATA.replace("\"", "\\\"")}"]""")

        assertEquals(TYPED_DATA, (asObject as WCRequestPayload.TypedData).json)
        assertEquals(TYPED_DATA, (asString as WCRequestPayload.TypedData).json)
    }

    @Test
    fun decode_malformedTypedData_returnsNull() {
        listOf("""["$ADDRESS"]""", """["$ADDRESS", {}]""", """["$ADDRESS", {"types":{},"message":1}]""").forEach {
            assertNull(it, decode("eth_signTypedData_v4", it))
        }
    }

    @Test
    fun decode_sendTransaction_readsAllFields() {
        val transaction = sendTransaction(
            """"to":"$ADDRESS","value":"0x0de0b6b3a7640000","gas":"0x5208","maxFeePerGas":"0x2",
               "maxPriorityFeePerGas":"0x1","nonce":"0x","data":"0xabcd""""
        )

        checkNotNull(transaction)
        assertEquals(BigInteger.TEN.pow(18), transaction.value)
        assertEquals(21_000L, transaction.gasLimit)
        assertEquals(2L, transaction.maxFeePerGas)
        assertEquals(1L, transaction.maxPriorityFeePerGas)
        assertEquals(0L, transaction.nonce)
        assertArrayEquals(byteArrayOf(0xAB.toByte(), 0xCD.toByte()), transaction.data)
    }

    @Test
    fun decode_sendTransactionCallDataInInput_isNotDropped() {
        val transaction = sendTransaction(""""to":"$ADDRESS","input":"0xabcd"""")

        assertArrayEquals(byteArrayOf(0xAB.toByte(), 0xCD.toByte()), transaction?.data)
    }

    @Test
    fun decode_sendTransactionEmptyCallData_isPlainTransfer() {
        listOf("0x", "").forEach {
            assertArrayEquals(ByteArray(0), sendTransaction(""""to":"$ADDRESS","data":"$it"""")?.data)
        }
    }

    @Test
    fun decode_malformedSendTransaction_returnsNull() {
        assertNull(decode("eth_sendTransaction", "[{}]"))
        assertNull(decode("eth_sendTransaction", "[]"))
        listOf(
            """"data":"0x"""",
            """"to":"0x12"""",
            """"to":"$ADDRESS","value":"ten"""",
            """"to":"$ADDRESS","value":5""",
            """"to":"$ADDRESS","value":"-0x1"""",
            """"to":"$ADDRESS","gas":"0x10000000000000000"""",
            """"to":"$ADDRESS","data":"0xzz"""",
            """"to":"$ADDRESS","data":"0xabc"""",
            """"to":"$ADDRESS","input":"0xabc"""",
            """"to":"0x${"11".repeat(12)}${ADDRESS.drop(2)}"""",
            """"to":"${ADDRESS.dropLast(1)}"""",
            """"to":"$ADDRESS","data":"0x01","input":"0x02"""",
        ).forEach { assertNull(it, sendTransaction(it)) }
    }

    @Test
    fun decode_signTransactionMissingRequiredField_returnsNull() {
        val fields = mapOf("nonce" to "0x1", "gas" to "0x5208", "gasPrice" to "0x1", "to" to ADDRESS, "from" to ADDRESS)

        assertTrue(decode("eth_signTransaction", fields.toParams()) is WCRequestPayload.SignTransaction)
        fields.keys.forEach { assertNull(it, decode("eth_signTransaction", (fields - it).toParams())) }
    }

    @Test
    fun decode_chainSelection_readsHexChainId() {
        listOf("wallet_switchEthereumChain", "wallet_addEthereumChain").forEach { method ->
            assertEquals(56, (decode(method, """[{"chainId":"0x38"}]""") as WCRequestPayload.SelectChain).chainId)
            listOf("[]", "[{}]", """[{"chainId":"abc!"}]""", """[{"chainId":56}]""").forEach {
                assertNull("$method $it", decode(method, it))
            }
        }
    }

    @Test
    fun decode_stellarXdr_parsesTransaction() {
        val xdr = transaction(nativePayment()).toEnvelopeXdrBase64()

        listOf("stellar_signXDR", "stellar_signAndSubmitXDR").forEach { method ->
            assertEquals(xdr, (decode(method, """{"xdr":"$xdr"}""") as WCRequestPayload.StellarTransaction).xdr)
            listOf("""{"xdr":"garbage"}""", "{}", "[]").forEach { assertNull("$method $it", decode(method, it)) }
        }
    }

    @Test
    fun decode_unknownMethod_returnsNull() {
        assertNull(decode("eth_sign", """["$ADDRESS", "0x00"]"""))
    }

    private fun Map<String, String>.toParams() = entries.joinToString(prefix = "[{", postfix = "}]") { (key, value) ->
        "\"$key\":\"$value\""
    }

    private companion object {
        const val ADDRESS = "0x9eed45bd6de84ef8117e41cc35b30e7cd9135d63"
        const val TYPED_DATA =
            """{"types":{"EIP712Domain":[{"name":"name","type":"string"}],""" +
                """"Mail":[{"name":"text","type":"string"}]},""" +
                """"primaryType":"Mail","domain":{"name":"dApp"},"message":{"text":"hi"}}"""
    }
}

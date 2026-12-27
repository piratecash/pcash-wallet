package cash.p.terminal.modules.walletconnect

import cash.p.terminal.modules.walletconnect.request.WCRequest
import cash.p.terminal.modules.walletconnect.request.WCRequestPayload
import cash.p.terminal.modules.walletconnect.storage.WalletConnectSentTransaction
import com.reown.walletkit.client.Wallet
import io.mockk.every
import io.mockk.mockk

internal const val HELLO_PARAMS = """["0x68656c6c6f", "0xAddress"]"""

internal fun wcSessionRequest(
    id: Long = 1L,
    topic: String = "topic",
    method: String = "personal_sign",
    params: String = HELLO_PARAMS,
    chainId: String? = "eip155:1",
    expiry: Long? = null,
) = Wallet.Model.SessionRequest(
    topic = topic,
    chainId = chainId,
    peerMetaData = null,
    request = Wallet.Model.SessionRequest.JSONRPCRequest(id = id, method = method, params = params),
    expiry = expiry,
)

internal fun wcRequest(
    sessionRequest: Wallet.Model.SessionRequest = wcSessionRequest(),
    ownerAccountId: String = "owner",
    payload: WCRequestPayload = WCRequestPayload.PersonalMessage("hello".toByteArray()),
) = WCRequest(sessionRequest, ownerAccountId, payload)

internal fun wcSentTransaction(
    topic: String = "topic",
    requestId: Long = 1L,
    accountId: String = "owner",
    broadcastAccepted: Boolean = false,
) = WalletConnectSentTransaction(
    topic = topic,
    requestId = requestId,
    accountId = accountId,
    chainId = "eip155:1",
    to = "0x9eed45bd6de84ef8117e41cc35b30e7cd9135d63",
    value = "1",
    data = "0a",
    nonce = 7,
    gasLimit = 21_000,
    legacyGasPrice = null,
    maxFeePerGas = 2,
    maxPriorityFeePerGas = 1,
    txHash = "0x" + "5d".repeat(32),
    broadcastAccepted = broadcastAccepted,
)

internal fun wcSession(
    topic: String = "topic",
    ownerAccountId: String? = "owner",
    pairingTopic: String = "pairing-$topic",
    methods: List<String> = listOf("personal_sign", "eth_sendTransaction", "wallet_switchEthereumChain"),
) = mockk<Wallet.Model.Session>(relaxed = true) {
    every { this@mockk.topic } returns topic
    every { this@mockk.ownerAccountId } returns ownerAccountId
    every { this@mockk.pairingTopic } returns pairingTopic
    every { metaData } returns null
    every { namespaces } returns mapOf(
        "eip155" to Wallet.Model.Namespace.Session(
            chains = listOf("eip155:1", "eip155:abc"),
            accounts = listOf("eip155:1:0xAddress"),
            methods = methods,
            events = emptyList(),
        )
    )
}

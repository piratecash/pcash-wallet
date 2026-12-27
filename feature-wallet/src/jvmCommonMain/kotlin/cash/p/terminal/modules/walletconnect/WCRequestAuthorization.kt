package cash.p.terminal.modules.walletconnect

import com.reown.walletkit.client.Wallet

private const val EVM_NAMESPACE = "eip155"

/** The SDK stores a request before checking it, so a pending one may be outside what the session approved. */
fun Wallet.Model.Session.authorizes(sessionRequest: Wallet.Model.SessionRequest): Boolean {
    val chainId = sessionRequest.chainId ?: return false
    val namespace = chainId.substringBefore(":")
    if (namespace == EVM_NAMESPACE && chainId.substringAfter(":").toIntOrNull() == null) return false

    return namespaces.any { (key, approved) ->
        sessionRequest.request.method in approved.methods && chainId in approved.approvedChains(key)
    }
}

private fun Wallet.Model.Namespace.Session.approvedChains(key: String): List<String> =
    chains ?: if (":" in key) listOf(key) else accounts.map { it.substringBeforeLast(":") }

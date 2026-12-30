package cash.p.terminal.core.adapters

import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.managers.normalizedTokenLabel
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.emergency_transfer_reason_busy
import cash.p.terminal.resources.send_rejected_by_network
import cash.p.terminal.resources.tron_transaction_would_fail
import io.horizontalsystems.tronkit.TronKit.TransactionError
import io.horizontalsystems.tronkit.network.NodeResponseError

/** A Tron node's refusal as text for the user; any other failure is returned unchanged. */
internal fun Throwable.toTronFailure(): Throwable = when {
    this is TransactionError.BroadcastFailed -> rejected(nodeText())
    this !is NodeResponseError -> this
    isNodeState -> LocalizedException(Res.string.emergency_transfer_reason_busy)
    code == "CONTRACT_EXE_ERROR" -> LocalizedException(Res.string.tron_transaction_would_fail)
    else -> rejected(message?.replace(TECHNICAL_PREFIX, "")?.toNodeText())
}

internal fun TransactionError.BroadcastFailed.nodeText(): String? =
    (message?.takeIf(String::isNotBlank) ?: code).toNodeText()

private fun rejected(nodeText: String?) = LocalizedException(Res.string.send_rejected_by_network, nodeText.orEmpty())

/** Untrusted network data shown in the UI. */
internal fun String.toNodeText(): String? = normalizedTokenLabel().take(200).ifBlank { null }

// "createTransaction error: " from the kit, then "class org.tron...ContractValidateException : " from java-tron
private val TECHNICAL_PREFIX = Regex("^\\w+ error: (class \\S+ : )?")

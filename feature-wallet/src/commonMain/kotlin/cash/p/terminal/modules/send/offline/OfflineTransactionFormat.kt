package cash.p.terminal.modules.send.offline

import cash.p.terminal.entities.OfflineSignedTransaction

enum class OfflineTransactionFormat {
    Pcash,
    Raw,
}

fun OfflineTransactionFormat.content(transaction: OfflineSignedTransaction): String =
    when (this) {
        OfflineTransactionFormat.Pcash -> transaction.pcashPayload
        OfflineTransactionFormat.Raw -> transaction.rawHex
    }

/** What the transfer screen shows: the text behind the QR and the raw hex under it. */
internal class OfflineTransferContent(val qrContent: String, val rawHex: String)

internal fun OfflineSignedTransaction.toTransferContent(format: OfflineTransactionFormat) =
    OfflineTransferContent(qrContent = format.content(this), rawHex = rawHex)

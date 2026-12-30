package cash.p.terminal.modules.multiswap.sendtransaction

import cash.p.terminal.modules.send.SendResult
import io.horizontalsystems.ethereumkit.models.FullTransaction
import org.stellar.sdk.responses.TransactionResponse

sealed class SendTransactionResult {
    data class Evm(val fullTransaction: FullTransaction) : SendTransactionResult()
    data class Btc(
        val uid: String,
        val canonicalHashReversedHex: String,
        val isQueued: Boolean = false
    ) : SendTransactionResult()
    data class Ton(val result: SendResult, val messageHash: String) : SendTransactionResult()
    data class Tron(val result: SendResult) : SendTransactionResult()
    data class Stellar(val transactionResponse: TransactionResponse) : SendTransactionResult()
    data class Solana(val result: SendResult) : SendTransactionResult()
    data class ZCash(val result: SendResult) : SendTransactionResult()
    data class Monero(val result: SendResult) : SendTransactionResult()
    data class Thorchain(val txHash: String, val uid: String) : SendTransactionResult()
    data class Beam(val result: SendResult, val transactionId: String) : SendTransactionResult()

    /** The outcome of the send is unknown: only what the swap records are linked by. */
    data class Unconfirmed(val uid: String?, val depositLinkUid: String) : SendTransactionResult()

    fun getRecordUid(): String? = when (this) {
        is Evm -> fullTransaction.transaction.hashString
        is Btc -> uid
        is Stellar -> transactionResponse.hash
        is Tron -> result.recordUid()
        is Ton -> result.recordUid()
        is ZCash -> result.recordUid()
        is Solana -> result.recordUid()
        is Monero -> result.recordUid()
        is Beam -> result.recordUid()
        is Thorchain -> uid
        is Unconfirmed -> uid
    }

    // For Stellar the record uid already IS the canonical hash; UTXO and THORChain carry their own field.
    // The EVM record uid is the 0x-prefixed hash, but Thornode/Mayanode tx ids are the bare hex hash.
    // A BEAM record uid is scoped to the account; the chain knows only the Core TxID.
    fun getCanonicalTxHash(): String? = when (this) {
        is Btc -> canonicalHashReversedHex
        is Evm -> fullTransaction.transaction.hashString.removePrefix("0x")
        is Thorchain -> txHash
        is Beam -> transactionId
        is Unconfirmed -> uid?.removePrefix("0x")
        else -> getRecordUid()
    }

    private fun SendResult.recordUid(): String? = when (this) {
        is SendResult.Sent -> recordUid
        is SendResult.SentButQueued -> recordUid
        is SendResult.MaybeSent -> recordUid
        is SendResult.Failed,
        SendResult.Sending -> null
    }
}

/** What a provider order is linked by: the uid and the hash of a TON transaction are unknown until it finishes. */
fun SendTransactionResult.getDepositLinkUid(): String? = when (this) {
    is SendTransactionResult.Ton -> messageHash
    is SendTransactionResult.Unconfirmed -> depositLinkUid
    else -> getRecordUid()
}

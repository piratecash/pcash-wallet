package cash.p.terminal.modules.walletconnect.storage

import androidx.room.Entity

/** The only transaction a request may ever put on the chain, exactly as it was signed. */
@Entity(primaryKeys = ["topic", "requestId"])
data class WalletConnectSentTransaction(
    val topic: String,
    val requestId: Long,
    val accountId: String,
    val chainId: String,
    val to: String,
    val value: String,
    val data: String,
    val nonce: Long,
    val gasLimit: Long,
    val legacyGasPrice: Long?,
    val maxFeePerGas: Long?,
    val maxPriorityFeePerGas: Long?,
    val txHash: String,
    val broadcastAccepted: Boolean,
)

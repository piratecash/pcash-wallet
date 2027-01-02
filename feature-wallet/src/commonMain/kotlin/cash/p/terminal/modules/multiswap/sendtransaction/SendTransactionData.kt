package cash.p.terminal.modules.multiswap.sendtransaction

import cash.p.terminal.entities.CoinValue
import io.horizontalsystems.bitcoincore.storage.UtxoFilters
import io.horizontalsystems.ethereumkit.models.TransactionData
import io.horizontalsystems.tronkit.models.Contract
import io.horizontalsystems.tronkit.network.CreatedTransaction
import java.math.BigDecimal
import java.math.BigInteger
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Fee_LiquidityFee
import cash.p.terminal.resources.Fee_OutboundFee
import org.jetbrains.compose.resources.StringResource

sealed class SendTransactionData {
    open val recipientAddress: String? = null

    data class Evm(
        val transactionData: TransactionData,
        val gasLimit: Long?,
        val feesMap: Map<FeeType, CoinValue> = mapOf(),
        val amount: BigDecimal? = null,
        override val recipientAddress: String? = null,
    ) : SendTransactionData()

    data class Btc(
        val address: String,
        val memo: String,
        val amount: BigDecimal,
        val recommendedGasRate: Int?,
        val minimumSendAmount: Int?,
        val changeToFirstInput: Boolean,
        val utxoFilters: UtxoFilters,
        val feesMap: Map<FeeType, CoinValue>
    ) : SendTransactionData() {
        override val recipientAddress: String = address
    }

    /** A deposit to a swap protocol's vault: without [opReturn] on chain the protocol does not know the swap. */
    data class ZcashVault(
        val address: String,
        val amount: BigDecimal,
        val opReturn: String,
    ) : SendTransactionData() {
        override val recipientAddress: String = address
    }

    sealed class Tron : SendTransactionData() {
        data class Regular(
            val address: String,
            val amount: BigDecimal
        ) : Tron() {
            override val recipientAddress: String = address
        }

        data class WithContract(val contract: Contract) : Tron()
        data class WithCreateTransaction(val transaction: CreatedTransaction) : Tron()
    }

    sealed class Solana : SendTransactionData() {
        data class Regular(
            val address: String,
            val amount: BigDecimal
        ) : Solana() {
            override val recipientAddress: String = address
        }

        data class WithRawTransaction(
            val rawTransactionStr: String,
            val rawTransactionAddress: String,
            val rawTransactionAmount: BigDecimal
        ) : Solana()
    }

    sealed class Stellar : SendTransactionData() {
        data class Regular(
            val address: String,
            val memo: String,
            val amount: BigDecimal
        ) : Stellar() {
            override val recipientAddress: String = address
        }

        /** [amount] and [recipient] describe a payment for the pending row; without them no row is kept. */
        data class WithTransactionEnvelope(
            val transactionEnvelope: String,
            val amount: BigDecimal? = null,
            val recipient: String? = null,
        ) : Stellar()
    }

    class Ton(
        val address: String,
        val amount: BigDecimal,
        val memo: String?
    ) : SendTransactionData() {
        override val recipientAddress: String = address
    }

    data class TonSwap(
        val forwardGas: BigInteger,
        val offerUnits: BigInteger,
        val routerAddress: String,
        val routerMasterAddress: String,
        val destinationAddress: String?,
        val queryId: Long?,
        val slippage: BigDecimal,
        val payload: String,
        val gasBudget: BigInteger? = null
    ) : SendTransactionData()

    sealed class Thorchain : SendTransactionData() {
        abstract val amount: BigDecimal
        abstract val memo: String

        data class Deposit(
            val asset: String,
            override val amount: BigDecimal,
            override val memo: String,
        ) : Thorchain()

        data class Send(
            val address: String,
            override val amount: BigDecimal,
            override val memo: String,
        ) : Thorchain() {
            override val recipientAddress: String = address
        }
    }

    class Monero(
        val address: String,
        val amount: BigDecimal
    ) : SendTransactionData() {
        override val recipientAddress: String = address
    }

    data class Beam(
        val address: String,
        val amount: BigDecimal,
        val memo: String?,
    ) : SendTransactionData() {
        override val recipientAddress: String = address
    }

    object Unsupported : SendTransactionData()
}

enum class FeeType(val stringResId: StringResource) {
    Outbound(Res.string.Fee_OutboundFee),
    Liquidity(Res.string.Fee_LiquidityFee);
}

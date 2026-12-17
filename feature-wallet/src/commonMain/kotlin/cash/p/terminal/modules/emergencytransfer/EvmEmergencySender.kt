package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.INativeBalanceProvider
import cash.p.terminal.core.ISendEthereumAdapter
import cash.p.terminal.core.isEvm
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.NotBroadcastException
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.PreparedEvmTransaction
import cash.p.terminal.core.managers.broadcasting
import cash.p.terminal.modules.evmfee.GasData
import cash.p.terminal.modules.evmfee.estimateGasData
import cash.p.terminal.modules.evmfee.recommendedGasPrice
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.ethereumkit.api.jsonrpc.JsonRpc
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.GasPrice
import java.math.BigDecimal
import java.math.BigInteger

/** Native coins and EIP-20 tokens of every EVM chain; tokens pay the fee in the native coin. */
class EvmEmergencySender(
    private val adapterManager: IAdapterManager,
    private val pendingRegistrar: PendingTransactionRegistrar,
    private val locallyCreatedTransactionRepository: LocallyCreatedTransactionRepository,
    private val coinManager: ICoinManager,
) : EmergencyAssetSender {

    internal class Params(val gasData: GasData) : SendParams

    override fun supports(wallet: Wallet): Boolean {
        val type = wallet.token.type
        return wallet.token.blockchainType.isEvm && (type == TokenType.Native || type is TokenType.Eip20)
    }

    override suspend fun quote(wallet: Wallet, address: String, feeLevel: FeeLevel, confirmed: SendParams?): Quote {
        val adapter = adapterManager.getAdapterForWallet<ISendEthereumAdapter>(wallet)
            ?: return AssetState.Skipped(SkipReason.Syncing)
        adapter.balanceState.skipReason()?.let { return AssetState.Skipped(it) }
        val nativeToken = coinManager.feeToken(wallet)
            ?: return AssetState.Skipped(SkipReason.Unsupported)
        val evmKit = adapter.evmTransactionRepository.evmKitWrapper.evmKit
        val gasPrice = (confirmed as? Params)?.gasData?.gasPrice ?: recommendedGasPrice(evmKit).forLevel(feeLevel)
        val balance = adapter.balanceData.available
        val isNative = wallet.token == nativeToken
        // Like the send screen's 100%: the full balance, its gas estimated with a stub value the node accepts.
        val gasData = estimateGasData(
            evmKit = evmKit,
            blockchainType = wallet.token.blockchainType,
            transactionData = adapter.getTransactionData(balance, Address(address)),
            gasPrice = gasPrice,
            stubAmount = BigInteger.ONE.takeIf { isNative },
        )
        val fee = gasData.fee.toBigDecimal().movePointLeft(nativeToken.decimals)
        val quote = Quote.Ready(wallet, address, balance, fee, nativeToken, BigDecimal.ZERO, Params(gasData))
        if (isNative) return nativeQuote(quote)
        return quote.tokenQuote((adapter as? INativeBalanceProvider)?.nativeBalanceData?.available ?: BigDecimal.ZERO)
    }

    override suspend fun send(quote: Quote.Ready, recorder: SignedTransactionRecorder): SendOutcome {
        val adapter = adapterManager.getAdapterForWallet<ISendEthereumAdapter>(quote.wallet)
            ?: return AssetState.NotSent(SkipReason.Syncing)
        val gasData = requireNotNull(quote.params as? Params).gasData
        val wrapper = adapter.evmTransactionRepository.evmKitWrapper
        val transactionData = adapter.getTransactionData(quote.amount, Address(quote.address))
        val draft = quote.pendingDraft(adapterManager, wrapper.evmKit.receiveAddress.eip55, transactionData.to.eip55)
        var signedHash: String? = null
        var accepted = false
        val failure = failureOf {
            pendingRegistrar.broadcasting(draft) {
                val prepared = beforeBroadcast {
                    wrapper.prepare(transactionData, gasData.gasPrice, gasData.gasLimit, nonce = null).also {
                        recorder.recordSigned(it.hash)
                        locallyCreatedTransactionRepository.markCreated(quote.wallet, it.hash)
                    }
                }
                signedHash = prepared.hash
                broadcast(wrapper, prepared)
                accepted = true
                prepared.hash
            }
        }
        val hash = signedHash ?: return errorOutcome()
        return when {
            accepted -> AssetState.Sent(listOf(hash))
            failure.isInsufficientFunds() -> AssetState.NotSent(SkipReason.InsufficientFunds)
            else -> AssetState.Unacknowledged(listOf(hash))
        }
    }

    // The kit passes the node's refusal on only after finding no such transaction, so nothing was sent.
    private suspend fun broadcast(wrapper: EvmKitWrapper, prepared: PreparedEvmTransaction) {
        try {
            wrapper.broadcast(prepared)
        } catch (e: JsonRpc.ResponseError.RpcError) {
            throw if (e.isInsufficientFunds()) NotBroadcastException(e) else e
        }
    }

    private fun Throwable?.isInsufficientFunds(): Boolean =
        this is JsonRpc.ResponseError.RpcError && error.message.contains(INSUFFICIENT_FUNDS, ignoreCase = true)

    private fun nativeQuote(quote: Quote.Ready): Quote {
        val amount = quote.amount - quote.fee
        if (amount.signum() <= 0) return AssetState.Skipped(SkipReason.BelowFee)
        return quote.copy(amount = amount)
    }

    private fun GasPrice.forLevel(feeLevel: FeeLevel): GasPrice {
        if (feeLevel == FeeLevel.Normal) return this
        return when (this) {
            is GasPrice.Legacy -> GasPrice.Legacy(legacyGasPrice * HIGH_FEE_MULTIPLIER)
            is GasPrice.Eip1559 ->
                GasPrice.Eip1559(maxFeePerGas * HIGH_FEE_MULTIPLIER, maxPriorityFeePerGas * HIGH_FEE_MULTIPLIER)
        }
    }

    private companion object {
        // go-ethereum's txpool.ErrInsufficientFunds, which other clients repeat.
        const val INSUFFICIENT_FUNDS = "insufficient funds"
    }
}

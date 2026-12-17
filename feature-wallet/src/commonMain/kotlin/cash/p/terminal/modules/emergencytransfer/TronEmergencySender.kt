package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.adapters.BaseTronAdapter
import cash.p.terminal.core.adapters.TronSignerNotInitializedException
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.modules.send.tron.toTronFeeBreakdown
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.ReceiveAccountStatus
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.tronkit.TronKit
import io.horizontalsystems.tronkit.models.Address
import io.horizontalsystems.tronkit.network.NodeResponseError
import kotlinx.io.IOException
import java.math.BigDecimal

/** TRX keeps back its fee, account activation included; a TRC-20 token pays energy and bandwidth in TRX. */
class TronEmergencySender(
    private val adapterManager: IAdapterManager,
    private val locallyCreatedTransactionRepository: LocallyCreatedTransactionRepository,
    private val coinManager: ICoinManager,
) : EmergencyAssetSender {

    internal class Params(val feeLimit: Long?) : SendParams

    override fun supports(wallet: Wallet): Boolean = wallet.token.blockchainType == BlockchainType.Tron &&
        (wallet.token.type == TokenType.Native || wallet.token.type is TokenType.Eip20)

    override suspend fun quote(wallet: Wallet, address: String, feeLevel: FeeLevel, confirmed: SendParams?): Quote {
        val adapter = adapterManager.getAdapterForWallet<BaseTronAdapter>(wallet)
            ?: return AssetState.Skipped(SkipReason.Syncing)
        adapter.balanceState.skipReason()?.let { return AssetState.Skipped(it) }
        val trx = coinManager.feeToken(wallet) ?: return AssetState.Skipped(SkipReason.Unsupported)
        // Coins sent to an account whose keys someone else controls are gone.
        if (adapter.accountStatus(address) == ReceiveAccountStatus.ControlledByOthers) {
            return AssetState.Skipped(SkipReason.DestinationNotControlled)
        }
        return balanceQuote(wallet, adapter, address, trx, (confirmed as? Params)?.feeLimit)
    }

    // Like the send screen, a token is signed with the fee limit the user confirmed; a higher one needs a new look.
    private suspend fun balanceQuote(
        wallet: Wallet,
        adapter: BaseTronAdapter,
        address: String,
        trx: Token,
        confirmedLimit: Long?,
    ): Quote {
        val balance = adapter.balanceData.available
        val breakdown = adapter.estimateFee(balance, Address.fromBase58(address)).toTronFeeBreakdown(trx.decimals)
        if (wallet.token != trx) {
            val feeLimit = breakdown.feeLimit ?: return AssetState.Skipped(SkipReason.Error)
            if (confirmedLimit != null && feeLimit > confirmedLimit) return AssetState.Skipped(SkipReason.FeeIncreased)
            val params = Params(confirmedLimit ?: feeLimit)
            return Quote.Ready(wallet, address, balance, breakdown.totalFee, trx, BigDecimal.ZERO, params)
                .tokenQuote(adapter.trxBalanceData.available)
        }
        val amount = balance - breakdown.totalFee
        if (amount.signum() <= 0) return AssetState.Skipped(SkipReason.BelowFee)
        return Quote.Ready(wallet, address, amount, breakdown.totalFee, trx, BigDecimal.ZERO, Params(null))
    }

    // A failed broadcast comes as TransactionMaybeSentException; the kit's own bookkeeping after it may throw too.
    override suspend fun send(quote: Quote.Ready, recorder: SignedTransactionRecorder): SendOutcome {
        val adapter = adapterManager.getAdapterForWallet<BaseTronAdapter>(quote.wallet)
            ?: return AssetState.NotSent(SkipReason.Syncing)
        val feeLimit = requireNotNull(quote.params as? Params).feeLimit
        val result = outcomeOf { adapter.send(quote.amount, Address.fromBase58(quote.address), feeLimit) }
        val failure = result.exceptionOrNull()
        val hash = result.getOrNull() ?: (failure as? TransactionMaybeSentException)?.transactionHash
            ?: return if (failure.isBeforeBroadcast()) {
                refusalOutcome(failure.isInsufficientFunds())
            } else {
                AssetState.Unacknowledged(emptyList())
            }
        locallyCreatedTransactionRepository.markSent(quote.wallet, hash)
        return if (failure == null) AssetState.Sent(listOf(hash)) else AssetState.Unacknowledged(listOf(hash))
    }

    // Building the transaction on the node, signing it, or reaching no node at all: nothing left the device.
    private fun Throwable?.isBeforeBroadcast(): Boolean = this is NodeResponseError ||
        this is TronKit.TransactionError ||
        this is TronSignerNotInitializedException ||
        this is IOException

    // The node refuses to build a transfer the balance it sees cannot pay: nothing was signed.
    private fun Throwable?.isInsufficientFunds(): Boolean =
        this is NodeResponseError && message?.contains(BALANCE_NOT_SUFFICIENT, ignoreCase = true) == true

    private companion object {
        // java-tron TransferActuator: "Validate TransferContract error, balance is not sufficient."
        const val BALANCE_NOT_SUFFICIENT = "balance is not sufficient"
    }
}

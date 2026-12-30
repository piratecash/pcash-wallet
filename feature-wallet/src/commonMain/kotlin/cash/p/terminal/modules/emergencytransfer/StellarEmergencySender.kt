package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.adapters.stellar.BaseStellarAdapter
import cash.p.terminal.core.adapters.stellar.StellarAdapter
import cash.p.terminal.core.adapters.stellar.StellarAssetAdapter
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.withContext
import org.stellar.sdk.exception.BadRequestException
import java.math.BigDecimal

/** XLM above the account's minimum reserve, which stays behind as locked; an asset pays its fee in XLM. */
class StellarEmergencySender(
    private val adapterManager: IAdapterManager,
    private val locallyCreatedTransactionRepository: LocallyCreatedTransactionRepository,
    private val coinManager: ICoinManager,
    private val dispatcherProvider: DispatcherProvider,
) : EmergencyAssetSender {

    override fun supports(wallet: Wallet): Boolean = wallet.token.blockchainType == BlockchainType.Stellar

    override suspend fun quote(wallet: Wallet, address: String, feeLevel: FeeLevel, confirmed: SendParams?): Quote {
        val adapter = adapterManager.getAdapterForWallet<BaseStellarAdapter>(wallet)
            ?: return AssetState.Skipped(SkipReason.Syncing)
        adapter.balanceState.skipReason()?.let { return AssetState.Skipped(it) }
        val xlm = coinManager.feeToken(wallet) ?: return AssetState.Skipped(SkipReason.Unsupported)
        return when (adapter) {
            is StellarAdapter -> nativeQuote(wallet, adapter, address)
            is StellarAssetAdapter -> assetQuote(wallet, adapter, address, xlm)
            else -> AssetState.Skipped(SkipReason.Unsupported)
        }
    }

    // Like the send screen: no pending row, the hash goes to history once it is known.
    override suspend fun send(quote: Quote.Ready, recorder: SignedTransactionRecorder): SendOutcome {
        val adapter = adapterManager.getAdapterForWallet<BaseStellarAdapter>(quote.wallet)
            ?: return AssetState.NotSent(SkipReason.Syncing)
        val result = outcomeOf { adapter.send(quote.amount, quote.address, memo = null) }
        val failure = result.exceptionOrNull()
        val hash = result.getOrNull() ?: (failure as? TransactionMaybeSentException)?.transactionHash
            ?: return if (failure.isUnderfunded()) {
                AssetState.NotSent(SkipReason.InsufficientFunds)
            } else {
                AssetState.Unacknowledged(emptyList())
            }
        locallyCreatedTransactionRepository.markSent(quote.wallet, hash)
        return if (failure == null) AssetState.Sent(listOf(hash)) else AssetState.Unacknowledged(listOf(hash))
    }

    // Horizon's verdict: the payment did not happen (a failed one in a ledger costs only the base fee).
    private fun Throwable?.isUnderfunded(): Boolean {
        val codes = (this as? BadRequestException)?.problem?.extras?.resultCodes ?: return false
        return codes.transactionResultCode == TX_INSUFFICIENT_BALANCE ||
            OP_UNDERFUNDED in codes.operationsResultCodes.orEmpty()
    }

    private suspend fun nativeQuote(wallet: Wallet, adapter: StellarAdapter, address: String): Quote {
        val balance = adapter.balanceData
        val amount = adapter.maxSpendableBalance
        if (amount.signum() <= 0) {
            val spendable = balance.available.max(BigDecimal.ZERO)
            return nothingToSend(spendable, balance.minimumBalance, SkipReason.NetworkReserve)
        }
        val minimum = adapter.getMinimumSendAmount(address)
        if (minimum != null && amount < minimum) return AssetState.Skipped(SkipReason.BelowFee)
        return Quote.Ready(wallet, address, amount, adapter.sendFee, wallet.token, balance.minimumBalance, NoSendParams)
    }

    private suspend fun assetQuote(wallet: Wallet, adapter: StellarAssetAdapter, address: String, xlm: Token): Quote {
        try {
            withContext(dispatcherProvider.io) { adapter.validate(address) }
        } catch (_: StellarAssetAdapter.NoTrustlineError) {
            return AssetState.Skipped(SkipReason.Unsupported)
        }
        val balance = adapter.balanceData.available
        return Quote.Ready(wallet, address, balance, adapter.sendFee, xlm, BigDecimal.ZERO, NoSendParams)
            .tokenQuote(adapter.nativeBalanceData.available)
    }

    private companion object {
        const val TX_INSUFFICIENT_BALANCE = "tx_insufficient_balance"
        const val OP_UNDERFUNDED = "op_underfunded"
    }
}

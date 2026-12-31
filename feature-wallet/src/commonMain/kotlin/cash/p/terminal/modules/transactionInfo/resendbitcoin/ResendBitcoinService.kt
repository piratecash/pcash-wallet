package cash.p.terminal.modules.transactionInfo.resendbitcoin

import cash.p.terminal.core.IFeeRateProvider
import cash.p.terminal.core.adapters.BitcoinBaseAdapter
import cash.p.terminal.core.providers.FeeRates
import cash.p.terminal.core.providers.feeRatesAttempts
import cash.p.terminal.core.usecase.IsSwapPaymentUseCase
import cash.p.terminal.core.usecase.RecordBitcoinReplacementUseCase
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.bitcoincore.extensions.toReversedHex
import io.horizontalsystems.bitcoincore.models.FeeRate
import io.horizontalsystems.bitcoincore.rbf.ReplacementTransaction
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** Prices, builds and sends a faster replacement of [transactionRecord]. */
class ResendBitcoinService(
    private val transactionRecord: BitcoinTransactionRecord,
    private val adapter: BitcoinBaseAdapter,
    private val feeRateProvider: IFeeRateProvider,
    private val isSwapPayment: IsSwapPaymentUseCase,
    private val offlineOperationGate: OfflineOperationGate,
    private val recordBitcoinReplacement: RecordBitcoinReplacementUseCase,
    private val dispatcherProvider: DispatcherProvider,
) {
    val wallet: Wallet get() = adapter.wallet
    val feeRateChangeable: Boolean get() = feeRateProvider.feeRateChangeable

    /** A swap provider expects the exact amount. */
    suspend fun canReduceRecipient(): Boolean = !isSwapPayment(transactionRecord)

    suspend fun minFeeRate(): FeeRate = withContext(dispatcherProvider.io) {
        adapter.minSpeedUpFeeRate(transactionRecord.transactionHash)
    }

    fun networkFeeRates(): Flow<FeeRates?> = feeRateProvider.feeRatesAttempts(dispatcherProvider.io)

    suspend fun build(
        feeRate: FeeRate,
        reduceRecipient: Boolean,
    ): Pair<ReplacementTransaction, BitcoinTransactionRecord> = withContext(dispatcherProvider.io) {
        adapter.speedUpTransaction(transactionRecord.transactionHash, feeRate, reduceRecipient)
    }

    suspend fun send(replacement: ReplacementTransaction): SendResult = withContext(dispatcherProvider.io) {
        offlineOperationGate.requireOnline(wallet)

        val fullTransaction = adapter.send(replacement)
        recordBitcoinReplacement(wallet.account.id, wallet.token.blockchainType.uid, transactionRecord, fullTransaction)
        val txHash = fullTransaction.header.uid

        val isQueued = adapter.isTransactionInSendQueue(fullTransaction.header.hash.toReversedHex())
        if (isQueued) SendResult.SentButQueued(txHash) else SendResult.Sent(txHash)
    }
}

package cash.p.terminal.core.usecase

import cash.p.terminal.core.adapters.BitcoinReplacementRegistry
import cash.p.terminal.core.storage.PendingMultiSwapStorage
import cash.p.terminal.entities.PendingMultiSwap
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.modules.transactions.SwapProviderRecordResolver
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/** A swap provider expects exactly the agreed amount, so such a payment must not be reduced. */
class IsSwapPaymentUseCase(
    private val swapProviderRecordResolver: SwapProviderRecordResolver,
    private val pendingMultiSwapStorage: PendingMultiSwapStorage,
    private val replacementRegistry: BitcoinReplacementRegistry,
    private val dispatcherProvider: DispatcherProvider,
) {
    private val logger = Logger.withTag("IsSwapPayment")

    /** A failed lookup counts as a swap: refusing to speed up is safer than underpaying the provider. */
    suspend operator fun invoke(record: BitcoinTransactionRecord): Boolean = withContext(dispatcherProvider.io) {
        try {
            swapProviderRecordResolver.find(record) != null || isMultiSwapPayment(record)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Swap lookup failed" }
            true
        }
    }

    private suspend fun isMultiSwapPayment(record: BitcoinTransactionRecord): Boolean {
        val accountId = record.source.account.id
        val chain = replacementRegistry.chainOf(accountId, record.blockchainType.uid, record.transactionHash)
        val uids = chain?.uids.orEmpty() + record.uid
        return pendingMultiSwapStorage.getAllOnceByAccountId(accountId).any { swap ->
            swap.paymentRecordUids().any { it in uids }
        }
    }

    private fun PendingMultiSwap.paymentRecordUids() =
        listOfNotNull(leg1TransactionId, leg1InfoRecordUid, leg2TransactionId)
}

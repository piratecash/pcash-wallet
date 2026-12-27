package cash.p.terminal.modules.walletconnect.request.sendtransaction

import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.core.managers.EvmSyncSourceManager
import cash.p.terminal.modules.walletconnect.storage.WalletConnectSentTransaction
import cash.p.terminal.network.binance.api.EthereumRpcApi
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.models.DefaultBlockParameter
import io.horizontalsystems.ethereumkit.models.RpcSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.rx2.await

/** Asks the node what became of a recorded transaction, before anything is signed again. */
class WCSentTransactionStatusProvider(
    private val ethereumRpcApi: EthereumRpcApi,
    private val evmSyncSourceManager: EvmSyncSourceManager,
) {
    enum class Status { Sent, NotSent, Unknown }

    private val logger = Logger.withTag("WCSentTransactionStatusProvider")

    suspend fun getStatus(transaction: WalletConnectSentTransaction, evmKitWrapper: EvmKitWrapper): Status =
        when (isFound(transaction.txHash, evmKitWrapper.blockchainType)) {
            true -> Status.Sent
            // Another transaction may have taken the nonce, or this node may not know ours yet.
            false -> if (isNonceUsed(transaction.nonce, evmKitWrapper)) Status.Unknown else Status.NotSent
            null -> Status.Unknown
        }

    private suspend fun isNonceUsed(nonce: Long, evmKitWrapper: EvmKitWrapper): Boolean =
        evmKitWrapper.evmKit.getNonce(DefaultBlockParameter.Latest).await() > nonce

    /** Null when no node gave a conclusive answer. One node may not know what another has accepted. */
    private suspend fun isFound(txHash: String, blockchainType: BlockchainType): Boolean? {
        val rpcSource = evmSyncSourceManager.getHttpSyncSource(blockchainType)?.rpcSource as? RpcSource.Http
        var found: Boolean? = null
        for (uri in rpcSource?.uris.orEmpty()) {
            found = isFound(txHash, uri.toString(), rpcSource?.auth) ?: found
            if (found == true) break
        }
        return found
    }

    private suspend fun isFound(txHash: String, rpcUrl: String, auth: String?): Boolean? = try {
        val transaction = ethereumRpcApi.transactionByHash(rpcUrl, txHash, auth)
        when {
            transaction == null -> null
            !transaction.found -> false
            transaction.hash.equals(txHash, ignoreCase = true) -> true
            else -> null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.w { "Transaction lookup failed: ${e::class.simpleName}" }
        null
    }
}

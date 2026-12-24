package cash.p.terminal.modules.walletconnect.storage

import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.core.storage.forEachAccount
import cash.p.terminal.entities.SyncerState
import cash.p.terminal.modules.walletconnect.request.WCRequest
import kotlin.time.Clock

/** Throws while the account's store is closed: an unreadable record must never pass for an absent one. */
class WCSentTransactionStorage(private val router: StorageRouter) {

    fun find(request: WCRequest): WalletConnectSentTransaction? =
        dao(request.ownerAccountId).getSentTransaction(request.topic, request.id)

    fun getAll(accountId: String): List<WalletConnectSentTransaction> = dao(accountId).getSentTransactions(accountId)

    fun insert(transaction: WalletConnectSentTransaction) =
        dao(transaction.accountId).insertSentTransaction(transaction)

    fun setBroadcastAccepted(request: WCRequest) =
        dao(request.ownerAccountId).setBroadcastAccepted(request.topic, request.id)

    fun delete(accountId: String, transactions: List<WalletConnectSentTransaction>) =
        dao(accountId).deleteSentTransactions(transactions)

    fun deleteAll(accountId: String) = router.forEachAccount { wcSessionDao().deleteSentTransactions(accountId) }

    /** When this version, the first one that records transactions, was started for the first time. */
    fun firstStartMillis(): Long {
        val dao = router.shared.syncerStateDao()
        return dao.get(FIRST_START_KEY)?.value?.toLongOrNull()
            ?: Clock.System.now().toEpochMilliseconds().also { dao.insert(SyncerState(FIRST_START_KEY, "$it")) }
    }

    /** The previous version may have sent the transaction of such a request without leaving a record. */
    fun isFromPreviousVersion(request: WCRequest): Boolean {
        // The SDK does not keep the time of arrival, but JSON-RPC ids start with the time of creation.
        val id = request.id.toString()
        return id.length >= MILLIS_LENGTH && id.take(MILLIS_LENGTH).toLong() < firstStartMillis()
    }

    private fun dao(accountId: String): WCSessionDao =
        checkNotNull(router.account(accountId)) { "The account's store is closed" }.wcSessionDao()

    private companion object {
        const val FIRST_START_KEY = "wallet-connect-sent-transactions-first-start"
        const val MILLIS_LENGTH = 13
    }
}

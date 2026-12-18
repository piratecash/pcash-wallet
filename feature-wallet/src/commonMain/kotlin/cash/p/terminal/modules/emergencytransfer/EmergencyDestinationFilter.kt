package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.sameKeysAs
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.withContext

class EmergencyDestinationFilter(
    private val accountManager: IAccountManager,
    private val storageRouter: StorageRouter,
    private val dispatcherProvider: DispatcherProvider,
) {

    /** Own accounts of the same level that hold other keys and can sign. */
    suspend fun destinations(source: Account): List<Account> {
        val level = storageRouter.storedLevel(source.id, dispatcherProvider) ?: return emptyList()
        return accountManager.accounts.filter {
            it.id != source.id &&
                it.canTakePartInEmergencyTransfer &&
                !it.type.sameKeysAs(source.type) &&
                storageRouter.storedLevel(it.id, dispatcherProvider) == level
        }
    }
}

/** The level storage holds now: a duress change does not refresh the cached [Account.level]. */
internal suspend fun StorageRouter.storedLevel(accountId: String, dispatcherProvider: DispatcherProvider): Int? =
    withContext(dispatcherProvider.io) { levelOf(accountId) }

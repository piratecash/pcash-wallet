package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.entities.EmergencyTransferWithDetails
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

data class EmergencyTransferBanner(
    val destinationAccountId: String,
    val transferId: String,
    val status: Status,
    val assetCount: Int,
) {
    enum class Status { Confirming, NotTransferred }
}

/** The active account's newest shown transfer that still waits for confirmation or has something left. */
class EmergencyTransferBannerProvider(
    private val accountManager: IAccountManager,
    private val storage: EmergencyTransferStorage,
    private val dispatcherProvider: DispatcherProvider,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(): Flow<EmergencyTransferBanner?> = accountManager.activeAccountStateFlow
        .flatMapLatest { state ->
            val accountId = (state as? ActiveAccountState.ActiveAccount)?.account?.id
            if (accountId == null) flowOf(null) else observe(accountId)
        }
        .distinctUntilChanged()
        .flowOn(dispatcherProvider.io)

    // An import emits only the imported accounts: the flow says when to look, the manager what is there.
    private fun observe(activeAccountId: String): Flow<EmergencyTransferBanner?> = combine(
        storage.observeInvolving(activeAccountId),
        accountManager.accountsFlow.map { }.onStart { emit(Unit) },
    ) { records, _ ->
        val visibleAccountIds = accountManager.accounts.mapTo(mutableSetOf(), Account::id)
        records.filter { it.isShownFor(activeAccountId, visibleAccountIds) }
            .sortedByDescending { it.transfer.createdAt }
            .firstNotNullOfOrNull { it.banner() }
    }
}

internal fun EmergencyTransferWithDetails.banner(): EmergencyTransferBanner? {
    val waiting = waitingTokenIds().size
    val remaining = assets.count { isRemaining(it) }
    val (status, count) = when {
        waiting > 0 -> EmergencyTransferBanner.Status.Confirming to waiting
        remaining > 0 -> EmergencyTransferBanner.Status.NotTransferred to remaining
        else -> return null
    }
    return EmergencyTransferBanner(transfer.accountId, transfer.id, status, count)
}

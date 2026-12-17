package cash.p.terminal.core.managers

import cash.p.terminal.core.nft.NftCollectionPrefsRepository
import cash.p.terminal.core.storage.ExcludedFromTotalWalletStorage
import cash.p.terminal.core.storage.NftItemStorage
import cash.p.terminal.core.usecase.OfflineModeUseCase
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferStorage
import kotlinx.coroutines.CancellationException
import co.touchlab.kermit.Logger

private val logger = Logger.withTag("AccountStorageCleaner")

/** App-database rows keyed by account id, wiped together when accounts are deleted. */
class AccountStorageCleaner(
    private val locallyCreatedTransactionRepository: LocallyCreatedTransactionRepository,
    private val offlineModeUseCase: OfflineModeUseCase,
    private val nftItemStorage: NftItemStorage,
    private val nftCollectionPrefsRepository: NftCollectionPrefsRepository,
    private val emergencyTransferStorage: EmergencyTransferStorage,
    private val excludedFromTotalWalletStorage: ExcludedFromTotalWalletStorage,
) {
    /**
     * Every table is attempted, but the first failure is rethrown: the caller drops its
     * deleted-account records only on success, and those records are the retry list.
     */
    suspend fun clearAccounts(accountIds: List<String>) {
        val failures = listOfNotNull(
            failureOf("locally created transactions") {
                locallyCreatedTransactionRepository.deleteByAccountIds(accountIds)
            },
            failureOf("offline mode rows") {
                offlineModeUseCase.forgetAccounts(accountIds)
            },
            failureOf("nft items") {
                nftItemStorage.deleteByAccountIds(accountIds)
            },
            failureOf("nft collection prefs") {
                nftCollectionPrefsRepository.deleteByAccountIds(accountIds)
            },
            failureOf("emergency transfers") {
                emergencyTransferStorage.deleteByAccountIds(accountIds)
            },
            failureOf("excluded from total wallets") {
                excludedFromTotalWalletStorage.deleteByAccountIds(accountIds)
            },
        )
        failures.firstOrNull()?.let { throw it }
    }

    /** One failing table must not stop the others from being attempted. */
    private suspend fun failureOf(what: String, block: suspend () -> Unit): Exception? = try {
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.e(e) { "Failed to clear $what of deleted accounts" }
        e
    }
}

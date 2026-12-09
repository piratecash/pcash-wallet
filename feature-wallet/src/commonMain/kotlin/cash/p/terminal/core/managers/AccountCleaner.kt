package cash.p.terminal.core.managers

import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.domain.usecase.ClearZCashWalletDataUseCase
import cash.p.terminal.domain.usecase.ZcashEraseResult
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountCleaner
import cash.p.terminal.wallet.AccountDeletionPreflight
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAccountsStorage
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.isLitecoinMweb
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.useCases.IRemoveMoneroWalletFilesUseCase
import io.horizontalsystems.core.entities.BlockchainType

@Suppress("LongParameterList")
class AccountCleaner(
    private val clearZCashWalletDataUseCase: ClearZCashWalletDataUseCase,
    private val removeMoneroWalletFilesUseCase: IRemoveMoneroWalletFilesUseCase,
    private val accountManager: IAccountManager,
    private val adapterManager: IAdapterManager,
    private val walletManager: IWalletManager,
    private val router: StorageRouter,
    private val platformAccountDataCleaner: PlatformAccountDataCleaner,
    private val accountStorageCleaner: AccountStorageCleaner,
    private val bitcoinKitDatabaseManager: BitcoinKitDatabaseManager,
    private val solanaKitManager: SolanaKitManager,
    private val stellarKitManager: StellarKitManager,
    private val tonKitManager: TonKitManager,
    private val tronKitManager: TronKitManager,
    private val thorchainKitManagers: ThorchainKitManagers,
    private val evmBlockchainManager: EvmBlockchainManager,
    private val deletionPreflight: AccountDeletionPreflight,
    private val accountsStorage: IAccountsStorage,
) : IAccountCleaner {

    /** Storage rows go last: their failure must reach the caller without skipping the wipes above. */
    override suspend fun clearAccounts(accountIds: List<String>) {
        deletionPreflight.cleanupDeleted(accountIds)
        adapterManager.stopAdapters(accountIds)
        accountIds.forEach { clearAccount(it) }
        accountStorageCleaner.clearAccounts(accountIds)
    }

    private suspend fun clearAccount(accountId: String) {
        // Before the shared database key is removed with the bitcoin-kit data.
        thorchainKitManagers.clear(accountId)
        bitcoinKitDatabaseManager.clear(accountId)
        evmBlockchainManager.clear(accountId)
        clearWalletDataForBlockchainIfInactive(accountId, BlockchainType.Monero)
        clearWalletDataForBlockchainIfInactive(accountId, BlockchainType.Zcash)
        solanaKitManager.clear(accountId)
        tronKitManager.clear(accountId)
        stellarKitManager.clear(accountId)
        tonKitManager.clear(accountId)
        platformAccountDataCleaner.clear(accountId)
    }

    /**
     * Clear wallet data for tokens where birthday height can change.
     */
    override suspend fun clearWalletForAccount(accountId: String, token: Token): Boolean {
        if (token.isLitecoinMweb) {
            resetLitecoinMwebRestoreData(accountId)
            return true
        }

        if (isWalletActive(accountId, token)) return true
        if (token.blockchainType != BlockchainType.Monero) {
            return clearWalletData(accountId, token.blockchainType, accountDeleted = false)
        }

        val account = liveOrStoredAccount(accountId) ?: return true
        // Only its device can recreate a device wallet: RescanMoneroUseCase applies its height instead.
        if (account.type !is AccountType.HardwareDevice) clearMoneroWalletData(account)
        return true
    }

    /**
     * Called after an accepted MWEB birthday-height change. Active Litecoin
     * adapters are stopped first because public-send daemon ownership can live
     * in either public LTC or MWEB adapter instances.
     */
    private suspend fun resetLitecoinMwebRestoreData(accountId: String) {
        if (isWalletActive(accountId, BlockchainType.Litecoin)) {
            adapterManager.stopAdapters(listOf(accountId), BlockchainType.Litecoin)
        }
        bitcoinKitDatabaseManager.clearMweb(accountId)
    }

    /** Account deletion only. */
    private suspend fun clearWalletDataForBlockchainIfInactive(
        accountId: String,
        blockchainType: BlockchainType
    ) {
        if (isWalletActive(accountId, blockchainType)) return
        clearWalletData(accountId, blockchainType, accountDeleted = true)
    }

    private suspend fun clearWalletData(
        accountId: String,
        blockchainType: BlockchainType,
        accountDeleted: Boolean,
    ): Boolean {
        when (blockchainType) {
            is BlockchainType.Zcash ->
                return clearZCashWalletDataUseCase.invoke(accountId, eraseIssuedAddresses = accountDeleted) !=
                    ZcashEraseResult.NONE
            is BlockchainType.Monero -> liveOrStoredAccount(accountId)?.let { clearMoneroWalletData(it) }
            else -> Unit
        }
        return true
    }

    // A tombstoned account is no longer in the live cache.
    private fun liveOrStoredAccount(accountId: String): Account? =
        accountManager.account(accountId) ?: accountsStorage.loadAccount(accountId)

    private suspend fun clearMoneroWalletData(account: Account) {
        removeMoneroWalletFilesUseCase(account)
        router.account(account.id)?.moneroFileDao()?.deleteAssociatedRecord(account.id)
    }

    private fun isWalletActive(accountId: String, token: Token): Boolean {
        return isWalletActive(accountId, token.blockchainType, token.type)
    }

    private fun isWalletActive(
        accountId: String,
        blockchainType: BlockchainType,
        tokenType: TokenType? = null
    ): Boolean {
        return walletManager.activeWallets.any {
            it.account.id == accountId &&
                it.token.blockchainType == blockchainType &&
                (tokenType == null || it.token.type == tokenType)
        }
    }

    override suspend fun clearWalletForCurrentAccount(token: Token) {
        accountManager.activeAccount?.let {
            clearWalletForAccount(it.id, token)
        }
    }
}

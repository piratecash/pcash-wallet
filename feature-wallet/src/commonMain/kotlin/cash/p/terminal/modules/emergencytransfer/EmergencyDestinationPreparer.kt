package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.IAccountFactory
import cash.p.terminal.core.managers.RestoreSettingsManager
import cash.p.terminal.core.providers.PredefinedBlockchainSettingsProvider
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.modules.createaccount.CreateMnemonicAccountUseCase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IWalletStorage
import cash.p.terminal.wallet.SeedAccountType
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.hdwalletkit.Language

/** Everything the destination needs before the first send: the account itself, its wallets, its restore points. */
class EmergencyDestinationPreparer(
    private val createAccountUseCase: CreateMnemonicAccountUseCase,
    private val accountFactory: IAccountFactory,
    private val walletUseCase: WalletUseCase,
    private val walletStorage: IWalletStorage,
    private val restoreSettingsManager: RestoreSettingsManager,
    private val predefinedBlockchainSettingsProvider: PredefinedBlockchainSettingsProvider,
    private val storageRouter: StorageRouter,
    private val dispatcherProvider: DispatcherProvider,
) {

    /** Kept in memory until the user confirms: a cancelled flow leaves no account behind. Null: source not stored. */
    suspend fun newAccount(source: Account): Account? {
        val level = storageRouter.storedLevel(source.id, dispatcherProvider) ?: return null
        return createAccountUseCase.account(
            name = accountFactory.getNextAccountName(),
            type = createAccountUseCase.mnemonic(NEW_ACCOUNT_WORDS, Language.English, passphrase = ""),
        ).copy(level = level)
    }

    suspend fun prepare(plan: EmergencyTransferPlan) {
        val destination = plan.destination
        if (plan.isNewDestination) save(destination)
        val tokens = plan.assets.filter { it.state is AssetState.Planned }.mapNotNull { it.destinationToken }
        val enabled = walletStorage.wallets(destination).map { it.token }.toSet()
        val missing = tokens.toSet() - enabled
        if (missing.isNotEmpty()) walletUseCase.createWallets(destination, missing)
        if (tokens.any { it.blockchainType == BlockchainType.Monero }) ensureMoneroRestoreHeight(destination)
    }

    // A new store opens at the session's root level: it must move to the source's level, or that PIN will not see it.
    private fun save(destination: Account) {
        createAccountUseCase.save(destination, updateActive = false)
        if (storageRouter.levelOf(destination.id) != destination.level) {
            storageRouter.setLevel(listOf(destination.id), destination.level)
        }
    }

    // Without files or a birthday the destination would scan Monero only from the day it is first opened.
    private suspend fun ensureMoneroRestoreHeight(destination: Account) {
        if (destination.type !is SeedAccountType) return
        if (storageRouter.account(destination.id)?.moneroFileDao()?.getAssociatedRecord(destination.id) != null) return
        if (restoreSettingsManager.settings(destination, BlockchainType.Monero).birthdayHeight != null) return
        predefinedBlockchainSettingsProvider.prepareNew(destination, BlockchainType.Monero)
    }

    private companion object {
        const val NEW_ACCOUNT_WORDS = 12
    }
}

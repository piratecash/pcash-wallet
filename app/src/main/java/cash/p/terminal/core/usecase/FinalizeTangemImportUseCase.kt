package cash.p.terminal.core.usecase

import cash.p.terminal.core.IAccountFactory
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.WalletActivator
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.tangem.domain.TangemConfig
import cash.p.terminal.tangem.domain.model.ScanResponse
import cash.p.terminal.tangem.domain.totalSignedHashes
import cash.p.terminal.tangem.domain.usecase.BuildHardwarePublicKeyUseCase
import cash.p.terminal.tangem.domain.usecase.IClearPendingTangemImportUseCase
import cash.p.terminal.tangem.domain.usecase.IFinalizeTangemImportUseCase
import cash.p.terminal.tangem.domain.usecase.Step4WalletSnapshot
import cash.p.terminal.tangem.domain.usecase.TangemImportFinalizeResult
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountCleaner
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IHardwarePublicKeyStorage
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.tokenQueryId
import co.touchlab.kermit.Logger
import com.tangem.common.extensions.toHexString
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

private val logger = Logger.withTag("FinalizeTangemImport")

data class FinalizeTangemImportPersistence(
    val hardwarePublicKeyStorage: IHardwarePublicKeyStorage,
    val storageRouter: StorageRouter,
    val offlineModeManager: OfflineModeManager,
    val accountCleaner: IAccountCleaner,
)

class FinalizeTangemImportUseCase(
    private val accountManager: IAccountManager,
    private val accountFactory: IAccountFactory,
    private val walletManager: IWalletManager,
    private val walletFactory: WalletFactory,
    private val walletActivator: WalletActivator,
    private val persistence: FinalizeTangemImportPersistence,
    private val clearPendingTangemImportUseCase: IClearPendingTangemImportUseCase,
    private val buildHardwarePublicKeyUseCase: BuildHardwarePublicKeyUseCase,
    private val dispatcherProvider: DispatcherProvider,
) : IFinalizeTangemImportUseCase {

    override suspend fun finalize(
        sourceAccountId: String,
        scanResponse: ScanResponse,
        verifiedBackupCardsCount: Int,
        snapshot: Step4WalletSnapshot,
        deleteSourceWallet: Boolean,
    ): TangemImportFinalizeResult = withContext(dispatcherProvider.io) {
        executeFinalize(sourceAccountId, scanResponse, verifiedBackupCardsCount, snapshot, deleteSourceWallet)
    }

    private suspend fun executeFinalize(
        sourceAccountId: String,
        scanResponse: ScanResponse,
        verifiedBackupCardsCount: Int,
        snapshot: Step4WalletSnapshot,
        deleteSourceWallet: Boolean,
    ): TangemImportFinalizeResult = try {
        performFinalize(sourceAccountId, scanResponse, verifiedBackupCardsCount, snapshot, deleteSourceWallet)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.w(e) { "Failed to finalize Tangem import for $sourceAccountId" }
        TangemImportFinalizeResult.Failure(e.message)
    }

    private suspend fun performFinalize(
        sourceAccountId: String,
        scanResponse: ScanResponse,
        verifiedBackupCardsCount: Int,
        snapshot: Step4WalletSnapshot,
        deleteSourceWallet: Boolean,
    ): TangemImportFinalizeResult {
        val sourceAccount = accountManager.account(sourceAccountId)
            ?: return TangemImportFinalizeResult.Failure("Source account not found")
        val initialVisibleLevel = accountManager.visibleAccounts?.level
        val persistedLevel = persistence.storageRouter.levelOf(sourceAccount.id) ?: sourceAccount.level
        val currentWallets = walletManager.getWallets(sourceAccount)
        val (unsupportedWallets, supportedWallets) = currentWallets.partition {
            TangemConfig.isExcludedForSoftwareImport(it.token)
        }

        if (deleteSourceWallet && !hasReviewedUnsupportedAssets(unsupportedWallets.map { it.tokenQueryId }, snapshot)) {
            return TangemImportFinalizeResult.UnsupportedAssetsChanged
        }

        val currentSupportedTokens = supportedWallets.map { it.token }
        val useDefaultTokens = currentSupportedTokens.isEmpty()
        if (!useDefaultTokens && !hasVerifiedSupportedTargets(currentSupportedTokens, snapshot)) {
            return TangemImportFinalizeResult.SupportedChainsChanged
        }
        val keyQueries = normalizeKeyQueries(
            if (useDefaultTokens) TangemConfig.getDefaultTokens else currentSupportedTokens.map { it.tokenQuery },
        )
        val newAccount = createHardwareAccount(sourceAccount, scanResponse, verifiedBackupCardsCount, persistedLevel)
        val publicKeys = buildHardwarePublicKeyUseCase(scanResponse, newAccount.id, keyQueries)

        if (!hasAllRequiredKeys(keyQueries, publicKeys)) {
            return TangemImportFinalizeResult.SupportedChainsChanged
        }

        val existingHardwareAccount = findVerifiedExistingHardwareAccount(
            scanResponse = scanResponse,
            verifiedBackupCardsCount = verifiedBackupCardsCount,
            expectedPublicKeys = publicKeys,
        )
        if (existingHardwareAccount != null) {
            return activateExistingAndFinish(
                sourceAccountId = sourceAccount.id,
                expectedSessionLevel = initialVisibleLevel,
                existingAccountId = existingHardwareAccount.id,
                deleteSourceWallet = deleteSourceWallet,
            )
        }

        val persisted = persistAndActivate(
            sourceAccountId = sourceAccount.id,
            expectedSessionLevel = initialVisibleLevel,
            newAccount = newAccount,
            publicKeys = publicKeys,
            supportedTokens = currentSupportedTokens,
            useDefaultTokens = useDefaultTokens,
            pausedBlockchains = pausedBlockchainsOf(sourceAccount.id),
        )
        return persisted ?: completeAfterActivation(sourceAccount.id, deleteSourceWallet)
    }

    private suspend fun activateExistingAndFinish(
        sourceAccountId: String,
        expectedSessionLevel: Int?,
        existingAccountId: String,
        deleteSourceWallet: Boolean,
    ): TangemImportFinalizeResult {
        if (!isSourceVisibleAtLevel(sourceAccountId, expectedSessionLevel)) {
            return TangemImportFinalizeResult.Failure("Source account is no longer available")
        }
        accountManager.setActiveAccountId(existingAccountId)
        return completeAfterActivation(sourceAccountId, deleteSourceWallet)
    }

    private suspend fun completeAfterActivation(
        sourceAccountId: String,
        deleteSourceWallet: Boolean,
    ): TangemImportFinalizeResult {
        clearPendingSafely(sourceAccountId)
        return deleteSourceIfRequested(sourceAccountId, deleteSourceWallet)
    }

    private suspend fun clearPendingSafely(sourceAccountId: String) {
        try {
            clearPendingTangemImportUseCase.clear(sourceAccountId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Failed to clear pending Tangem import after activation for $sourceAccountId" }
        }
    }

    private fun hasReviewedUnsupportedAssets(
        currentUnsupportedIds: List<String>,
        snapshot: Step4WalletSnapshot,
    ): Boolean = currentUnsupportedIds.all { it in snapshot.unsupportedTokenQueryIds }

    private fun hasVerifiedSupportedTargets(
        supportedTokens: List<Token>,
        snapshot: Step4WalletSnapshot,
    ): Boolean = normalizeVerificationTargets(supportedTokens.map { it.tokenQuery })
        .all { it in snapshot.verificationTargets }

    private fun createHardwareAccount(
        sourceAccount: Account,
        scanResponse: ScanResponse,
        verifiedBackupCardsCount: Int,
        persistedLevel: Int,
    ): Account {
        val accountType = AccountType.HardwareCard(
            cardId = scanResponse.card.cardId,
            backupCardsCount = verifiedBackupCardsCount,
            walletPublicKey = scanResponse.card.cardPublicKey.toHexString(),
            signedHashes = scanResponse.card.totalSignedHashes(),
        )
        return accountFactory.account(
            name = sourceAccount.name,
            type = accountType,
            origin = AccountOrigin.Restored,
            backedUp = false,
            fileBackedUp = false,
        ).copy(level = persistedLevel)
    }

    private fun hasAllRequiredKeys(
        keyQueries: List<TokenQuery>,
        publicKeys: List<HardwarePublicKey>,
    ): Boolean {
        val builtQueries = publicKeys
            .map { TokenQuery(BlockchainType.fromUid(it.blockchainType), it.tokenType) }
            .toSet()
        return keyQueries.all { it in builtQueries }
    }

    private fun pausedBlockchainsOf(accountId: String): List<BlockchainType> =
        persistence.offlineModeManager.stateFlow.value
            .filter { (key, row) -> key.accountId == accountId && row.offline }
            .map { (key, _) -> key.blockchainType }

    private suspend fun findVerifiedExistingHardwareAccount(
        scanResponse: ScanResponse,
        verifiedBackupCardsCount: Int,
        expectedPublicKeys: List<HardwarePublicKey>,
    ): Account? {
        val cardPublicKeyHex = scanResponse.card.cardPublicKey.toHexString()
        val candidate = accountManager.accounts.firstOrNull { account ->
            val hw = account.type as? AccountType.HardwareCard ?: return@firstOrNull false
            hw.cardId == scanResponse.card.cardId &&
                hw.walletPublicKey == cardPublicKeyHex &&
                hw.backupCardsCount == verifiedBackupCardsCount
        } ?: return null
        if (walletManager.getWallets(candidate).isEmpty()) return null
        val allKeysMatch = expectedPublicKeys.all { expected ->
            val stored = persistence.hardwarePublicKeyStorage.getKey(
                accountId = candidate.id,
                blockchainType = BlockchainType.fromUid(expected.blockchainType),
                tokenType = expected.tokenType,
            )
            stored != null &&
                stored.key.value == expected.key.value &&
                stored.derivationPath == expected.derivationPath
        }
        return candidate.takeIf { allKeysMatch }
    }

    private fun isSourceVisibleAtLevel(sourceAccountId: String, expectedSessionLevel: Int?): Boolean {
        val visible = accountManager.visibleAccounts ?: return accountManager.account(sourceAccountId) != null
        val levelMatches = expectedSessionLevel == null || visible.level == expectedSessionLevel
        return levelMatches && sourceAccountId in visible.accountIds
    }

    private suspend fun persistAndActivate(
        sourceAccountId: String,
        expectedSessionLevel: Int?,
        newAccount: Account,
        publicKeys: List<HardwarePublicKey>,
        supportedTokens: List<Token>,
        useDefaultTokens: Boolean,
        pausedBlockchains: List<BlockchainType>,
    ): TangemImportFinalizeResult.Failure? {
        if (!isSourceVisibleAtLevel(sourceAccountId, expectedSessionLevel)) {
            return TangemImportFinalizeResult.Failure("Source account is no longer available")
        }
        var accountSaved = false
        return try {
            accountManager.save(account = newAccount, updateActive = false)
            accountSaved = true
            if (!isSourceVisibleAtLevel(sourceAccountId, expectedSessionLevel)) {
                rollbackNewAccount(newAccount.id)
                return TangemImportFinalizeResult.Failure("Source account is no longer available")
            }
            persistence.hardwarePublicKeyStorage.save(publicKeys)
            persistWallets(newAccount, publicKeys, supportedTokens, useDefaultTokens)
            // Copy paused chains before activating so new adapters never start online.
            pausedBlockchains.forEach { blockchainType ->
                persistence.offlineModeManager.persistAndPublish(newAccount.id, blockchainType, offline = true)
            }
            if (!isSourceVisibleAtLevel(sourceAccountId, expectedSessionLevel)) {
                rollbackNewAccount(newAccount.id)
                return TangemImportFinalizeResult.Failure("Source account is no longer available")
            }
            accountManager.setActiveAccountId(newAccount.id)
            if (!isSourceVisibleAtLevel(sourceAccountId, expectedSessionLevel)) {
                rollbackNewAccount(newAccount.id)
                return TangemImportFinalizeResult.Failure("Source account is no longer available")
            }
            null
        } catch (e: CancellationException) {
            if (accountSaved) withContext(NonCancellable) { rollbackNewAccount(newAccount.id) }
            throw e
        } catch (e: Exception) {
            if (accountSaved) rollbackNewAccount(newAccount.id)
            logger.w(e) { "Failed to persist Tangem import account ${newAccount.id}" }
            TangemImportFinalizeResult.Failure(e.message)
        }
    }

    private suspend fun persistWallets(
        newAccount: Account,
        publicKeys: List<HardwarePublicKey>,
        supportedTokens: List<Token>,
        useDefaultTokens: Boolean,
    ) {
        if (useDefaultTokens) {
            walletActivator.activateWalletsSuspended(newAccount, TangemConfig.getDefaultTokens)
            return
        }
        val keysByQuery = publicKeys.associateBy {
            TokenQuery(BlockchainType.fromUid(it.blockchainType), it.tokenType)
        }
        val newWallets = supportedTokens.mapNotNull { token ->
            val keyQuery = normalizeKeyQueries(listOf(token.tokenQuery)).first()
            walletFactory.create(token, newAccount, keysByQuery[keyQuery])
        }
        walletManager.saveSuspended(newWallets)
    }

    private suspend fun rollbackNewAccount(newAccountId: String) {
        try {
            accountManager.delete(newAccountId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Failed to roll back hardware account $newAccountId" }
        }
        try {
            persistence.offlineModeManager.forgetAccounts(listOf(newAccountId))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Failed to forget offline rows for rolled-back account $newAccountId" }
        }
    }

    private suspend fun deleteSourceIfRequested(
        sourceAccountId: String,
        deleteSourceWallet: Boolean,
    ): TangemImportFinalizeResult {
        if (!deleteSourceWallet) return TangemImportFinalizeResult.Success
        return try {
            accountManager.delete(sourceAccountId)
            if (purgeSourceTombstone(sourceAccountId)) {
                TangemImportFinalizeResult.Success
            } else {
                TangemImportFinalizeResult.SuccessSourceDeletionFailed
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Source account deletion failed after Tangem import" }
            TangemImportFinalizeResult.SuccessSourceDeletionFailed
        }
    }

    private suspend fun purgeSourceTombstone(sourceAccountId: String): Boolean = try {
        persistence.accountCleaner.clearAccounts(listOf(sourceAccountId))
        accountManager.clearDeleted(listOf(sourceAccountId))
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.w(e) { "Failed to purge source tombstone; startup cleanup will retry" }
        false
    }
}

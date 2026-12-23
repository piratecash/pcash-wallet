package cash.p.terminal.tangem.domain.usecase

import cash.p.terminal.tangem.domain.sdk.TangemSdkManager
import cash.p.terminal.tangem.domain.sdk.withMaskedCardIdDisplay
import com.tangem.TangemSdk
import com.tangem.common.CompletionResult
import com.tangem.common.card.Card
import com.tangem.common.core.TangemSdkError
import com.tangem.common.json.MoshiJsonConverter
import com.tangem.common.services.secure.ClearableSecureStorage
import com.tangem.common.services.secure.SecureStorage
import com.tangem.operations.backup.BackupRepo
import com.tangem.operations.backup.BackupService
import com.tangem.operations.backup.PrimaryCard
import com.tangem.sdk.AndroidStringLocator
import com.tangem.sdk.storage.create
import io.horizontalsystems.core.CoreApp
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.Volatile
import kotlin.coroutines.resume

data class BackupProceedResult(
    val card: Card,
    val nextState: BackupService.State,
) {
    val isFinished: Boolean
        get() = nextState == BackupService.State.Finished
}

interface ITangemImportBackupStorageProvider {
    fun getStorage(): SecureStorage
}

class AndroidTangemImportBackupStorageProvider : ITangemImportBackupStorageProvider {
    private val secureStorage: SecureStorage by lazy {
        SecureStorage.create(CoreApp.instance, BACKUP_STORAGE_NAME)
    }

    override fun getStorage(): SecureStorage = secureStorage

    internal companion object {
        const val BACKUP_STORAGE_NAME = "tangemImportBackupStorage"
    }
}

interface ITangemBackupSession {
    fun primaryCardId(accountId: String): String?
    fun backupCardIds(accountId: String): List<String>
    fun addedBackupCardsCount(accountId: String): Int
    fun canAddBackupCards(accountId: String): Boolean
    fun isAccessCodeStepEntered(accountId: String): Boolean
    fun markAccessCodeStepEntered(accountId: String, entered: Boolean)
    fun hasIncompletedBackup(accountId: String): Boolean
    fun currentState(accountId: String): BackupService.State
    fun discardSavedBackup(accountId: String)
    fun clearAllScopedBackups(): Boolean
    suspend fun addBackup(accountId: String, primaryCard: PrimaryCard? = null): CompletionResult<Card>
    fun setAccessCode(accountId: String, code: String): CompletionResult<Unit>
    suspend fun proceedBackup(accountId: String): CompletionResult<BackupProceedResult>
}

class TangemBackupSession(
    private val tangemSdkManager: TangemSdkManager,
    private val storageProvider: ITangemImportBackupStorageProvider,
) : ITangemBackupSession {

    private val entries = ConcurrentHashMap<String, SessionEntry>()

    override fun primaryCardId(accountId: String): String? =
        newService(getOrCreateEntry(accountId)).primaryCardId

    override fun backupCardIds(accountId: String): List<String> =
        newService(getOrCreateEntry(accountId)).backupCardIds

    override fun addedBackupCardsCount(accountId: String): Int =
        newService(getOrCreateEntry(accountId)).addedBackupCardsCount

    override fun canAddBackupCards(accountId: String): Boolean =
        newService(getOrCreateEntry(accountId)).canAddBackupCards

    override fun isAccessCodeStepEntered(accountId: String): Boolean =
        entries[accountId]?.accessCodeStepEntered ?: false

    override fun markAccessCodeStepEntered(accountId: String, entered: Boolean) {
        if (entered) {
            getOrCreateEntry(accountId).accessCodeStepEntered = true
        } else {
            entries[accountId]?.accessCodeStepEntered = false
        }
    }

    override fun hasIncompletedBackup(accountId: String): Boolean =
        newService(getOrCreateEntry(accountId)).hasIncompletedBackup

    override fun currentState(accountId: String): BackupService.State =
        newService(getOrCreateEntry(accountId)).currentState

    override fun discardSavedBackup(accountId: String) {
        val removed = entries.remove(accountId)
        if (removed != null) {
            removed.backupRepo.reset()
        } else {
            storageProvider.getStorage().delete(scopedBackupDataKey(accountId))
        }
    }

    override fun clearAllScopedBackups(): Boolean {
        val cleared = (storageProvider.getStorage() as? ClearableSecureStorage)?.clearAll() ?: false
        if (cleared) {
            entries.clear()
        }
        return cleared
    }

    override suspend fun addBackup(
        accountId: String,
        primaryCard: PrimaryCard?,
    ): CompletionResult<Card> {
        val sdk = tangemSdkManager.tangemSdk
        val service = newService(getOrCreateEntry(accountId), sdk)
        if (primaryCard != null) {
            service.setPrimaryCard(primaryCard)
        }
        return sdk.withMaskedCardIdDisplay {
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { tangemSdkManager.cancelSession() }
                service.addBackupCard { result ->
                    if (continuation.isActive) {
                        continuation.resume(result)
                    }
                }
            }
        }
    }

    override fun setAccessCode(accountId: String, code: String): CompletionResult<Unit> {
        val validationError = validateAccessCode(code)
        if (validationError != null) {
            return CompletionResult.Failure(validationError)
        }
        return newService(getOrCreateEntry(accountId)).setAccessCode(code)
    }

    override suspend fun proceedBackup(accountId: String): CompletionResult<BackupProceedResult> {
        val sdk = tangemSdkManager.tangemSdk
        val service = newService(getOrCreateEntry(accountId), sdk)
        return sdk.withMaskedCardIdDisplay {
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { tangemSdkManager.cancelSession() }
                service.proceedBackup { result ->
                    if (!continuation.isActive) return@proceedBackup
                    // Capture nextState before this ephemeral BackupService goes out of scope.
                    val mapped = when (result) {
                        is CompletionResult.Success -> CompletionResult.Success(
                            BackupProceedResult(
                                card = result.data,
                                nextState = service.currentState,
                            ),
                        )

                        is CompletionResult.Failure -> CompletionResult.Failure(result.error)
                    }
                    continuation.resume(mapped)
                }
            }
        }
    }

    private fun validateAccessCode(code: String): TangemSdkError? = when (TangemAccessCodeValidator.validate(code)) {
        null -> null
        TangemAccessCodeValidationError.EMPTY -> TangemSdkError.AccessCodeRequired()
        TangemAccessCodeValidationError.WHITESPACE,
        TangemAccessCodeValidationError.TOO_SHORT,
        TangemAccessCodeValidationError.DEFAULT_CODE,
        -> TangemSdkError.AccessCodeCannotBeChanged()
    }

    private fun getOrCreateEntry(accountId: String): SessionEntry =
        entries.computeIfAbsent(accountId) { id ->
            val scopedStorage = PrefixScopedSecureStorage(
                delegate = storageProvider.getStorage(),
                prefix = keyPrefix(id),
            )
            val repo = try {
                BackupRepo(scopedStorage, MoshiJsonConverter.INSTANCE)
            } catch (_: Exception) {
                scopedStorage.delete(BackupRepo.StorageKey.BackupData.name)
                BackupRepo(scopedStorage, MoshiJsonConverter.INSTANCE)
            }
            SessionEntry(backupRepo = repo)
        }

    private fun newService(
        entry: SessionEntry,
        sdk: TangemSdk = tangemSdkManager.tangemSdk,
    ): BackupService = BackupService(
        sdk = sdk,
        repo = entry.backupRepo,
        stringsLocator = AndroidStringLocator(CoreApp.instance),
    )

    private fun keyPrefix(accountId: String): String = "$KEY_PREFIX${accountId}:"

    private fun scopedBackupDataKey(accountId: String): String =
        "${keyPrefix(accountId)}${BackupRepo.StorageKey.BackupData.name}"

    private class SessionEntry(
        val backupRepo: BackupRepo,
        @Volatile
        var accessCodeStepEntered: Boolean = false,
    )

    private class PrefixScopedSecureStorage(
        private val delegate: SecureStorage,
        private val prefix: String,
    ) : SecureStorage {
        private fun scopedKey(key: String): String = "$prefix$key"

        override fun get(account: String): ByteArray? = delegate.get(scopedKey(account))

        override fun getAsString(key: String): String? = delegate.getAsString(scopedKey(key))

        override fun store(key: String, value: String) = delegate.store(scopedKey(key), value)

        override fun store(data: ByteArray, account: String, overwrite: Boolean) =
            delegate.store(data, scopedKey(account), overwrite)

        override fun delete(account: String) = delegate.delete(scopedKey(account))

        override fun storeKey(key: ByteArray, account: String) = delegate.storeKey(key, scopedKey(account))

        override fun readKey(account: String): ByteArray? = delegate.readKey(scopedKey(account))
    }

    private companion object {
        const val KEY_PREFIX = "tangem_import_"
    }
}

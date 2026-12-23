package cash.p.terminal.core.storage

import android.content.SharedPreferences
import androidx.annotation.Keep
import androidx.core.content.edit
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.tangem.domain.usecase.IPendingTangemImportStore
import cash.p.terminal.tangem.domain.usecase.PendingTangemImport
import cash.p.terminal.tangem.domain.usecase.PendingTangemImportLookup
import cash.p.terminal.tangem.domain.usecase.TangemImportStage
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IEncryptionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest

class PendingTangemImportStoreImpl(
    private val prefs: SharedPreferences,
    private val encryptionManager: IEncryptionManager,
    private val dispatcherProvider: DispatcherProvider,
) : IPendingTangemImportStore {

    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val _pendingMapFlow = MutableStateFlow<Map<String, PendingTangemImport>>(emptyMap())
    private var loaded = false
    private var hasUndecryptedEntries = false

    override val pendingMapFlow: StateFlow<Map<String, PendingTangemImport>> = _pendingMapFlow.asStateFlow()

    override suspend fun refresh() {
        withContext(dispatcherProvider.io) {
            mutex.withLock {
                reloadIfNeededLocked()
            }
        }
    }

    override suspend fun getPending(accountId: String): PendingTangemImport? = withContext(dispatcherProvider.io) {
        mutex.withLock {
            reloadIfNeededLocked()
            _pendingMapFlow.value[accountId]
        }
    }

    override suspend fun lookupPending(accountId: String): PendingTangemImportLookup =
        withContext(dispatcherProvider.io) {
        mutex.withLock {
            reloadIfNeededLocked()
            val pending = _pendingMapFlow.value[accountId]
            when {
                pending != null -> PendingTangemImportLookup.Found(pending)
                prefs.contains(storageKey(accountId)) -> PendingTangemImportLookup.Unreadable
                else -> PendingTangemImportLookup.Missing
            }
        }
    }

    override suspend fun getAllPending(): List<PendingTangemImport> = withContext(dispatcherProvider.io) {
        mutex.withLock {
            reloadIfNeededLocked()
            _pendingMapFlow.value.values.toList()
        }
    }

    override suspend fun save(pending: PendingTangemImport): Boolean = withContext(dispatcherProvider.io) {
        mutex.withLock {
            reloadIfNeededLocked()
            val encoded = json.encodeToString(PendingTangemImportDto.serializer(), pending.toDto())
            val encrypted = tryOrNull { encryptionManager.encrypt(encoded) } ?: return@withLock false
            // Raw editor is required so failed writes never advance UI/memory state.
            val committed = prefs.edit().putString(storageKey(pending.sourceAccountId), encrypted).commit()
            if (committed) {
                _pendingMapFlow.update { it + (pending.sourceAccountId to pending) }
            }
            committed
        }
    }

    override suspend fun clear(accountId: String) {
        withContext(dispatcherProvider.io) {
            mutex.withLock {
                clearLocked(accountId)
            }
        }
    }

    override fun clearSync(accountId: String) {
        runBlocking {
            mutex.withLock {
                clearLocked(accountId)
            }
        }
    }

    private fun clearLocked(accountId: String) {
        prefs.edit { remove(storageKey(accountId)) }
        _pendingMapFlow.update { it - accountId }
    }

    override suspend fun clearAll(): Boolean = withContext(dispatcherProvider.io) {
        mutex.withLock {
            // Raw editor is required to check commit()'s Boolean result before clearing memory.
            val cleared = prefs.edit().clear().commit()
            if (cleared) {
                loaded = true
                hasUndecryptedEntries = false
                _pendingMapFlow.value = emptyMap()
            }
            cleared
        }
    }

    private fun reloadIfNeededLocked() {
        if (loaded && !hasUndecryptedEntries) return
        val presentKeys = prefs.all.keys
        val result = loadAllLocked()
        loaded = true
        hasUndecryptedEntries = result.hasUndecryptedEntries
        _pendingMapFlow.update { current ->
            current.filterKeys { storageKey(it) in presentKeys } + result.entries
        }
    }

    private fun loadAllLocked(): LoadResult {
        var anyFailed = false
        val entries = buildMap {
            prefs.all.values.forEach { raw ->
                val stored = raw as? String ?: return@forEach
                val decoded = tryOrNull {
                    val decrypted = encryptionManager.decrypt(stored)
                    json.decodeFromString(PendingTangemImportDto.serializer(), decrypted).toDomain()
                }
                if (decoded == null) {
                    anyFailed = true
                } else {
                    put(decoded.sourceAccountId, decoded)
                }
            }
        }
        return LoadResult(entries = entries, hasUndecryptedEntries = anyFailed)
    }

    private fun storageKey(accountId: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(accountId.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private data class LoadResult(
        val entries: Map<String, PendingTangemImport>,
        val hasUndecryptedEntries: Boolean,
    )

    @Keep
    @Serializable
    private data class PendingTangemImportDto(
        val sourceAccountId: String,
        val primaryCardId: String,
        val primaryWalletPublicKeys: Set<String>,
        val backupCardIds: List<String>,
        val linkedBackupCount: Int,
        val stage: String,
    ) {
        fun toDomain(): PendingTangemImport = PendingTangemImport(
            sourceAccountId = sourceAccountId,
            primaryCardId = primaryCardId,
            primaryWalletPublicKeys = primaryWalletPublicKeys,
            backupCardIds = backupCardIds,
            linkedBackupCount = linkedBackupCount,
            stage = TangemImportStage.valueOf(stage),
        )
    }

    private fun PendingTangemImport.toDto(): PendingTangemImportDto = PendingTangemImportDto(
        sourceAccountId = sourceAccountId,
        primaryCardId = primaryCardId,
        primaryWalletPublicKeys = primaryWalletPublicKeys,
        backupCardIds = backupCardIds,
        linkedBackupCount = linkedBackupCount,
        stage = stage.name,
    )

    companion object {
        const val PREFS_NAME = "tangem_import_pending"
    }
}

package cash.p.terminal.core.managers

import cash.p.terminal.core.storage.BlockchainSettingsStorage
import cash.p.zcash.DEFAULT_PRIVATE_LOOKUP_URL
import cash.p.zcash.PrivateLookupConfig
import cash.p.zcash.PrivateLookupMode
import cash.p.zcash.ZcashSdk
import cash.p.zcash.isPrivateLookupUrl
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

private val STORED_MODES = mapOf(
    "off" to PrivateLookupMode.OFF,
    "on" to PrivateLookupMode.ON,
)

/** The name [toPrivateLookupMode] reads back, in the database and in a backup. */
val PrivateLookupMode.storedName: String
    get() = STORED_MODES.entries.first { it.value == this }.key

/** An unknown name is the private mode: a value that cannot be read must not reveal the addresses. */
fun String.toPrivateLookupMode(): PrivateLookupMode = STORED_MODES[this] ?: PrivateLookupMode.ON

/** One setting for all Zcash wallets. */
class ZcashPrivateLookupManager(private val storage: BlockchainSettingsStorage) {

    // DROP_OLDEST: collectors re-read [config], and a slow one must not make tryEmit fail for the rest.
    private val _changedFlow = MutableSharedFlow<Unit>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val changedFlow: SharedFlow<Unit> = _changedFlow.asSharedFlow()

    val config: PrivateLookupConfig
        get() {
            val stored = storage.zcashPrivateLookup
            return PrivateLookupConfig(
                mode = stored.getOrNull(0)?.toPrivateLookupMode() ?: PrivateLookupMode.OFF,
                url = stored.getOrNull(1) ?: DEFAULT_PRIVATE_LOOKUP_URL,
            )
        }

    fun select(mode: PrivateLookupMode) = save(config.copy(mode = mode))

    /** False, and nothing is saved, when [url] cannot be a search server. */
    fun setServer(url: String): Boolean {
        val valid = ZcashSdk.isPrivateLookupUrl(url)
        if (valid) save(config.copy(url = url))
        return valid
    }

    /** Never weakens the current mode: it also guards the wallets that were here before the backup. */
    fun restore(mode: PrivateLookupMode, url: String?) {
        if (mode < config.mode) return
        save(PrivateLookupConfig(mode, url?.takeIf(ZcashSdk::isPrivateLookupUrl) ?: DEFAULT_PRIVATE_LOOKUP_URL))
    }

    private fun save(new: PrivateLookupConfig) {
        if (new == config) return
        storage.zcashPrivateLookup = listOf(new.mode.storedName, new.url)
        _changedFlow.tryEmit(Unit)
    }
}

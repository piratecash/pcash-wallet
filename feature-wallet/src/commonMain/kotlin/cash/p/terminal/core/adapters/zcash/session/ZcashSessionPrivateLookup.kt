package cash.p.terminal.core.adapters.zcash.session

import cash.p.terminal.core.managers.warningSanitized
import cash.p.zcash.PrivateLookupConfig
import cash.p.zcash.PublicLookupConsent
import cash.p.zcash.ZcashException
import cash.p.zcash.ZcashWallet
import io.horizontalsystems.core.logger.AppLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlin.concurrent.Volatile

/** The private lookup of one open wallet: its setting and the user's permission to go around it once. */
internal class ZcashSessionPrivateLookup(
    private val wallet: ZcashWallet,
    private val logger: AppLogger,
) {
    private val consent = MutableStateFlow<PublicLookupConsent?>(null)

    /** Rises on every [change], so a walk can tell that the change ended it. */
    @Volatile
    var changes = 0
        private set

    /** False when the SDK refused [config] and the old setting still holds. */
    suspend fun change(config: PrivateLookupConfig): Boolean {
        // Before the call: the walk it ends must already see the change.
        changes++
        return try {
            wallet.setPrivateLookup(config)
            logger.info("private lookup: changed to ${config.mode}")
            true
        } catch (e: ZcashException) {
            logger.warningSanitized("private lookup: change failed", e)
            false
        }
    }

    /** The user agrees that the next pass looks the addresses up in public. */
    suspend fun allowPublicOnce() {
        consent.value = wallet.publicLookupConsent()
    }

    fun takeConsent(): PublicLookupConsent? = consent.getAndUpdate { null }
}

/**
 * The caller serializes this with [ZcashSession.close]. The SDK ends the lookups running under the
 * old setting itself, so only the pass has to be restarted.
 */
internal suspend fun ZcashSession.setPrivateLookup(config: PrivateLookupConfig) {
    if (!privateLookup.change(config)) return
    discovery.mark = null
    cancelSync()
}

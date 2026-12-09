package cash.p.terminal.shared.desktop.vault

import cash.p.terminal.core.managers.TrezorMoneroHeight
import cash.p.terminal.core.managers.TrezorMoneroHeightStore
import cash.p.terminal.core.storage.desktop.LevelSetting
import cash.p.terminal.core.storage.desktop.VaultSafeDao
import cash.p.terminal.entities.RestoreSettingRecord
import cash.p.terminal.wallet.Account
import co.touchlab.kermit.Logger

/**
 * Kept in the safe of the level the owner account belongs to, never in another level's. The safe and the account
 * store are separate databases, so the kept value only goes down: an interrupted save leaves it lower, not later.
 */
class DesktopTrezorMoneroHeightStore(private val vault: DesktopVault) : TrezorMoneroHeightStore {

    override fun get(account: Account, walletPublicKey: String): Long? =
        vault.openSession()?.safeOrNull(account.level)?.height(walletPublicKey)

    override fun put(height: TrezorMoneroHeight): List<RestoreSettingRecord> {
        vault.exclusive {
            // A login that narrowed the session may have hidden the owner since its height was read.
            val session = vault.openSession()
            val safe = session?.levelOf(height.owner.id)?.let(session::safeOrNull)
                ?: return@exclusive logger.w { "Monero height dropped: its account is not open" }
            val kept = safe.height(height.walletPublicKey)
            if (kept == null || height.height < kept) {
                safe.putSetting(LevelSetting(key(height.walletPublicKey), height.height.toString()))
            }
        }
        return emptyList()
    }

    override fun backfill(heights: List<TrezorMoneroHeight>) = heights.forEach { put(it) }

    override fun sharesLevel(deleted: Account, account: Account): Boolean = deleted.level == account.level

    private fun VaultSafeDao.height(walletPublicKey: String): Long? =
        setting(key(walletPublicKey))?.toLongOrNull()?.takeIf { it >= 0 }

    private fun key(walletPublicKey: String) = KEY_PREFIX + walletPublicKey

    private companion object {
        const val KEY_PREFIX = "trezorMoneroHeight:"
        val logger = Logger.withTag("DesktopTrezorMoneroHeightStore")
    }
}

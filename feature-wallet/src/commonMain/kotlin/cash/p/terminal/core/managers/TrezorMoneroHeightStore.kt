package cash.p.terminal.core.managers

import cash.p.terminal.core.IRestoreSettingsStorage
import cash.p.terminal.entities.RestoreSettingRecord
import cash.p.terminal.wallet.Account
import io.horizontalsystems.core.entities.BlockchainType

/** A Trezor wallet's Monero restore height, kept for its next account after the current one is deleted. */
class TrezorMoneroHeight(val owner: Account, val walletPublicKey: String, val height: Long)

interface TrezorMoneroHeightStore {
    /** The height a new account at [account]'s level may start from. */
    fun get(account: Account, walletPublicKey: String): Long?

    /** Rows to save in the same batch as the owner's own rows; empty when the store has written the height. */
    fun put(height: TrezorMoneroHeight): List<RestoreSettingRecord>

    fun backfill(heights: List<TrezorMoneroHeight>)

    /** Whether [deleted]'s own Monero height may seed a new account at [account]'s level. */
    fun sharesLevel(deleted: Account, account: Account): Boolean
}

/** One record per wallet identity in the restore settings, under a synthetic account id. */
class RestoreSettingsTrezorMoneroHeightStore(private val storage: IRestoreSettingsStorage) : TrezorMoneroHeightStore {

    override fun get(account: Account, walletPublicKey: String): Long? = height(walletPublicKey)

    override fun put(height: TrezorMoneroHeight): List<RestoreSettingRecord> =
        listOf(record(height.walletPublicKey, height.height))

    override fun backfill(heights: List<TrezorMoneroHeight>) {
        heights.groupBy(TrezorMoneroHeight::walletPublicKey).forEach { (walletPublicKey, group) ->
            if (height(walletPublicKey) == null) {
                storage.save(listOf(record(walletPublicKey, group.minOf(TrezorMoneroHeight::height))))
            }
        }
    }

    override fun sharesLevel(deleted: Account, account: Account): Boolean = true

    private fun height(walletPublicKey: String): Long? =
        storage.restoreSettings(accountId(walletPublicKey), BlockchainType.Monero.uid)
            .firstOrNull { it.key == RestoreSettingType.BirthdayHeight.name }
            ?.value
            ?.toLongOrNull()
            ?.takeIf { it >= 0 }

    private fun record(walletPublicKey: String, height: Long) = RestoreSettingRecord(
        accountId(walletPublicKey),
        BlockchainType.Monero.uid,
        RestoreSettingType.BirthdayHeight.name,
        height.toString(),
    )

    private fun accountId(walletPublicKey: String) = ACCOUNT_PREFIX + walletPublicKey

    private companion object {
        const val ACCOUNT_PREFIX = "trezor-monero:"
    }
}

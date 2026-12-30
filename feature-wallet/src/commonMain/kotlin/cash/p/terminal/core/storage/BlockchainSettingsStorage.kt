package cash.p.terminal.core.storage

import cash.p.terminal.entities.BlockchainSettingRecord
import cash.p.terminal.entities.BtcRestoreMode
import cash.p.terminal.entities.TransactionDataSortMode
import io.horizontalsystems.core.entities.BlockchainType

class BlockchainSettingsStorage(private val router: StorageRouter) {

    companion object {
        const val keyBtcRestore: String = "btc-restore"
        const val keyBtcTransactionSort: String = "btc-transaction-sort"
        const val keyEvmSyncSourceUrl: String = "evm-sync-source-url"
        const val keyZcashServerUrl: String = "zcash-server-url"
        const val keyZcashCustomServers: String = "zcash-custom-servers"
        const val keyZcashServerAuto: String = "zcash-server-auto"
        const val keyZcashAutoServerUrl: String = "zcash-auto-server-url"
        const val keyZcashPrivateLookup: String = "zcash-private-lookup"
    }

    private val dao: BlockchainSettingDao
        get() = router.shared.blockchainSettingDao()

    fun btcRestoreMode(blockchainType: BlockchainType): BtcRestoreMode? {
        return dao.getBlockchainSetting(blockchainType.uid, keyBtcRestore)?.let { storedSetting ->
            BtcRestoreMode.values().firstOrNull { it.raw == storedSetting.value }
        }
    }

    fun save(btcRestoreMode: BtcRestoreMode, blockchainType: BlockchainType) {
        dao.insert(
            BlockchainSettingRecord(
                blockchainUid = blockchainType.uid,
                key = keyBtcRestore,
                value = btcRestoreMode.raw
            )
        )
    }

    fun btcTransactionSortMode(blockchainType: BlockchainType): TransactionDataSortMode? {
        return dao.getBlockchainSetting(blockchainType.uid, keyBtcTransactionSort)
            ?.let { sortSetting ->
                TransactionDataSortMode.values().firstOrNull { it.raw == sortSetting.value }
            }
    }

    fun save(transactionDataSortMode: TransactionDataSortMode, blockchainType: BlockchainType) {
        dao.insert(
            BlockchainSettingRecord(
                blockchainUid = blockchainType.uid,
                key = keyBtcTransactionSort,
                value = transactionDataSortMode.raw
            )
        )
    }

    fun evmSyncSourceUrl(blockchainType: BlockchainType): String? {
        return dao.getBlockchainSetting(blockchainType.uid, keyEvmSyncSourceUrl)?.value
    }

    fun save(evmSyncSourceUrl: String, blockchainType: BlockchainType) {
        dao.insert(
            BlockchainSettingRecord(
                blockchainUid = blockchainType.uid,
                key = keyEvmSyncSourceUrl,
                value = evmSyncSourceUrl
            )
        )
    }

    fun zcashServerUrl(): String? = zcashSetting(keyZcashServerUrl)

    fun saveZcashServerUrl(url: String) = saveZcashSetting(keyZcashServerUrl, url)

    fun zcashServerAuto(): Boolean = zcashSetting(keyZcashServerAuto) != false.toString()

    fun saveZcashServerAuto(auto: Boolean) = saveZcashSetting(keyZcashServerAuto, auto.toString())

    fun zcashAutoServerUrl(): String? = zcashSetting(keyZcashAutoServerUrl)

    fun saveZcashAutoServerUrl(url: String) = saveZcashSetting(keyZcashAutoServerUrl, url)

    fun zcashCustomServers(): List<String> =
        zcashSetting(keyZcashCustomServers)?.lines()?.filter { it.isNotBlank() }.orEmpty()

    fun saveZcashCustomServers(urls: List<String>) =
        saveZcashSetting(keyZcashCustomServers, urls.joinToString("\n"))

    /** The mode and the server share a row: a failed write must not store one without the other. */
    var zcashPrivateLookup: List<String>
        get() = zcashSetting(keyZcashPrivateLookup)?.lines().orEmpty()
        set(value) = saveZcashSetting(keyZcashPrivateLookup, value.joinToString("\n"))

    private fun zcashSetting(key: String): String? =
        dao.getBlockchainSetting(BlockchainType.Zcash.uid, key)?.value

    private fun saveZcashSetting(key: String, value: String) {
        dao.insert(BlockchainSettingRecord(BlockchainType.Zcash.uid, key, value))
    }
}

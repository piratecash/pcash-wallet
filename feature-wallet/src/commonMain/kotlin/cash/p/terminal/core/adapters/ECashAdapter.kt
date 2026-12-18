package cash.p.terminal.core.adapters

import io.horizontalsystems.ecash.MainNetECash
import io.horizontalsystems.bitcoincore.utils.CashAddressConverter
import cash.p.terminal.core.IFeeRateProvider
import cash.p.terminal.core.ISendBitcoinAdapter
import cash.p.terminal.core.UnsupportedAccountException
import cash.p.terminal.core.managers.BitcoinKitEnvironment
import cash.p.terminal.wallet.entities.UsedAddress
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.SeedAccountType
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.bitcoincore.BitcoinCore
import io.horizontalsystems.bitcoincore.models.BalanceInfo
import io.horizontalsystems.bitcoincore.models.BlockInfo
import io.horizontalsystems.bitcoincore.models.TransactionInfo
import io.horizontalsystems.core.IBackgroundManager
import io.horizontalsystems.ecash.ECashKit
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.launch

class ECashAdapter(
    override val kit: ECashKit,
    syncMode: BitcoinCore.SyncMode,
    backgroundManager: IBackgroundManager,
    wallet: Wallet,
    feeRateProvider: IFeeRateProvider? = null
) : BitcoinBaseAdapter(kit, syncMode, backgroundManager, wallet, confirmationsThreshold, 2, feeRateProvider),
    ECashKit.Listener, ISendBitcoinAdapter {

    constructor(
        wallet: Wallet,
        syncMode: BitcoinCore.SyncMode,
        backgroundManager: IBackgroundManager,
        environment: BitcoinKitEnvironment,
        feeRateProvider: IFeeRateProvider? = null
    ) : this(createKit(wallet, syncMode, environment), syncMode, backgroundManager, wallet, feeRateProvider)

    init {
        kit.listener = this
    }

    //
    // ECashKit Listener
    //

    override val explorerTitle: String
        get() = "blockchair.com"

    override fun getTransactionUrl(transactionHash: String): String =
        "https://blockchair.com/ecash/transaction/$transactionHash"

    override fun onBalanceUpdate(balance: BalanceInfo) {
        scope.launch {
            estimateFeeForMax()
            balanceUpdatedSubject.onNext(Unit)
        }
    }

    override fun onLastBlockInfoUpdate(blockInfo: BlockInfo) {
        lastBlockUpdatedSubject.onNext(Unit)
    }

    override fun onKitStateUpdate(state: BitcoinCore.KitState) {
        setState(state)
    }

    override fun onTransactionsUpdate(inserted: List<TransactionInfo>, updated: List<TransactionInfo>) {
        val records = mutableListOf<TransactionRecord>()

        for (info in inserted) {
            records.add(transactionRecord(info))
        }

        for (info in updated) {
            records.add(transactionRecord(info))
        }

        transactionRecordsSubject.onNext(records)
    }

    override fun onTransactionsDelete(hashes: List<String>) {
        onTransactionsDeleted()
    }

    override val blockchainType = BlockchainType.ECash

    override fun usedAddresses(change: Boolean): List<UsedAddress> =
        kit.usedAddresses(change)
            .map { UsedAddress(it.index, it.address, "https://blockchair.com/ecash/address/${it.address}") }

    companion object {
        private const val confirmationsThreshold = 1

        fun firstAddress(accountType: AccountType): String? {
            val network = MainNetECash()
            return bip44FirstAddress(accountType, network, CashAddressConverter(network.addressSegwitHrp))
        }

        private fun createKit(
            wallet: Wallet,
            syncMode: BitcoinCore.SyncMode,
            environment: BitcoinKitEnvironment,
        ): ECashKit {
            val account = wallet.account
            when (val accountType = account.type) {
                is AccountType.HdExtendedKey -> {
                    return ECashKit(
                        dataDir = environment.dataDir,
                        databaseKey = environment.databaseKey,
                        connectionManager = environment.connectionManager,
                        nameResolver = environment.nameResolver,
                        extendedKey = accountType.hdExtendedKey,
                        walletId = account.id,
                        syncMode = syncMode,
                        networkType = ECashKit.NetworkType.MainNet,
                        confirmationsThreshold = confirmationsThreshold
                    )
                }

                is SeedAccountType -> {
                    return ECashKit(
                        dataDir = environment.dataDir,
                        databaseKey = environment.databaseKey,
                        connectionManager = environment.connectionManager,
                        nameResolver = environment.nameResolver,
                        seed = accountType.seed,
                        walletId = account.id,
                        syncMode = syncMode,
                        networkType = ECashKit.NetworkType.MainNet,
                        confirmationsThreshold = confirmationsThreshold
                    )
                }

                is AccountType.BitcoinAddress -> {
                    return ECashKit(
                        dataDir = environment.dataDir,
                        databaseKey = environment.databaseKey,
                        connectionManager = environment.connectionManager,
                        nameResolver = environment.nameResolver,
                        watchAddress = accountType.address,
                        walletId = account.id,
                        syncMode = syncMode,
                        networkType = ECashKit.NetworkType.MainNet,
                        confirmationsThreshold = confirmationsThreshold
                    )
                }

                else -> throw UnsupportedAccountException()
            }

        }

    }
}

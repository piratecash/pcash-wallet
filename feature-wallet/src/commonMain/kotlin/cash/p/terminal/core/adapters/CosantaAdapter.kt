package cash.p.terminal.core.adapters

import io.horizontalsystems.cosantakit.MainNetCosanta
import cash.p.terminal.core.IFeeRateProvider
import cash.p.terminal.core.ISendBitcoinAdapter
import cash.p.terminal.core.UnsupportedAccountException
import cash.p.terminal.core.managers.BitcoinKitEnvironment
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.SeedAccountType
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.UsedAddress
import io.horizontalsystems.bitcoincore.BitcoinCore
import io.horizontalsystems.bitcoincore.models.BalanceInfo
import io.horizontalsystems.bitcoincore.models.BlockInfo
import io.horizontalsystems.bitcoincore.models.TransactionInfo
import io.horizontalsystems.core.IBackgroundManager
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.cosantakit.CosantaKit
import kotlinx.coroutines.launch
import io.horizontalsystems.cosantakit.CosantaKit.NetworkType

class CosantaAdapter(
    override val kit: CosantaKit,
    syncMode: BitcoinCore.SyncMode,
    backgroundManager: IBackgroundManager,
    wallet: Wallet,
    feeRateProvider: IFeeRateProvider? = null
) : BitcoinBaseAdapter(
    kit, syncMode, backgroundManager, wallet, DISPLAY_CONFIRMATIONS_THRESHOLD, feeRateProvider = feeRateProvider
),
    CosantaKit.Listener, ISendBitcoinAdapter {

    constructor(
        wallet: Wallet,
        syncMode: BitcoinCore.SyncMode,
        backgroundManager: IBackgroundManager,
        environment: BitcoinKitEnvironment,
        feeRateProvider: IFeeRateProvider? = null
    ) : this(
        kit = createKit(wallet, syncMode, environment),
        syncMode = syncMode,
        backgroundManager = backgroundManager,
        wallet = wallet,
        feeRateProvider = feeRateProvider
    )

    init {
        kit.listener = this
    }

    //
    // BitcoinBaseAdapter
    //

    //
    // io.horizontalsystems.cosantakit.CosantaKit Listener
    //

    override val explorerTitle: String
        get() = "explorer.cosanta.net"

    override fun getTransactionUrl(transactionHash: String): String =
        "https://explorer.cosanta.net/tx/$transactionHash"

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

    override fun onTransactionsUpdate(
        inserted: List<TransactionInfo>,
        updated: List<TransactionInfo>
    ) {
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

    override val blockchainType = BlockchainType.Cosanta

    override fun usedAddresses(change: Boolean): List<UsedAddress> =
        kit.usedAddresses(change).map {
            UsedAddress(
                index = it.index,
                address = it.address,
                explorerUrl = "https://explorer.cosanta.net/address/${it.address}"
            )
        }

    companion object {
        private const val KIT_CONFIRMATIONS_THRESHOLD = 1
        private const val DISPLAY_CONFIRMATIONS_THRESHOLD = 3

        fun firstAddress(accountType: AccountType): String? = bip44FirstAddress(accountType, MainNetCosanta())

        @Suppress("LongMethod")
        private fun createKit(
            wallet: Wallet,
            syncMode: BitcoinCore.SyncMode,
            environment: BitcoinKitEnvironment,
        ): CosantaKit {
            val account = wallet.account

            when (val accountType = account.type) {
                is AccountType.HdExtendedKey -> {
                    return CosantaKit(
                        dataDir = environment.dataDir,
                        databaseKey = environment.databaseKey,
                        connectionManager = environment.connectionManager,
                        nameResolver = environment.nameResolver,
                        extendedKey = accountType.hdExtendedKey,
                        walletId = account.id,
                        syncMode = syncMode,
                        networkType = NetworkType.MainNet,
                        confirmationsThreshold = KIT_CONFIRMATIONS_THRESHOLD
                    )
                }

                is SeedAccountType -> {
                    return CosantaKit(
                        dataDir = environment.dataDir,
                        databaseKey = environment.databaseKey,
                        connectionManager = environment.connectionManager,
                        nameResolver = environment.nameResolver,
                        seed = accountType.seed,
                        walletId = account.id,
                        syncMode = syncMode,
                        networkType = NetworkType.MainNet,
                        confirmationsThreshold = KIT_CONFIRMATIONS_THRESHOLD
                    )
                }

                is AccountType.BitcoinAddress -> {
                    return CosantaKit(
                        dataDir = environment.dataDir,
                        databaseKey = environment.databaseKey,
                        connectionManager = environment.connectionManager,
                        nameResolver = environment.nameResolver,
                        watchAddress = accountType.address,
                        walletId = account.id,
                        syncMode = syncMode,
                        networkType = NetworkType.MainNet,
                        confirmationsThreshold = KIT_CONFIRMATIONS_THRESHOLD
                    )
                }

                is AccountType.HardwareCard -> {
                    val hardwareWalletEcdaBitcoinSigner = hardwareSigners.cardEcdsaSigner(
                        accountId = account.id,
                        blockchainType = wallet.token.blockchainType,
                        tokenType = wallet.token.type,
                    )
                    val hardwareWalletSchnorrSigner = hardwareSigners.cardSchnorrSigner(
                        accountId = account.id,
                        blockchainType = wallet.token.blockchainType,
                        tokenType = wallet.token.type,
                    )
                    return CosantaKit(
                        dataDir = environment.dataDir,
                        databaseKey = environment.databaseKey,
                        connectionManager = environment.connectionManager,
                        nameResolver = environment.nameResolver,
                        extendedKey = requireNotNull(wallet.getHDExtendedKey()),
                        walletId = account.id,
                        syncMode = syncMode,
                        confirmationsThreshold = KIT_CONFIRMATIONS_THRESHOLD,
                        iInputSigner = hardwareWalletEcdaBitcoinSigner,
                        iSchnorrInputSigner = hardwareWalletSchnorrSigner,
                    )
                }

                else -> throw UnsupportedAccountException()
            }
        }

    }
}

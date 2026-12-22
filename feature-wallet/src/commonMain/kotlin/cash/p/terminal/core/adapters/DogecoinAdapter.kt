package cash.p.terminal.core.adapters

import cash.p.dogecoinkit.MainNetDogecoin
import cash.p.dogecoinkit.DogecoinKit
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
import kotlinx.coroutines.launch

class DogecoinAdapter(
    override val kit: DogecoinKit,
    syncMode: BitcoinCore.SyncMode,
    backgroundManager: IBackgroundManager,
    wallet: Wallet,
    feeRateProvider: IFeeRateProvider? = null
) : BitcoinBaseAdapter(
    kit, syncMode, backgroundManager, wallet, DISPLAY_CONFIRMATIONS_THRESHOLD, feeRateProvider = feeRateProvider
),
    DogecoinKit.Listener, ISendBitcoinAdapter {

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
    // BitcoinBaseAdapter
    //

    //
    // DogecoinKit Listener
    //

    override val explorerTitle: String
        get() = "blockchair.com"


    override fun getTransactionUrl(transactionHash: String): String =
        "https://blockchair.com/dogecoin/transaction/$transactionHash"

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

    override val blockchainType = BlockchainType.Dogecoin

    override fun usedAddresses(change: Boolean): List<UsedAddress> =
        kit.usedAddresses(change).map {
            UsedAddress(
                it.index,
                it.address,
                "https://blockchair.com/dogecoin/address/${it.address}"
            )
        }


    companion object {
        private const val KIT_CONFIRMATIONS_THRESHOLD = 1
        private const val DISPLAY_CONFIRMATIONS_THRESHOLD = 3

        // The kit is never built from an extended key for Dogecoin.
        fun firstAddress(accountType: AccountType): String? =
            (accountType as? SeedAccountType)?.let { bip44FirstAddress(accountType, MainNetDogecoin()) }

        fun firstAddressForExtendedKey(keySerialized: String): String? =
            bip44FirstAddress(AccountType.HdExtendedKey(keySerialized), MainNetDogecoin())

        @Suppress("LongMethod")
        private fun createKit(
            wallet: Wallet,
            syncMode: BitcoinCore.SyncMode,
            environment: BitcoinKitEnvironment,
        ): DogecoinKit {
            val account = wallet.account

            when (val accountType = account.type) {
                is SeedAccountType -> {
                    return DogecoinKit(
                        dataDir = environment.dataDir,
                        databaseKey = environment.databaseKey,
                        connectionManager = environment.connectionManager,
                        nameResolver = environment.nameResolver,
                        seed = accountType.seed,
                        walletId = account.id,
                        syncMode = syncMode,
                        networkType = DogecoinKit.NetworkType.MainNet,
                        confirmationsThreshold = KIT_CONFIRMATIONS_THRESHOLD,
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
                    return DogecoinKit(
                        dataDir = environment.dataDir,
                        databaseKey = environment.databaseKey,
                        connectionManager = environment.connectionManager,
                        nameResolver = environment.nameResolver,
                        extendedKey = requireNotNull(wallet.getHDExtendedKey()),
                        walletId = account.id,
                        syncMode = syncMode,
                        networkType = DogecoinKit.NetworkType.MainNet,
                        confirmationsThreshold = KIT_CONFIRMATIONS_THRESHOLD,
                        iInputSigner = hardwareWalletEcdaBitcoinSigner,
                        iSchnorrInputSigner = hardwareWalletSchnorrSigner
                    )
                }

                is AccountType.HardwareDevice -> {
                    val deviceSigner = buildHardwareDeviceBtcSigner(wallet, trezorCoin = "Dogecoin")
                    val kit = DogecoinKit(
                        dataDir = environment.dataDir,
                        databaseKey = environment.databaseKey,
                        connectionManager = environment.connectionManager,
                        nameResolver = environment.nameResolver,
                        extendedKey = requireNotNull(wallet.getHDExtendedKey()),
                        walletId = account.id,
                        syncMode = syncMode,
                        networkType = DogecoinKit.NetworkType.MainNet,
                        confirmationsThreshold = KIT_CONFIRMATIONS_THRESHOLD,
                        iInputSigner = deviceSigner.inputSigner,
                        iSchnorrInputSigner = deviceSigner.schnorrInputSigner,
                    )
                    deviceSigner.bindKit(kit)
                    return kit
                }

                else -> throw UnsupportedAccountException()
            }
        }

    }
}

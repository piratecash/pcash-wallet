package cash.p.terminal.modules.transactionInfo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import cash.p.terminal.core.adapters.EvmTransactionsAdapter
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.core.managers.TransactionAdapterManager
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.entities.transactionrecords.evm.EvmTransactionRecord
import cash.p.terminal.feature.wallet.WalletSendPages
import cash.p.terminal.modules.offline.walletFor
import cash.p.terminal.modules.transactionInfo.options.SpeedUpCancelType
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.slideFromRightSafely
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.ui_compose.components.showNotSupportedOnPlatform
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.policy.PlatformOperation
import cash.p.terminal.wallet.policy.PlatformOperationSupport
import io.horizontalsystems.core.entities.BlockchainType
import org.koin.compose.koinInject

/** Where "Speed up" is offered: the transaction list and the details must agree. */
class SpeedUpAvailability(
    private val walletManager: IWalletManager,
    private val transactionAdapterManager: TransactionAdapterManager,
    private val platformOperationSupport: PlatformOperationSupport,
) {
    /** The wallet to act on, or null when [record] cannot be sped up. Offline mode is checked at the click. */
    fun walletFor(record: TransactionRecord, lastBlockHeight: Int?): Wallet? {
        val supported = record.blockchainType in speedUpNetworks && !record.source.account.isWatchAccount
        // The chain decides, not the swap provider: its status outlives the confirmation.
        if (!supported || record.status(lastBlockHeight) != TransactionStatus.Pending) return null
        return if (isReplaceable(record)) walletManager.walletFor(record.blockchainType) else null
    }

    /** False for a moment while the adapters are recreated: the row may still be on screen. */
    fun isConnected(record: TransactionRecord): Boolean =
        transactionAdapterManager.getAdapter(record.source) != null

    fun evmKitWrapper(record: TransactionRecord): EvmKitWrapper? =
        (transactionAdapterManager.getAdapter(record.source) as? EvmTransactionsAdapter)?.evmKitWrapper

    private fun isReplaceable(record: TransactionRecord): Boolean = when (record) {
        // No address means a transfer into MWEB, which a replacement would break.
        is BitcoinTransactionRecord -> record.replaceable && !record.to.isNullOrEmpty() &&
            record.transactionRecordType == TransactionRecordType.BITCOIN_OUTGOING &&
            platformOperationSupport.supports(PlatformOperation.Resend)

        is EvmTransactionRecord -> !record.foreignTransaction && !record.protected &&
            record.transactionRecordType !in nonReplaceableEvmTypes &&
            platformOperationSupport.supports(PlatformOperation.SpeedUpCancel) &&
            evmKitWrapper(record) != null

        else -> false
    }

    private companion object {
        val speedUpNetworks = setOf(
            BlockchainType.Bitcoin,
            BlockchainType.Litecoin,
            BlockchainType.Ethereum,
            BlockchainType.BinanceSmartChain,
            BlockchainType.Polygon,
            BlockchainType.Avalanche,
        )

        /** A payment sent by someone else and a deployment, which has no recipient to repeat. */
        val nonReplaceableEvmTypes = setOf(
            TransactionRecordType.EVM_INCOMING,
            TransactionRecordType.EVM_CONTRACT_CREATION,
        )
    }
}

/** Opens the speed-up screen of a record [SpeedUpAvailability] has offered. */
@Composable
internal fun rememberSpeedUpOpener(navigation: HSNavigation): (TransactionRecord?) -> Unit {
    val availability = koinInject<SpeedUpAvailability>()
    val sendPages = koinInject<WalletSendPages>()
    val hud = rememberHudMessenger()
    return remember(navigation, hud) {
        { record ->
            if (record != null && availability.isConnected(record)) {
                val page = sendPages.speedUpPage(record, availability)
                if (page == null) hud.showNotSupportedOnPlatform() else navigation.slideFromRightSafely(page)
            }
        }
    }
}

private fun WalletSendPages.speedUpPage(record: TransactionRecord, availability: SpeedUpAvailability): HSPage? {
    if (record is BitcoinTransactionRecord) return resendBitcoin(SpeedUpCancelType.SpeedUp, record)
    val evmKitWrapper = availability.evmKitWrapper(record) ?: return null
    return speedUpCancel(record.blockchainType, SpeedUpCancelType.SpeedUp, record.transactionHash, evmKitWrapper)
}

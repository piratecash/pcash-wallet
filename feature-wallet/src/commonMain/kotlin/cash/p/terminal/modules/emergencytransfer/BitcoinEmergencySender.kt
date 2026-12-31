package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.BitcoinSendResult
import cash.p.terminal.core.RebroadcastOutcome
import cash.p.terminal.core.TransactionDeliveryInfo
import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.adapters.BitcoinBaseAdapter
import cash.p.terminal.core.adapters.LitecoinAdapter
import cash.p.terminal.core.factories.FeeRateProviderFactory
import cash.p.terminal.core.managers.BtcBlockchainManager
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.modules.send.bitcoin.SendBitcoinModule.rbfSupported
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.SeedAccountType
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.isLitecoinMweb
import io.horizontalsystems.bitcoincore.models.FeeRate
import io.horizontalsystems.bitcoincore.storage.UtxoFilters
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.litecoinkit.LitecoinKit
import kotlinx.coroutines.delay
import java.math.BigDecimal
import kotlin.time.Duration.Companion.seconds

/** The coins of bitcoin-kit: their adapters are [BitcoinBaseAdapter]s. */
internal val BITCOIN_FAMILY = setOf(
    BlockchainType.Bitcoin, BlockchainType.Litecoin, BlockchainType.BitcoinCash, BlockchainType.Dash,
    BlockchainType.Dogecoin, BlockchainType.ECash, BlockchainType.PirateCash, BlockchainType.Cosanta,
)

/** BTC, LTC (with MWEB), BCH, DASH, DOGE, XEC, PIRATE, COSA: the max the send screen allows, sent like it does. */
class BitcoinEmergencySender(
    private val adapterManager: IAdapterManager,
    private val pendingRegistrar: PendingTransactionRegistrar,
    private val btcBlockchainManager: BtcBlockchainManager,
    private val transactionSettings: TransactionSettingsStorage,
) : EmergencyAssetSender {

    internal class Params(val feeRate: FeeRate) : SendParams

    override fun supports(wallet: Wallet): Boolean = wallet.token.blockchainType in BITCOIN_FAMILY

    override suspend fun quote(wallet: Wallet, address: String, feeLevel: FeeLevel, confirmed: SendParams?): Quote {
        val adapter = adapterManager.getAdapterForWallet<BitcoinBaseAdapter>(wallet)
            ?: return AssetState.Skipped(SkipReason.Syncing)
        adapter.balanceState.skipReason()?.let { return AssetState.Skipped(it) }
        val feeRate = (confirmed as? Params)?.feeRate ?: feeRate(wallet.token.blockchainType, feeLevel)
        return if (wallet.token.isLitecoinMweb) {
            mwebQuote(wallet, adapter, address, feeRate)
        } else {
            publicQuote(wallet, adapter, address, feeRate)
        }
    }

    override suspend fun send(quote: Quote.Ready, recorder: SignedTransactionRecorder): SendOutcome {
        val adapter = adapterManager.getAdapterForWallet<BitcoinBaseAdapter>(quote.wallet)
            ?: return AssetState.NotSent(SkipReason.Syncing)
        val mweb = quote.wallet.token.isLitecoinMweb
        val draft = quote.pendingDraft(adapterManager, fromAddress = "", toAddress = quote.address)
        val tracked = pendingRegistrar.trackedSend(draft, BitcoinSendResult::uid) {
            // A public send fails only before the kit stores it; the kit broadcasts stored ones later.
            // An MWEB send can fail locally after the daemon has already broadcast it.
            if (mweb) send(adapter, quote) else beforeBroadcast { send(adapter, quote) }
        }
        tracked.result?.let { return if (mweb) AssetState.Sent(listOf(it.uid)) else delivery(adapter, it) }
        return tracked.failureOutcome()
    }

    private suspend fun feeRate(blockchainType: BlockchainType, feeLevel: FeeLevel): FeeRate {
        val recommended = requireNotNull(FeeRateProviderFactory.provider(blockchainType)).getFeeRates().recommended
        return if (feeLevel == FeeLevel.High) recommended * HIGH_FEE_MULTIPLIER else recommended
    }

    private fun publicQuote(wallet: Wallet, adapter: BitcoinBaseAdapter, address: String, feeRate: FeeRate): Quote {
        val balance = adapter.balanceData
        val amount = adapter.availableBalance(feeRate, address, null, null, null, false, UtxoFilters())
        if (amount.signum() <= 0) return nothingToSend(balance.available, balance.lockedAmount)
        val minimum = adapter.minimumSendAmount(address)
        if (minimum != null && amount < minimum) return AssetState.Skipped(SkipReason.BelowFee)
        val fee = adapter.bitcoinFeeInfo(amount, feeRate, address, null, null, null, false, UtxoFilters())?.fee
            ?: return AssetState.Skipped(SkipReason.BelowFee)
        val locked = left(balance.total, amount, fee)
        return Quote.Ready(wallet, address, amount, fee, wallet.token, locked, Params(feeRate))
    }

    private suspend fun mwebQuote(
        wallet: Wallet,
        adapter: BitcoinBaseAdapter,
        address: String,
        feeRate: FeeRate,
    ): Quote {
        val litecoin = adapter as? LitecoinAdapter ?: return AssetState.Skipped(SkipReason.Unsupported)
        if (!mwebAddressDerivationMatches(wallet, litecoin)) return AssetState.Skipped(SkipReason.AddressCheckFailed)
        val balance = litecoin.balanceData.available
        val amount = litecoin.maxSpendableMweb(address, feeRate)
        // Confirmed coins the daemon has not indexed yet cannot be spent, and the kit cannot tell them from dust.
        if (amount.signum() <= 0) return nothingToSend(BigDecimal.ZERO, balance)
        val fee = litecoin.mwebFee(amount, address, feeRate) ?: return AssetState.Skipped(SkipReason.BelowFee)
        return Quote.Ready(wallet, address, amount, fee, wallet.token, left(balance, amount, fee), Params(feeRate))
    }

    // What stays on the source after the send: coins it cannot spend yet.
    private fun left(balance: BigDecimal, amount: BigDecimal, fee: BigDecimal) =
        (balance - amount - fee).max(BigDecimal.ZERO)

    // The destination MWEB address comes from the kit helper: it must first reproduce the source's own address.
    private fun mwebAddressDerivationMatches(wallet: Wallet, adapter: LitecoinAdapter): Boolean {
        val seed = (wallet.account.type as? SeedAccountType)?.seed ?: return false
        val own = tryOrNull { adapter.receiveAddress } ?: return false
        return LitecoinKit.mwebReceiveAddress(seed) == own
    }

    private suspend fun send(adapter: BitcoinBaseAdapter, quote: Quote.Ready): BitcoinSendResult {
        val blockchainType = quote.wallet.token.blockchainType
        val params = requireNotNull(quote.params as? Params)
        return adapter.send(
            amount = quote.amount,
            address = quote.address,
            memo = null,
            feeRate = params.feeRate,
            unspentOutputs = null,
            pluginData = null,
            transactionSorting = btcBlockchainManager.transactionSortMode(blockchainType),
            rbfEnabled = !quote.wallet.token.isLitecoinMweb && blockchainType.rbfSupported &&
                transactionSettings.rbfEnabled,
            changeToFirstInput = false,
            utxoFilters = UtxoFilters(),
        )
    }

    // The kit only queues a stored transaction; "sent" needs a peer or the API to have it.
    // The record keeps the tx hash: the kit's uid is local to its database, so no other wallet could match it.
    private suspend fun delivery(adapter: BitcoinBaseAdapter, result: BitcoinSendResult): SendOutcome {
        val hash = result.canonicalHashReversedHex
        repeat(DELIVERY_CHECKS) {
            if (tryOrNull { adapter.deliveryInfo(hash).stage } in DELIVERED) return AssetState.Sent(listOf(hash))
            delay(DELIVERY_CHECK_INTERVAL)
        }
        // A peer may have taken it during the last wait.
        val rebroadcast = outcomeOf { adapter.rebroadcast(hash) }.getOrNull()
        if (rebroadcast == RebroadcastOutcome.InNetwork) return AssetState.Sent(listOf(hash))
        return AssetState.Unacknowledged(listOf(hash))
    }

    private companion object {
        val DELIVERED = setOf(TransactionDeliveryInfo.Stage.InNetwork, TransactionDeliveryInfo.Stage.Confirmed)
        const val DELIVERY_CHECKS = 10
        val DELIVERY_CHECK_INTERVAL = 3.seconds
    }
}

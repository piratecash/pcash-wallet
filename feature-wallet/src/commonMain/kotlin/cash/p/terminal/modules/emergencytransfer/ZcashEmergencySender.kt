package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ZcashFeeEstimate
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.modules.send.zcash.zcashPendingDraft
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import cash.p.zcash.BroadcastResult
import cash.p.zcash.BroadcastStatus
import io.horizontalsystems.core.entities.BlockchainType
import java.math.BigDecimal

/** Every pool the wallet spends, swept like the send screen's max: the fixed ZIP 317 fee, no fee levels. */
class ZcashEmergencySender(
    private val adapterManager: IAdapterManager,
    private val pendingRegistrar: PendingTransactionRegistrar,
) : EmergencyAssetSender {

    override fun supports(wallet: Wallet): Boolean = wallet.token.blockchainType == BlockchainType.Zcash

    override suspend fun quote(wallet: Wallet, address: String, feeLevel: FeeLevel, confirmed: SendParams?): Quote {
        val adapter = adapterManager.getAdapterForWallet<ZcashAdapter>(wallet)
            ?: return AssetState.Skipped(SkipReason.Syncing)
        adapter.balanceState.skipReason()?.let { return AssetState.Skipped(it) }
        val balance = adapter.balanceData
        val max = adapter.maxSendable(address, memo = "") ?: return AssetState.Skipped(SkipReason.Syncing)
        val amount = max.amount
        if (amount.signum() <= 0) return nothingToSend(balance.available, balance.lockedAmount)
        return when (val estimate = adapter.estimateFee(amount, address, memo = "")) {
            is ZcashFeeEstimate.Planned -> {
                val capped = max.limitedBySize
                val left = (balance.available - amount - estimate.fee).takeIf { capped }?.max(BigDecimal.ZERO)
                    ?: BigDecimal.ZERO
                Quote.Ready(
                    wallet, address, amount, estimate.fee, wallet.token, balance.lockedAmount + left, NoSendParams,
                    heldReason = SkipReason.TooManyCoins.takeIf { capped },
                )
            }
            ZcashFeeEstimate.InsufficientBalance -> AssetState.Skipped(SkipReason.BelowFee)
            is ZcashFeeEstimate.Refused -> AssetState.Skipped(SkipReason.Error)
            ZcashFeeEstimate.Unavailable -> AssetState.Skipped(SkipReason.Syncing)
        }
    }

    // QUEUED: the SDK keeps and resends the transaction, but no node has taken it yet.
    override suspend fun send(quote: Quote.Ready, recorder: SignedTransactionRecorder): SendOutcome {
        val adapter = adapterManager.getAdapterForWallet<ZcashAdapter>(quote.wallet)
            ?: return AssetState.NotSent(SkipReason.Syncing)
        val draft = adapterManager.zcashPendingDraft(quote.wallet, quote.amount, quote.fee, quote.address)
        val tracked = pendingRegistrar.trackedSend(draft, BroadcastResult::message) {
            adapter.sendWithStatus(quote.amount, quote.address, memo = "")
        }
        val result = tracked.result ?: return tracked.failureOutcome()
        val hashes = listOf(result.message)
        return if (result.status == BroadcastStatus.ACCEPTED) {
            AssetState.Sent(hashes)
        } else {
            AssetState.Unacknowledged(hashes)
        }
    }
}

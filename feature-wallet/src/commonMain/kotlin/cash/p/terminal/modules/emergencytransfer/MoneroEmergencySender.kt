package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.adapters.MoneroAdapter
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.MoneroSweep
import cash.p.terminal.core.managers.MoneroSweepUncertainException
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.core.utils.MoneroAddressDeriver
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import com.m2049r.xmrwallet.model.PendingTransaction
import io.horizontalsystems.core.entities.BlockchainType
import java.math.BigDecimal

/** A sweep of the unlocked balance; the kit may split it into several transactions. */
class MoneroEmergencySender(
    private val adapterManager: IAdapterManager,
    private val pendingRegistrar: PendingTransactionRegistrar,
    private val locallyCreatedTransactionRepository: LocallyCreatedTransactionRepository,
) : EmergencyAssetSender {

    internal class Params(val priority: PendingTransaction.Priority) : SendParams

    override fun supports(wallet: Wallet): Boolean = wallet.token.blockchainType == BlockchainType.Monero

    override suspend fun quote(wallet: Wallet, address: String, feeLevel: FeeLevel, confirmed: SendParams?): Quote {
        val adapter = adapterManager.getAdapterForWallet<MoneroAdapter>(wallet)
            ?: return AssetState.Skipped(SkipReason.Syncing)
        adapter.balanceState.skipReason()?.let { return AssetState.Skipped(it) }
        if (!adapter.sendAllowed()) return AssetState.Skipped(SkipReason.Syncing)
        if (!addressesVerified(wallet, adapter, address)) return AssetState.Skipped(SkipReason.AddressCheckFailed)
        val priority = (confirmed as? Params)?.priority
            ?: if (feeLevel == FeeLevel.High) HIGH_PRIORITY else PendingTransaction.Priority.Priority_Default
        return sweepQuote(wallet, adapter, address, priority)
    }

    private suspend fun sweepQuote(
        wallet: Wallet,
        adapter: MoneroAdapter,
        address: String,
        priority: PendingTransaction.Priority,
    ): Quote {
        val unlocked = adapter.unlockedBalance
        val locked = (adapter.balanceData.available - unlocked).max(BigDecimal.ZERO)
        if (unlocked.signum() <= 0) return nothingToSend(BigDecimal.ZERO, locked)
        val fee = adapter.estimateSweepFee(address, priority)
        val amount = unlocked - fee
        if (amount.signum() <= 0) return AssetState.Skipped(SkipReason.BelowFee)
        return Quote.Ready(wallet, address, amount, fee, wallet.token, locked, Params(priority))
    }

    /** [committed] false: the commit failed midway, so any of the ids may be on the network. */
    private class Swept(val sweep: MoneroSweep, val committed: Boolean)

    // The pending row takes the first id; history learns every id. The wallet's totals replace the estimate.
    override suspend fun send(quote: Quote.Ready, recorder: SignedTransactionRecorder): SendOutcome {
        val adapter = adapterManager.getAdapterForWallet<MoneroAdapter>(quote.wallet)
            ?: return AssetState.NotSent(SkipReason.Syncing)
        val priority = requireNotNull(quote.params as? Params).priority
        val draft = quote.pendingDraft(adapterManager, fromAddress = "", toAddress = quote.address)
        val tracked = pendingRegistrar.trackedSend(draft, { it.sweep.txIds.first() }) {
            try {
                Swept(adapter.sweepAll(quote.address, priority), committed = true)
            } catch (e: MoneroSweepUncertainException) {
                Swept(e.sweep, committed = false)
            }
        }
        val (sweep, committed) = tracked.result?.let { it.sweep to it.committed } ?: return tracked.failureOutcome()
        sweep.txIds.forEach { locallyCreatedTransactionRepository.markSent(quote.wallet, it) }
        val totals = SendTotals(sweep.amount, sweep.fee)
        return if (committed) AssetState.Sent(sweep.txIds, totals) else AssetState.Unacknowledged(sweep.txIds, totals)
    }

    // The destination address comes from the same derivation: it must first reproduce the source's own address.
    private fun addressesVerified(wallet: Wallet, adapter: MoneroAdapter, destination: String): Boolean {
        val own = adapter.receiveAddress.takeIf { it.isNotBlank() } ?: return false
        val derived = tryOrNull { MoneroAddressDeriver.address(wallet.account.type) } ?: return false
        return derived == own && tryOrNull { adapter.isAddressValid(destination) } == true
    }

    private companion object {
        val HIGH_PRIORITY = PendingTransaction.Priority.Priority_Medium
    }
}

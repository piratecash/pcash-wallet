package cash.p.terminal.modules.emergencytransfer

import cash.p.beam.BeamQuoteRequest
import cash.p.beam.BeamSendAmount
import cash.p.beam.BeamSendContext
import cash.p.beam.BeamSendResolution
import cash.p.beam.BeamTransactionStatus
import cash.p.terminal.core.adapters.BeamAdapter
import cash.p.terminal.core.managers.BeamSendCoordinator
import cash.p.terminal.core.managers.BeamSendCoordinator.Reason
import cash.p.terminal.core.managers.BeamSessionOwner
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.modules.send.beam.BeamAmount
import cash.p.terminal.modules.send.beam.BeamSendSession
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import java.math.BigDecimal

/** The send screen's Max quote of the running source session, confirmed like the screen does. */
class BeamEmergencySender(
    private val adapterManager: IAdapterManager,
    private val owner: BeamSessionOwner,
    private val coordinator: BeamSendCoordinator,
    private val offlineModeManager: OfflineModeManager,
    private val dispatcherProvider: DispatcherProvider,
) : EmergencyAssetSender {

    internal class Params(val quote: BeamSendCoordinator.Quote) : SendParams

    override fun supports(wallet: Wallet): Boolean =
        wallet.token.blockchainType == BlockchainType.Beam && wallet.token.type == TokenType.Native

    override suspend fun quote(wallet: Wallet, address: String, feeLevel: FeeLevel, confirmed: SendParams?): Quote {
        val adapter = adapterManager.getAdapterForWallet<BeamAdapter>(wallet)
            ?: return AssetState.Skipped(SkipReason.Syncing)
        adapter.balanceState.skipReason()?.let { return AssetState.Skipped(it) }
        val access = access(wallet, adapter)?.takeIf { it.canSign } ?: return AssetState.Skipped(SkipReason.Syncing)
        val locked = adapter.balanceData.lockedAmount
        val quote = try {
            access.quote(BeamQuoteRequest(address, BeamSendAmount.Max, BeamSendContext.Online))
        } catch (e: BeamSendCoordinator.SendException) {
            // Max finds nothing to spend: only maturing coins, or too little for the fee.
            if (e.reason == Reason.InsufficientFunds) return nothingToSend(BigDecimal.ZERO, locked)
            throw e
        }
        return maxQuote(wallet, address, quote, locked)
    }

    // What one transaction cannot take (shielded inputs are capped) stays for the next run, like a locked part.
    private fun maxQuote(wallet: Wallet, address: String, quote: BeamSendCoordinator.Quote, locked: BigDecimal): Quote {
        val amount = quote.value.amount.beam()
        if (amount.signum() <= 0) return AssetState.Skipped(SkipReason.BelowFee)
        val remaining = locked + quote.value.remainder.beam()
        return Quote.Ready(wallet, address, amount, quote.value.fee.beam(), wallet.token, remaining, Params(quote))
    }

    private fun Long.beam(): BigDecimal = toBigDecimal().movePointLeft(BeamAmount.DECIMALS)

    override suspend fun send(quote: Quote.Ready, recorder: SignedTransactionRecorder): SendOutcome {
        val adapter = adapterManager.getAdapterForWallet<BeamAdapter>(quote.wallet)
            ?: return AssetState.NotSent(SkipReason.Syncing)
        val access = access(quote.wallet, adapter) ?: return AssetState.NotSent(SkipReason.Syncing)
        // A new destination is quoted against the source's own address; that estimate must never be sent.
        val own = tryOrNull { access.session.receiveAddress.token } ?: return AssetState.NotSent(SkipReason.Syncing)
        if (quote.address == own) return AssetState.NotSent(SkipReason.SameAddress)
        val confirmed = outcomeOf { access.confirm(requireNotNull(quote.params as? Params).quote) }
        val outcome = confirmed.getOrElse { failure ->
            val reason = (failure as? BeamSendCoordinator.SendException)?.reason
            return if (reason in BEFORE_SUBMIT) {
                errorOutcome()
            } else {
                AssetState.Unacknowledged(emptyList())
            }
        }
        return when (outcome) {
            BeamSendCoordinator.Outcome.RetryLater -> AssetState.NotSent(SkipReason.Busy)
            is BeamSendCoordinator.Outcome.Recorded -> outcome.operation.resolution.toOutcome()
        }
    }

    private fun access(wallet: Wallet, adapter: BeamAdapter): BeamSendSession? {
        val session = owner.current ?: return null
        return BeamSendSession(wallet, session, adapter, owner, coordinator, offlineModeManager, dispatcherProvider)
            .takeIf { it.current }
    }

    // The node's acceptance is never reported back: only a completed transaction counts as sent.
    private fun BeamSendResolution.toOutcome(): SendOutcome = when (this) {
        BeamSendResolution.NotPrepared -> AssetState.NotSent(SkipReason.Error)
        is BeamSendResolution.Terminal -> when (status) {
            BeamTransactionStatus.Completed -> AssetState.Sent(listOf(transactionId))
            BeamTransactionStatus.Failed, BeamTransactionStatus.Canceled -> AssetState.NotSent(SkipReason.Error)
            else -> AssetState.Unacknowledged(listOf(transactionId))
        }
        is BeamSendResolution.Prepared -> AssetState.Unacknowledged(listOf(transactionId))
        is BeamSendResolution.Committing -> AssetState.Unacknowledged(listOf(transactionId))
        is BeamSendResolution.Submitted -> AssetState.Unacknowledged(listOf(transactionId))
        is BeamSendResolution.Indeterminate -> AssetState.Unacknowledged(listOf(transactionId))
    }

    private companion object {
        // Refusals of the coordinator's checks and of the SDK's prepare: no operation exists to commit later.
        val BEFORE_SUBMIT = setOf(
            Reason.SessionMismatch, Reason.NotReady, Reason.QuoteChanged,
            Reason.ContextUnavailable, Reason.InsufficientFunds, Reason.OnlineOnlyReceiver,
        )
    }
}

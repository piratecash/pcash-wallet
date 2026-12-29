package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.INativeBalanceProvider
import cash.p.terminal.core.ISendTonAdapter
import cash.p.terminal.core.adapters.BaseTonAdapter
import cash.p.terminal.core.adapters.TonAdapter
import cash.p.terminal.core.adapters.awaitSeqnoAbove
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferMapper.withState
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.tonAsset
import io.horizontalsystems.tonkit.FriendlyAddress
import io.horizontalsystems.tonkit.core.TonKit
import io.horizontalsystems.tonkit.models.SignedTonMessage
import java.math.BigDecimal
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

/**
 * TON sends everything in Max mode; a jetton pays its fee and forward amount in TON. An accepted message may still
 * not be applied, so a send counts once the wallet seqno moves past the one it was signed with.
 */
class TonEmergencySender(
    private val adapterManager: IAdapterManager,
    private val pendingRegistrar: PendingTransactionRegistrar,
    private val coinManager: ICoinManager,
    private val storage: EmergencyTransferStorage,
) : EmergencyAssetSender {

    /** [max]: the quoted Max amount; sent unchanged, it goes in Max mode so the kit takes the fee out of it. */
    internal class MaxParams(val max: BigDecimal) : SendParams

    override fun supports(wallet: Wallet): Boolean = wallet.token.tonAsset != null

    override suspend fun quote(wallet: Wallet, address: String, feeLevel: FeeLevel, confirmed: SendParams?): Quote {
        val adapter = adapterManager.getAdapterForWallet<ISendTonAdapter>(wallet)
            ?: return AssetState.Skipped(SkipReason.Syncing)
        adapter.balanceState.skipReason()?.let { return AssetState.Skipped(it) }
        waitSeconds(wallet)?.let { return AssetState.Skipped(SkipReason.Busy, it.toString()) }
        val ton = coinManager.feeToken(wallet) ?: return AssetState.Skipped(SkipReason.Unsupported)
        return when (adapter) {
            is TonAdapter -> tonQuote(wallet, adapter, address)
            else -> jettonQuote(wallet, adapter, address, ton)
        }
    }

    // Like the send screen's Max: the adapter's max amount makes the kit estimate Max mode to this recipient.
    private suspend fun tonQuote(wallet: Wallet, adapter: TonAdapter, address: String): Quote {
        val fee = adapter.estimateFee(adapter.maxSpendableBalance, FriendlyAddress.parse(address), memo = null).fee
        val amount = adapter.balanceData.available - fee
        if (amount.signum() <= 0) return AssetState.Skipped(SkipReason.BelowFee)
        return Quote.Ready(wallet, address, amount, fee, wallet.token, BigDecimal.ZERO, MaxParams(amount))
    }

    private suspend fun jettonQuote(wallet: Wallet, adapter: ISendTonAdapter, address: String, ton: Token): Quote {
        val balance = adapter.balanceData.available
        val estimate = adapter.estimateFee(balance, FriendlyAddress.parse(address), memo = null)
        val tonBalance = (adapter as? INativeBalanceProvider)?.nativeBalanceData?.available ?: BigDecimal.ZERO
        // The forward amount leaves the TON balance too: the native send after it must not count on it.
        val quote = Quote.Ready(wallet, address, balance, estimate.fee, ton, BigDecimal.ZERO, NoSendParams)
        return quote.copy(nativeCost = estimate.requiredTon).tokenQuote(tonBalance)
    }

    override suspend fun send(quote: Quote.Ready, recorder: SignedTransactionRecorder): SendOutcome {
        val adapter = adapterManager.getAdapterForWallet<ISendTonAdapter>(quote.wallet)
            ?: return AssetState.NotSent(SkipReason.Syncing)
        val tonKit = (adapter as? BaseTonAdapter)?.tonKit ?: return AssetState.NotSent(SkipReason.Unsupported)
        val prepared = outcomeOf {
            val seqno = tonKit.getAccountSeqno()
            val recipient = FriendlyAddress.parse(quote.address)
            val message = adapter.sign(sendAmount(adapter, quote), recipient, memo = null, seqno = seqno)
            pendingRegistrar.register(
                quote.pendingDraft(
                    adapterManager,
                    fromAddress = "",
                    toAddress = quote.address,
                    txHash = message.messageHash,
                )
            )
            seqno to message
        }
        val (seqno, message) = prepared.getOrElse { return errorOutcome() }
        val outcome = broadcast(adapter, tonKit, message, seqno)
        // Status bookkeeping only: it must not change what the network got. Only an applied 0 used the seqno up.
        if (seqno == 0 && outcome is AssetState.Sent) failureOf { replaceEarlierFirstMessages(quote.wallet) }
        return outcome
    }

    // Like the other unproven failures, the pending row stays: the message may still land.
    private suspend fun broadcast(
        adapter: ISendTonAdapter,
        tonKit: TonKit,
        message: SignedTonMessage,
        seqno: Int,
    ): SendOutcome {
        if (failureOf { adapter.send(message) } != null) {
            return AssetState.Unacknowledged(emptyList())
        }
        val applied = failureOf { tonKit.awaitSeqnoAbove(seqno) } == null
        return if (applied) AssetState.Sent(emptyList()) else AssetState.Unacknowledged(emptyList())
    }

    // The adapter sends its own max amount in Max mode; one the engine lowered is sent as is.
    private fun sendAmount(adapter: ISendTonAdapter, quote: Quote.Ready): BigDecimal {
        val max = (quote.params as? MaxParams)?.max ?: return quote.amount
        return if (quote.amount.compareTo(max) == 0) adapter.maxSpendableBalance else quote.amount
    }

    // Seqno 0 now means every earlier message of this wallet was signed with 0 too; only one of them can apply.
    private suspend fun replaceEarlierFirstMessages(wallet: Wallet) {
        storage.transfersFromSource(wallet.account.id).forEach { record ->
            record.attempts.filter { it.state == EmergencyTransferMapper.UNACKNOWLEDGED && it.isOfWallet(wallet) }
                .forEach { storage.updateAttempt(record.transfer.accountId, it.withState(AssetState.Replaced)) }
        }
    }

    // A still valid earlier message of this wallet could move its seqno: no new attempt until it expires.
    private suspend fun waitSeconds(wallet: Wallet): Long? {
        val now = Clock.System.now().toEpochMilliseconds()
        val newest = storage.transfersFromSource(wallet.account.id).flatMap { it.attempts }
            .filter { it.state in PENDING && it.isOfWallet(wallet) }
            .maxOfOrNull { it.startedAt } ?: return null
        val left = newest + MESSAGE_TTL.inWholeMilliseconds - now
        return if (left > 0) (left + 999) / 1000 else null
    }

    // One TON wallet per version: its jettons share its seqno.
    private fun EmergencyTransferAttempt.isOfWallet(wallet: Wallet): Boolean =
        TokenQuery.fromId(tokenQueryId)?.tonAsset?.version == wallet.token.tonAsset?.version

    private companion object {
        // TonRawTransactionBuilder.DEFAULT_TTL_SECONDS of the kit, which keeps it private.
        val MESSAGE_TTL = 5.minutes
        val PENDING = setOf(EmergencyTransferMapper.SENDING, EmergencyTransferMapper.UNACKNOWLEDGED)
    }
}

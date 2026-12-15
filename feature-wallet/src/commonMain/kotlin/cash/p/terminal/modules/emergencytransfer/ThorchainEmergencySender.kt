package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.adapters.thorchain.ThorchainAdapter
import cash.p.terminal.core.adapters.thorchain.ThorchainSendRefusedException
import cash.p.terminal.core.adapters.thorchain.ThorchainSendResult
import cash.p.terminal.core.managers.NotBroadcastException
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.thorchainkit.network.BroadcastError
import java.math.BigDecimal

/** RUNE and CACAO keep their network fee back; a THORChain or Maya token pays it in the native coin. */
class ThorchainEmergencySender(
    private val adapterManager: IAdapterManager,
    private val pendingRegistrar: PendingTransactionRegistrar,
    private val coinManager: ICoinManager,
) : EmergencyAssetSender {

    override fun supports(wallet: Wallet): Boolean = wallet.token.blockchainType in FAMILY

    override suspend fun quote(wallet: Wallet, address: String, feeLevel: FeeLevel, confirmed: SendParams?): Quote {
        val adapter = adapterManager.getAdapterForWallet<ThorchainAdapter>(wallet)
            ?: return AssetState.Skipped(SkipReason.Syncing)
        adapter.balanceState.skipReason()?.let { return AssetState.Skipped(it) }
        val native = coinManager.feeToken(wallet) ?: return AssetState.Skipped(SkipReason.Unsupported)
        val isNative = wallet.token == native
        val amount = if (isNative) adapter.maxSpendableBalance else adapter.balanceData.available
        val quote = Quote.Ready(wallet, address, amount, adapter.sendFee, native, BigDecimal.ZERO, NoSendParams)
        if (!isNative) return quote.tokenQuote(adapter.nativeBalanceData.available)
        return if (amount.signum() <= 0) AssetState.Skipped(SkipReason.BelowFee) else quote
    }

    override suspend fun send(quote: Quote.Ready, recorder: SignedTransactionRecorder): SendOutcome {
        val adapter = adapterManager.getAdapterForWallet<ThorchainAdapter>(quote.wallet)
            ?: return AssetState.NotSent(SkipReason.Syncing)
        val nativeBefore = adapter.nativeBalanceData.available
        val tracked = pendingRegistrar.trackedSend(
            quote.pendingDraft(adapterManager, fromAddress = "", toAddress = quote.address),
            ThorchainSendResult::txHash,
        ) { sendRefusingOnCheckTx(adapter, quote) }
        val result = tracked.result ?: return refusal(adapter, tracked)
        // The next send of the account signs with the sequence this one consumed.
        awaitNativeBalanceChange(adapter, nativeBefore)
        val hashes = listOf(result.txHash)
        return if (result.accepted) AssetState.Sent(hashes) else AssetState.Unacknowledged(hashes)
    }

    // The node had not counted the previous send yet: the engine sends again once the balance shows it.
    private suspend fun refusal(adapter: ThorchainAdapter, tracked: TrackedSend<ThorchainSendResult>): SendOutcome {
        if ((tracked.failure as? ThorchainSendRefusedException)?.staleSequence != true) {
            return tracked.failureOutcome(tracked.failure.isInsufficientFunds())
        }
        failureOf { adapter.refresh() }
        return AssetState.NotSent(SkipReason.StaleSequence)
    }

    private suspend fun sendRefusingOnCheckTx(adapter: ThorchainAdapter, quote: Quote.Ready): ThorchainSendResult =
        try {
            adapter.sendWithStatus(quote.amount, quote.address)
        } catch (e: BroadcastError) {
            // A codespace comes only with the node's CheckTx answer: the transaction never entered the mempool.
            // A failure found in a block has none and may still mean a spent sequence.
            throw if (e.codespace != null) NotBroadcastException(e) else e
        }

    private fun Throwable?.isInsufficientFunds(): Boolean =
        this is BroadcastError && codespace == SDK_CODESPACE && code == CODE_INSUFFICIENT_FUNDS

    private suspend fun awaitNativeBalanceChange(adapter: ThorchainAdapter, before: BigDecimal) {
        failureOf { adapter.refresh() }
        awaitBalanceChange(adapter.nativeBalanceUpdatedFlow, before) { adapter.nativeBalanceData.available }
    }

    private companion object {
        val FAMILY = setOf(BlockchainType.Thorchain, BlockchainType.Mayachain)
        const val SDK_CODESPACE = "sdk"

        // cosmos-sdk ErrInsufficientFunds
        const val CODE_INSUFFICIENT_FUNDS = 5
    }
}

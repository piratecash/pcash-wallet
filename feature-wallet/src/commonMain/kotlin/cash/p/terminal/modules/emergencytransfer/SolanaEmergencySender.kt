package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.ISendSolanaAdapter
import cash.p.terminal.core.adapters.SolanaAdapter
import cash.p.terminal.core.adapters.SplAdapter
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.network.binance.api.SolanaRpcApi
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.solanakit.SolanaKit
import io.horizontalsystems.solanakit.models.Address
import io.horizontalsystems.solanakit.transactions.WellKnownPrograms
import io.horizontalsystems.solanakit.transactions.associatedTokenAddress
import java.math.BigDecimal

/** SOL keeps the fee and its account rent back; an SPL token pays its fee, and a missing recipient account, in SOL. */
class SolanaEmergencySender(
    private val adapterManager: IAdapterManager,
    private val pendingRegistrar: PendingTransactionRegistrar,
    private val coinManager: ICoinManager,
    private val solanaRpcApi: SolanaRpcApi,
) : EmergencyAssetSender {

    override fun supports(wallet: Wallet): Boolean = wallet.token.blockchainType == BlockchainType.Solana &&
        (wallet.token.type == TokenType.Native || wallet.token.type is TokenType.Spl)

    override suspend fun quote(wallet: Wallet, address: String, feeLevel: FeeLevel, confirmed: SendParams?): Quote {
        val adapter = adapterManager.getAdapterForWallet<ISendSolanaAdapter>(wallet)
            ?: return AssetState.Skipped(SkipReason.Syncing)
        adapter.balanceState.skipReason()?.let { return AssetState.Skipped(it) }
        val sol = coinManager.feeToken(wallet) ?: return AssetState.Skipped(SkipReason.Unsupported)
        return when (adapter) {
            is SolanaAdapter -> {
                val amount = adapter.maxSpendableBalance
                if (amount.signum() <= 0) return AssetState.Skipped(SkipReason.BelowFee)
                Quote.Ready(wallet, address, amount, adapter.fee.value, sol, BigDecimal.ZERO, NoSendParams)
            }
            is SplAdapter -> Quote.Ready(
                wallet, address, adapter.balanceData.available, splCost(wallet, address), sol, BigDecimal.ZERO,
                NoSendParams,
            ).tokenQuote(adapter.nativeBalanceData.available)
            else -> AssetState.Skipped(SkipReason.Unsupported)
        }
    }

    // The kit creates the recipient's token account, and pays its rent, only when it is missing.
    private suspend fun splCost(wallet: Wallet, recipient: String): BigDecimal {
        val mint = (wallet.token.type as? TokenType.Spl)?.address ?: return SplAdapter.TRANSFER_REQUIRED_BALANCE
        return if (hasTokenAccount(recipient, mint)) SolanaKit.fee else SplAdapter.TRANSFER_REQUIRED_BALANCE
    }

    // An account that cannot be looked up counts as missing: its rent stays reserved.
    private suspend fun hasTokenAccount(owner: String, mint: String): Boolean = outcomeOf {
        WellKnownPrograms.TOKEN_PROGRAMS.any { program ->
            solanaRpcApi.getAccountInfo(associatedTokenAddress(owner, mint, program)) != null
        }
    }.getOrDefault(false)

    override suspend fun send(quote: Quote.Ready, recorder: SignedTransactionRecorder): SendOutcome {
        val adapter = adapterManager.getAdapterForWallet<ISendSolanaAdapter>(quote.wallet)
            ?: return AssetState.NotSent(SkipReason.Syncing)
        val to = tryOrNull { Address(quote.address) } ?: return AssetState.NotSent(SkipReason.AddressCheckFailed)
        val draft = quote.pendingDraft(adapterManager, fromAddress = "", toAddress = quote.address)
        // The kit signs and broadcasts in one call: a failure there may hide an accepted transaction.
        val tracked = pendingRegistrar.trackedSend(draft, { it.transaction.hash }) { adapter.send(quote.amount, to) }
        val hash = tracked.result?.transaction?.hash ?: return tracked.failureOutcome()
        return AssetState.Sent(listOf(hash))
    }
}

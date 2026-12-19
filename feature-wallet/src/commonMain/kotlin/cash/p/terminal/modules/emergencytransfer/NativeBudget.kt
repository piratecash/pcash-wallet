package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.INativeBalanceProvider
import cash.p.terminal.wallet.IAdapterManager
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal

/**
 * The native coin of one group, which pays the tokens' fees before it is sent itself. Tokens go by their own
 * send-time quotes; the estimate here only caps the native send while a token debit has not shown in the balance.
 */
internal class NativeBudget(private val balance: FeeBalance) {
    // The last balance a refresh showed, less the estimated costs no refresh has shown yet.
    private var remaining = balance.read()
    private var before = remaining
    private var charged = false
    private var seen = true

    /** Before each asset: waits, bounded, until the previous token's debit shows, so the next quote reads it. */
    suspend fun awaitDebit() {
        if (charged) {
            charged = false
            // After an unseen debit a later balance may still lack it: the estimate stays.
            if (!balance.awaitBelow(before)) seen = false else if (seen) remaining = balance.read()
        }
        before = balance.read()
    }

    fun debit(cost: BigDecimal) {
        remaining -= cost
        charged = true
    }

    /** The native coin's own quote once every token debit showed, else what the estimate leaves; null: nothing. */
    fun cap(amount: BigDecimal, fee: BigDecimal): BigDecimal? = if (seen) amount else nativeCap(amount, fee, remaining)
}

/** What the native coin may send when [left] is all it holds, its own fee included; null when nothing is left. */
internal fun nativeCap(amount: BigDecimal, fee: BigDecimal, left: BigDecimal): BigDecimal? =
    amount.min(left - fee).takeIf { it.signum() > 0 }

/** The balance an asset's fee comes from. */
internal class FeeBalance(private val updates: Flow<Unit>, val read: () -> BigDecimal) {
    suspend fun awaitChange(from: BigDecimal) = awaitBalanceChange(updates, from, read)
    suspend fun awaitBelow(snapshot: BigDecimal) = awaitBalance(updates) { read() < snapshot }
}

internal fun IAdapterManager.feeBalance(asset: PlannedAsset): FeeBalance? = if (asset.paysOwnFee) {
    getBalanceAdapterForWallet(asset.wallet)
        ?.let { adapter -> FeeBalance(adapter.balanceUpdatedFlow) { adapter.balanceData.available } }
} else {
    getAdapterForWallet<INativeBalanceProvider>(asset.wallet)
        ?.let { native -> FeeBalance(native.nativeBalanceUpdatedFlow) { native.nativeBalanceData.available } }
}

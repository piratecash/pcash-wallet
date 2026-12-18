package cash.p.terminal.modules.balance.monero

import cash.p.terminal.core.ISendMoneroAdapter
import cash.p.terminal.core.MoneroUnlockProgress
import cash.p.terminal.wallet.entities.BalanceData
import io.horizontalsystems.core.IAppNumberFormatter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.math.BigDecimal

data class MoneroAwaitingInfo(
    val total: BigDecimal,
    val available: BigDecimal,
    val awaiting: BigDecimal,
    val progress: MoneroUnlockProgress?,
)

/** Null when no funds await confirmations. */
fun moneroAwaitingInfo(balanceData: BalanceData, progress: MoneroUnlockProgress?): MoneroAwaitingInfo? {
    if (balanceData.timeLocked <= BigDecimal.ZERO) return null
    return MoneroAwaitingInfo(
        total = balanceData.total,
        available = balanceData.available,
        awaiting = balanceData.timeLocked,
        progress = progress,
    )
}

/** Reads wallet history on [io] only when funds await confirmations. */
suspend fun ISendMoneroAdapter.awaitingInfo(balanceData: BalanceData, io: CoroutineDispatcher): MoneroAwaitingInfo? {
    if (balanceData.timeLocked <= BigDecimal.ZERO) return null
    return moneroAwaitingInfo(balanceData, withContext(io) { unlockProgress() })
}

data class MoneroAwaitingAmounts(val total: String, val available: String, val awaiting: String)

fun MoneroAwaitingInfo.formatAmounts(
    numberFormatter: IAppNumberFormatter,
    coinCode: String,
    coinDecimals: Int,
) = MoneroAwaitingAmounts(
    total = numberFormatter.formatCoinFull(total, coinCode, coinDecimals),
    available = numberFormatter.formatCoinFull(available, coinCode, coinDecimals),
    awaiting = numberFormatter.formatCoinFull(awaiting, coinCode, coinDecimals),
)

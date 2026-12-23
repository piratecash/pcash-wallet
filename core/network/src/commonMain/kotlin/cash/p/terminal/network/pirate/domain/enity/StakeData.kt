package cash.p.terminal.network.pirate.domain.enity

import java.math.BigDecimal

data class StakePage(
    val items: List<Stake>,
    val totalCount: Int?,
)

data class Stake(
    val id: Long,
    val type: PayoutType,
    val balance: BigDecimal,
    val amount: BigDecimal,
    val createdAt: Long,
    val balancePrice: Map<String, String>,
    val amountPrice: Map<String, String>,
    val payout: StakePayout?,
)

enum class PayoutStatus { QUEUED, PROCESSING, SENT, CONFIRMED, LEGACY, UNKNOWN }

data class StakePayout(
    val status: PayoutStatus,
    val txId: String?,
    val sentAt: Long?,
    val confirmedAt: Long?,
)

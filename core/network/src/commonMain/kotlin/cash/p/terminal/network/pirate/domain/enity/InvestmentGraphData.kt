package cash.p.terminal.network.pirate.domain.enity

import java.math.BigDecimal

data class InvestmentGraphData(
    val points: List<PricePoint>
)

data class PricePoint(
    val value: BigDecimal,
    val balance: BigDecimal,
    val from: Long,
    val to: Long,
    val price: Map<String, String>,
    val balancePrice: Map<String, String>
)

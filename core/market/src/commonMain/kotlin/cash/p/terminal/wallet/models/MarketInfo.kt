package cash.p.terminal.wallet.models

import java.math.BigDecimal

data class MarketInfo(
    val fullCoin: cash.p.terminal.wallet.entities.FullCoin,
    val price: BigDecimal?,
    val priceChange1d: BigDecimal?,
    val priceChange24h: BigDecimal?,
    val priceChange7d: BigDecimal?,
    val priceChange30d: BigDecimal?,
    val marketCap: BigDecimal?,
    val totalVolume: BigDecimal?,
) {
    constructor(marketInfoRaw: MarketInfoRaw, fullCoin: cash.p.terminal.wallet.entities.FullCoin) : this(
        fullCoin,
        marketInfoRaw.price,
        marketInfoRaw.priceChange1d,
        marketInfoRaw.priceChange24h,
        marketInfoRaw.priceChange7d,
        marketInfoRaw.priceChange30d,
        marketInfoRaw.marketCap,
        marketInfoRaw.totalVolume,
    )
}

package cash.p.terminal.network.feerate.api

import java.math.BigDecimal

/** Rates are in coin units of 1e-8 per virtual byte (sat/vB). */
interface FeeRateApi {
    suspend fun bitcoinFeeRates(torEnabled: Boolean): BitcoinFeeRates

    /** Returns a static fallback rate on any request failure or after 5 s (15 s over Tor) without a response. */
    suspend fun litecoinFeeRate(torEnabled: Boolean): BigDecimal

    /** Returns a static fallback rate on any request failure or after 10 s without a response. */
    suspend fun dashFeeRate(torEnabled: Boolean): Int
}

/** fast ≥ standard ≥ slow ≥ minimum. */
data class BitcoinFeeRates(
    val fast: BigDecimal,
    val standard: BigDecimal,
    val slow: BigDecimal,
    val minimum: BigDecimal,
)

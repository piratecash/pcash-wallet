package cash.p.terminal.modules.multiswap

import cash.p.terminal.network.pirate.domain.useCase.FiatCurrencyRateService
import cash.p.terminal.wallet.Token
import io.horizontalsystems.core.CurrencyManager
import kotlinx.coroutines.withTimeoutOrNull
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Swaps worth less than $1 are not quoted by CEX providers. */
class CexMinimumAmount(
    private val assetFiatRateService: AssetFiatRateService,
    private val currencyManager: CurrencyManager,
    private val fiatCurrencyRateService: FiatCurrencyRateService,
) {
    @Volatile
    private var failedRateLookup: Pair<String, Instant>? = null

    /**
     * Token amount worth $1, rounded up for display, when [amount] is below it;
     * null when CEX may be quoted (enough, or price unknown).
     */
    suspend fun belowMinimum(token: Token, amount: BigDecimal): BigDecimal? =
        minimum(token)?.takeIf { amount < it }?.roundUpToSignificantDigits(4)

    private suspend fun minimum(token: Token): BigDecimal? {
        val currency = currencyManager.baseCurrency
        val price = assetFiatRateService.rate(token, currency)?.takeIf { it > BigDecimal.ZERO } ?: return null
        val oneUsd = oneUsdIn(currency.code) ?: return null
        // FiatService's arithmetic: a typed "$1" turns into exactly this amount.
        return oneUsd.divide(price, token.decimals, RoundingMode.DOWN)
    }

    /** A failed lookup is not retried for a minute, so an outage does not delay every DEX search. */
    private suspend fun oneUsdIn(currencyCode: String): BigDecimal? {
        val (failedCode, failedAt) = failedRateLookup ?: (null to Instant.DISTANT_PAST)
        if (failedCode == currencyCode && Clock.System.now() < failedAt + 1.minutes) return null
        val rate = withTimeoutOrNull(2.seconds) { fiatCurrencyRateService.usdtToCurrencyRate(currencyCode) }
        if (rate == null) failedRateLookup = currencyCode to Clock.System.now()
        return rate
    }
}

private fun BigDecimal.roundUpToSignificantDigits(digits: Int): BigDecimal =
    setScale(scale() - precision() + digits, RoundingMode.CEILING).stripTrailingZeros()

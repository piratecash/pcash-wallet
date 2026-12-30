package cash.p.terminal.modules.multiswap

import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.SwapProvidersOffer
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

/** Checks a typed amount against the minimums of the CEX providers, which the server sets in dollars. */
class CexMinimumAmount(
    private val assetFiatRateService: AssetFiatRateService,
    private val currencyManager: CurrencyManager,
    private val fiatCurrencyRateService: FiatCurrencyRateService,
) {
    @Volatile
    private var failedRateLookup: Pair<String, Instant>? = null

    suspend fun check(token: Token, amount: BigDecimal, providersOffer: SwapProvidersOffer) =
        CexAmountCheck(amount, token.decimals, price(token), providersOffer)

    private suspend fun price(token: Token): TokenPrice? {
        val currency = currencyManager.baseCurrency
        val price = assetFiatRateService.rate(token, currency)?.takeIf { it > BigDecimal.ZERO } ?: return null
        val oneUsd = oneUsdIn(currency.code) ?: return null
        return TokenPrice(price, oneUsd)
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

/** Both in the base currency. */
class TokenPrice(val oneToken: BigDecimal, val oneUsd: BigDecimal)

/** Null [price] limits no CEX: an unknown price must not cost the user a swap. */
class CexAmountCheck(
    private val amount: BigDecimal,
    private val decimals: Int,
    private val price: TokenPrice?,
    private val providersOffer: SwapProvidersOffer,
) {
    fun quotable(providers: List<IMultiSwapProvider>): List<IMultiSwapProvider> =
        providers.filter { unmetMinimum(it) == null }

    /** The minimum of [provider], rounded up for display, when the amount is below it. */
    fun unmetMinimum(provider: IMultiSwapProvider): BigDecimal? {
        val price = price ?: return null
        val minimumUsd = providersOffer.cexMinimumUsd(provider) ?: return null
        // FiatService's arithmetic: a typed "$1" turns into exactly the $1 minimum.
        val minimum = (minimumUsd * price.oneUsd).divide(price.oneToken, decimals, RoundingMode.DOWN)
        return minimum.takeIf { amount < it }?.roundUpToSignificantDigits(4)
    }
}

private fun BigDecimal.roundUpToSignificantDigits(digits: Int): BigDecimal =
    setScale(scale() - precision() + digits, RoundingMode.CEILING).stripTrailingZeros()

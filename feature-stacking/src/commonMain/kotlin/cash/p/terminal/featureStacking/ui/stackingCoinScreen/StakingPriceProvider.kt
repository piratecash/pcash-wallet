package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.network.pirate.domain.useCase.FiatCurrencyRateService
import java.math.BigDecimal

private const val USD = "USD"

/** Price of a staking coin in the given currency; null when it is unknown, never zero. */
internal class StakingPriceProvider(
    private val piratePlaceRepository: PiratePlaceRepository,
    private val fiatCurrencyRateService: FiatCurrencyRateService,
) {
    suspend fun price(type: StackingType, currencyCode: String): BigDecimal? {
        pricesIn(type, currencyCode)?.let { return it }
        // The server answers 400 for a currency it does not know: price in USD, then convert.
        if (currencyCode.equals(USD, ignoreCase = true)) return null
        val usdPrice = pricesIn(type, USD) ?: return null
        return usdTo(currencyCode)?.let { usdPrice * it }
    }

    /** USD -> [currencyCode] rate; null when unknown. */
    suspend fun usdTo(currencyCode: String): BigDecimal? = fiatCurrencyRateService.usdtToCurrencyRate(currencyCode)

    private suspend fun pricesIn(type: StackingType, currencyCode: String): BigDecimal? =
        piratePlaceRepository.getCoinsPriceChange(listOf(type.coinUid), currencyCode)
            ?.firstOrNull { it.uid == type.coinUid }
            ?.price
            ?.takeIf { it.signum() > 0 }
}

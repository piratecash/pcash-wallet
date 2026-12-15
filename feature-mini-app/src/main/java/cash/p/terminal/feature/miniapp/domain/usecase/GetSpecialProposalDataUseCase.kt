package cash.p.terminal.feature.miniapp.domain.usecase

import cash.p.terminal.feature.miniapp.data.api.MiniAppApi
import cash.p.terminal.feature.miniapp.data.api.toDomain
import cash.p.terminal.feature.miniapp.domain.model.CoinType
import cash.p.terminal.feature.miniapp.domain.model.SpecialProposalData
import cash.p.terminal.network.binance.api.BinanceApi
import cash.p.terminal.network.pirate.domain.enity.PeriodType
import cash.p.terminal.network.pirate.domain.enity.annualRoiPercent
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.premium.data.config.PremiumConfig
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.status.PremiumOverview
import cash.p.terminal.premium.domain.usecase.GetPremiumOverviewUseCase
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.eligibleForPremium
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

class GetSpecialProposalDataUseCase(
    private val currencyManager: CurrencyManager,
    private val numberFormatter: IAppNumberFormatter,
    private val miniAppApi: MiniAppApi,
    private val piratePlaceRepository: PiratePlaceRepository,
    private val marketKitWrapper: MarketKitWrapper,
    private val binanceApi: BinanceApi,
    private val getPremiumOverviewUseCase: GetPremiumOverviewUseCase,
    private val accountManager: IAccountManager,
    private val dispatcherProvider: DispatcherProvider
) {
    suspend operator fun invoke(
        selectedAccountId: String,
        jwt: String,
        endpoint: String,
        currencyCode: String
    ): SpecialProposalData = withContext(dispatcherProvider.io) {
        val account = checkNotNull(accountManager.account(selectedAccountId)) { "Premium overview is unavailable" }
        val overview = getPremiumOverviewUseCase(account)
        val eligible = account.eligibleForPremium()
        // Unknown holdings must not turn into "nothing held": the proposal would offer coins the user owns.
        // An account that cannot hold Premium has no holdings by design and is offered nothing to buy.
        val known = overview.holdings?.takeIf { overview.unreadCoin == null }
        val holdings = if (eligible) checkNotNull(known) { "Premium holdings are unknown" } else Holdings.ZERO
        val profileDeferred = async { miniAppApi.getUserProfile(jwt, endpoint) }

        val piratePrice = coinPrice(BlockchainType.PirateCash, currencyCode)
        val cosaPrice = coinPrice(BlockchainType.Cosanta, currencyCode)
        val pirate = offerFor(PremiumCoin.PIRATE, holdings, overview, piratePrice)
        val cosa = offerFor(PremiumCoin.COSA, holdings, overview, cosaPrice)

        val pirateCalcDeferred = async { calculatorData("pirate", pirate.stake) }
        val cosaCalcDeferred = async { calculatorData("cosa", cosa.stake) }

        val profile = profileDeferred.await().toDomain()
        val pirateCalcData = pirateCalcDeferred.await()
        val cosaCalcData = cosaCalcDeferred.await()

        // Calculate guaranteed bonus
        // 8 decimal places and take 5%
        val guaranteedBonus = profile.balance.movePointLeft(8)
            .multiply(BigDecimal("0.05"))
            .max(BigDecimal.ONE)
            .toInt()
        val guaranteedBonusFiat = formatFiat(BigDecimal(guaranteedBonus) * piratePrice)

        val pirateMonthlyData = pirateCalcData?.items?.find { it.periodType == PeriodType.MONTH }
        val cosaMonthlyData = cosaCalcData?.items?.find { it.periodType == PeriodType.MONTH }

        // Cheaper shortfall first; a coin already at its requirement is not offered.
        val missingCoins = listOf(CoinType.PIRATE to pirate, CoinType.COSA to cosa)
            .filter { (_, offer) -> eligible && offer.missing.isPositive() }
            .sortedBy { (_, offer) -> offer.missingFiat ?: BigDecimal.ZERO }
            .map { (coinType, _) -> coinType }

        SpecialProposalData(
            guaranteedBonus = guaranteedBonus,
            guaranteedBonusFiat = guaranteedBonusFiat,
            pirateNotEnough = pirate.formattedMissing("PIRATE"),
            pirateNotEnoughFiat = pirate.formattedMissingFiat(),
            pirateRoi = formatRoi(pirateCalcData?.annualRoiPercent(pirate.stake)),
            pirateMonthlyIncome = formatCoinAmount(pirateMonthlyData?.amount ?: 0.0, "PIRATE"),
            pirateMonthlyIncomeFiat = formatFiat(BigDecimal(pirateMonthlyData?.amount ?: 0.0) * piratePrice),
            cosaNotEnough = cosa.formattedMissing("COSA"),
            cosaNotEnoughFiat = cosa.formattedMissingFiat(),
            cosaRoi = formatRoi(cosaCalcData?.annualRoiPercent(cosa.stake)),
            cosaMonthlyIncome = formatCoinAmount(cosaMonthlyData?.amount ?: 0.0, "COSA"),
            cosaMonthlyIncomeFiat = formatFiat(BigDecimal(cosaMonthlyData?.amount ?: 0.0) * cosaPrice),
            missingCoins = missingCoins,
            hasPremium = overview.status.isPremium() ?: (eligible && missingCoins.isEmpty())
        )
    }

    /** [missing] is null while today's price is unknown. */
    private class CoinOffer(val missing: BigDecimal?, val missingFiat: BigDecimal?, val stake: Double)

    private fun offerFor(
        coin: PremiumCoin,
        holdings: Holdings,
        overview: PremiumOverview,
        fiatPrice: BigDecimal
    ): CoinOffer {
        val held = holdings[coin]
        // Before the snapshot either old threshold alone grants Premium, as the Premium page offers.
        val (missing, required) = if (overview.beforeSnapshot == true) {
            coin.legacyShortfallUnits(held).toCoins() to coin.legacyMinimumUnits.toCoins()
        } else {
            overview.today.missingCoins(coin, held)?.toBigDecimal() to
                (overview.today.requiredCoins(coin)?.toBigDecimal() ?: BigDecimal.ONE)
        }
        val heldCoins = held.toCoins()
        return CoinOffer(missing, missing?.let { it * fiatPrice }, heldCoins.max(required).toDouble())
    }

    private fun BigDecimal?.isPositive(): Boolean = this != null && signum() > 0

    private fun BigInteger.toCoins(): BigDecimal = BigDecimal(this).movePointLeft(COIN_DECIMALS)

    private fun CoinOffer.formattedMissing(symbol: String): String =
        missing?.let { numberFormatter.formatCoinFull(it, symbol, COIN_DECIMALS) } ?: "-"

    private fun CoinOffer.formattedMissingFiat(): String = missingFiat?.let(::formatFiat) ?: "-"

    private fun PremiumRuleStatus?.isPremium(): Boolean? = this?.let { it != PremiumRuleStatus.NONE }

    private fun coinPrice(blockchainType: BlockchainType, currencyCode: String): BigDecimal =
        marketKitWrapper.coinPrice(blockchainType.uid, currencyCode)?.value ?: BigDecimal.ZERO

    private suspend fun calculatorData(coin: String, stake: Double) =
        tryOrNull { piratePlaceRepository.getCalculatorData(coin, stake) }

    suspend fun getPirateCosaBalances(evmAddress: String?): Pair<BigDecimal, BigDecimal> =
        withContext(dispatcherProvider.io) {
            if (evmAddress == null) return@withContext BigDecimal.ZERO to BigDecimal.ZERO

            val pirateDeferred = async {
                getRemoteBalance(
                    PremiumConfig.PIRATE_CONTRACT_ADDRESS,
                    evmAddress,
                    PremiumConfig.COIN_TYPE_PIRATE
                )
            }
            val cosaDeferred = async {
                getRemoteBalance(
                    PremiumConfig.COSANTA_CONTRACT_ADDRESS,
                    evmAddress,
                    PremiumConfig.COIN_TYPE_COSANTA
                )
            }
            pirateDeferred.await() to cosaDeferred.await()
        }

    private suspend fun getRemoteBalance(
        contractAddress: String,
        address: String,
        coinType: String
    ): BigDecimal {
        return binanceApi.getTokenBalance(
            contractAddress = contractAddress,
            walletAddress = address
        )?.balance ?: runCatching {
            piratePlaceRepository.getInvestmentData(coinType, address)
                .balance.toBigDecimal()
        }.getOrNull() ?: BigDecimal.ZERO
    }

    private fun formatFiat(amount: BigDecimal): String {
        val currency = currencyManager.baseCurrency
        return numberFormatter.formatFiatShort(amount, currency.symbol, currency.decimal)
    }

    private fun formatCoinAmount(amount: Double, symbol: String): String {
        val formatted = BigDecimal(amount).setScale(4, RoundingMode.HALF_UP)
        return "+$formatted $symbol"
    }

    private companion object {
        const val COIN_DECIMALS = 8
    }

    private fun formatRoi(roiPercent: Double?): String = roiPercent
        ?.let { "${BigDecimal(it).setScale(1, RoundingMode.FLOOR)}%" }
        ?: "-"
}

package cash.p.terminal.feature.miniapp.domain.usecase

import cash.p.terminal.feature.miniapp.data.api.MiniAppApi
import cash.p.terminal.feature.miniapp.data.api.ProfileResponseDto
import cash.p.terminal.feature.miniapp.domain.model.CoinType
import cash.p.terminal.network.binance.api.BinanceApi
import cash.p.terminal.network.pirate.domain.enity.CalculatorData
import cash.p.terminal.network.pirate.domain.enity.CalculatorItemData
import cash.p.terminal.network.pirate.domain.enity.PeriodType
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.status.PremiumDayPrices
import cash.p.terminal.premium.domain.status.PremiumOverview
import cash.p.terminal.premium.domain.usecase.GetPremiumOverviewUseCase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.models.CoinPrice
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GetSpecialProposalDataUseCaseTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val dispatcherProvider = object : DispatcherProvider {
        override val io: CoroutineDispatcher = dispatcher
        override val default: CoroutineDispatcher = dispatcher
        override val main: CoroutineDispatcher = dispatcher
        override val applicationScope: CoroutineScope = CoroutineScope(dispatcher)
    }

    private val currencyManager = mockk<CurrencyManager>()
    private val numberFormatter = mockk<IAppNumberFormatter>(relaxed = true)
    private val miniAppApi = mockk<MiniAppApi>()
    private val piratePlaceRepository = mockk<PiratePlaceRepository>()
    private val marketKitWrapper = mockk<MarketKitWrapper>()
    private val binanceApi = mockk<BinanceApi>()
    private val getPremiumOverviewUseCase = mockk<GetPremiumOverviewUseCase>()
    private val accountManager = mockk<IAccountManager>()

    private val useCase = GetSpecialProposalDataUseCase(
        currencyManager = currencyManager,
        numberFormatter = numberFormatter,
        miniAppApi = miniAppApi,
        piratePlaceRepository = piratePlaceRepository,
        marketKitWrapper = marketKitWrapper,
        binanceApi = binanceApi,
        getPremiumOverviewUseCase = getPremiumOverviewUseCase,
        accountManager = accountManager,
        dispatcherProvider = dispatcherProvider
    )

    /**
     * The calculator is asked for the income of a concrete stake, so its answer scales with
     * the requested amount. ROI is a rate and must stay [YEARLY_RATE] whatever the stake is.
     */
    private fun stubBalances(
        pirate: BigDecimal,
        cosa: BigDecimal,
        status: PremiumRuleStatus = PremiumRuleStatus.NONE,
        account: Account = eligibleAccount,
    ) {
        every { accountManager.account(ACCOUNT_ID) } returns account
        coEvery { getPremiumOverviewUseCase(account) } returns overview(
            Holdings(pirate.movePointRight(8).toBigInteger(), cosa.movePointRight(8).toBigInteger()),
            status,
        )
        coEvery { miniAppApi.getUserProfile(any(), any()) } returns ProfileResponseDto(
            balance = "0",
            isPremium = false
        )
        every { marketKitWrapper.coinPrice(any(), any()) } returns null
        every { currencyManager.baseCurrency } returns Currency("USD", "$", 2)
        coEvery { piratePlaceRepository.getCalculatorData(any(), any()) } answers {
            val yearly = secondArg<BigDecimal>() * YEARLY_RATE
            val monthly = yearly.divide(BigDecimal(12), 8, RoundingMode.HALF_UP)
            CalculatorData(
                items = listOf(
                    CalculatorItemData(PeriodType.YEAR, yearly, emptyMap()),
                    CalculatorItemData(PeriodType.MONTH, monthly, emptyMap())
                )
            )
        }
    }

    private val eligibleAccount = Account(
        id = ACCOUNT_ID,
        name = "Main",
        type = AccountType.HardwareCard("card", 1, "key", 0),
        origin = AccountOrigin.Created,
        level = 0,
    )

    private suspend fun proposal() = useCase(ACCOUNT_ID, "jwt", "https://example.com/", "USD")

    @Test
    fun invoke_pirateWorthMinimumCosaShort_offersOnlyCosaWithNewTermAmount() = runTest(dispatcher) {
        stubBalances(pirate = BigDecimal(5_000), cosa = BigDecimal(30))

        val result = proposal()

        assertEquals(listOf(CoinType.COSA), result.missingCoins)
        verify { numberFormatter.formatCoinFull(BigDecimal(20), "COSA", 8) }
    }

    @Test
    fun invoke_bothShort_offersBothCheaperFirst() = runTest(dispatcher) {
        stubBalances(pirate = BigDecimal.ZERO, cosa = BigDecimal(45))
        stubFiatPrice(BlockchainType.PirateCash, BigDecimal("0.02"))
        stubFiatPrice(BlockchainType.Cosanta, BigDecimal(2))

        val result = proposal()

        assertEquals(listOf(CoinType.COSA, CoinType.PIRATE), result.missingCoins)
        assertFalse(result.hasPremium)
    }

    @Test(expected = IllegalStateException::class)
    fun invoke_holdingsUnknown_failsInsteadOfOfferingEverything() = runTest(dispatcher) {
        stubBalances(pirate = BigDecimal.ZERO, cosa = BigDecimal.ZERO)
        coEvery { getPremiumOverviewUseCase(eligibleAccount) } returns
            overview(Holdings.ZERO, PremiumRuleStatus.NONE).copy(holdings = null)

        proposal()
    }

    @Test(expected = IllegalStateException::class)
    fun invoke_oneCoinUnread_failsInsteadOfOfferingIt() = runTest(dispatcher) {
        stubBalances(pirate = BigDecimal.ZERO, cosa = BigDecimal.ZERO)
        val cosaGrants = Holdings(BigInteger.ZERO, PremiumCoin.COSA.legacyMinimumUnits)
        coEvery { getPremiumOverviewUseCase(eligibleAccount) } returns overview(cosaGrants, PremiumRuleStatus.LEGACY)
            .copy(beforeSnapshot = true, unreadCoin = PremiumCoin.PIRATE)

        proposal()
    }

    @Test
    fun invoke_missingPrice_coinIsNotOffered() = runTest(dispatcher) {
        stubBalances(pirate = BigDecimal.ZERO, cosa = BigDecimal(1_000))
        val cosa = BigDecimal(1_000).movePointRight(8).toBigInteger()
        val known = overview(Holdings(BigInteger.ZERO, cosa), PremiumRuleStatus.NONE)
        val noPiratePrice = mapOf(PremiumCoin.PIRATE to null, PremiumCoin.COSA to BigDecimal(2))
        coEvery { getPremiumOverviewUseCase(eligibleAccount) } returns
            known.copy(today = known.today.copy(prices = noPiratePrice))

        assertTrue(proposal().missingCoins.isEmpty())
    }

    @Test
    fun invoke_ineligibleAccountWithoutHoldings_offersNothingInsteadOfFailing() = runTest(dispatcher) {
        val ineligible = eligibleAccount.copy(type = AccountType.EvmPrivateKey(BigInteger.ONE))
        stubBalances(pirate = BigDecimal.ZERO, cosa = BigDecimal.ZERO, account = ineligible)
        coEvery { getPremiumOverviewUseCase(ineligible) } returns
            overview(Holdings.ZERO, PremiumRuleStatus.NONE).copy(holdings = null)

        val result = proposal()

        assertTrue(result.missingCoins.isEmpty())
        assertFalse(result.hasPremium)
    }

    @Test
    fun invoke_beforeSnapshotBelowBothOldThresholds_offersTheOldThresholds() = runTest(dispatcher) {
        stubBalances(pirate = BigDecimal(5_000), cosa = BigDecimal(50))
        val known = overview(Holdings(units(5_000), units(50)), PremiumRuleStatus.NONE)
        coEvery { getPremiumOverviewUseCase(eligibleAccount) } returns known.copy(beforeSnapshot = true)

        val result = proposal()

        assertEquals(setOf(CoinType.PIRATE, CoinType.COSA), result.missingCoins.toSet())
        assertFalse(result.hasPremium)
        verify { numberFormatter.formatCoinFull(match { it.compareTo(BigDecimal(50)) == 0 }, "COSA", 8) }
    }

    @Test
    fun invoke_legacyHolder_hasPremium() = runTest(dispatcher) {
        stubBalances(pirate = BigDecimal(10_000), cosa = BigDecimal.ZERO, status = PremiumRuleStatus.LEGACY)

        assertTrue(proposal().hasPremium)
    }

    @Test
    fun invoke_balancesBelowMinimum_roiIsYearlyRate() = runTest(dispatcher) {
        stubBalances(pirate = BigDecimal.ZERO, cosa = BigDecimal.ZERO)

        val result = proposal()

        assertEquals(EXPECTED_ROI, result.pirateRoi)
        assertEquals(EXPECTED_ROI, result.cosaRoi)
    }

    @Test
    fun invoke_cosaBalanceAboveMinimum_roiStaysYearlyRate() = runTest(dispatcher) {
        stubBalances(
            pirate = BigDecimal.ZERO,
            cosa = BigDecimal(1_000)
        )

        assertEquals(EXPECTED_ROI, proposal().cosaRoi)
    }

    @Test
    fun invoke_pirateBalanceAboveMinimum_roiStaysYearlyRate() = runTest(dispatcher) {
        stubBalances(
            pirate = BigDecimal(100_000),
            cosa = BigDecimal.ZERO
        )

        assertEquals(EXPECTED_ROI, proposal().pirateRoi)
    }

    private fun units(coins: Long): BigInteger = BigDecimal(coins).movePointRight(8).toBigInteger()

    private fun stubFiatPrice(blockchainType: BlockchainType, price: BigDecimal) {
        every { marketKitWrapper.coinPrice(blockchainType.uid, any()) } returns mockk<CoinPrice> {
            every { value } returns price
        }
    }

    private fun overview(holdings: Holdings, status: PremiumRuleStatus) = PremiumOverview(
        address = ADDRESS,
        beforeSnapshot = false,
        status = status,
        holdings = holdings,
        legacyPirateOk = false,
        legacyCosaOk = false,
        legacyLost = false,
        activatedDay = null,
        trial = null,
        // $100 is 5,000 PIRATE or 50 COSA.
        today = PremiumDayPrices(
            dayEpochSeconds = 0,
            prices = mapOf(PremiumCoin.PIRATE to BigDecimal("0.02"), PremiumCoin.COSA to BigDecimal(2)),
        ),
        countdown = null,
    )

    private companion object {
        const val ACCOUNT_ID = "account-id"
        const val ADDRESS = "0x0000000000000000000000000000000000000001"
        val YEARLY_RATE = BigDecimal(4)
        const val EXPECTED_ROI = "400.0%"
    }
}

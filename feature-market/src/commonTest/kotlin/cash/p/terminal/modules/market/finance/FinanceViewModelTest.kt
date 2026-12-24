package cash.p.terminal.modules.market.finance

import cash.p.terminal.modules.market.data.HoldingWallet
import cash.p.terminal.modules.market.data.MarketHolding
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.data.MarketWalletHoldings
import cash.p.terminal.modules.market.favorites.MarketFavoritesMenuService
import cash.p.terminal.modules.market.home.EmptyReason
import cash.p.terminal.modules.market.home.FakeFormatter
import cash.p.terminal.modules.market.home.FakeMarketSettingsStore
import cash.p.terminal.modules.market.home.FakePlaces
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.HIDDEN_BALANCE
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.marketCoin
import cash.p.terminal.modules.market.settings.MarketHomeSettings
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.enity.CalculatorData
import cash.p.terminal.network.pirate.domain.enity.CalculatorItemData
import cash.p.terminal.network.pirate.domain.enity.PeriodType
import cash.p.terminal.network.pirate.domain.enity.StakingRoi
import cash.p.terminal.network.pirate.domain.enity.StakingRoiStatus
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.wallet.PirateContracts
import cash.p.terminal.wallet.StackingType
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode

@OptIn(ExperimentalCoroutinesApi::class)
class FinanceViewModelTest {

    private val scheduler = TestCoroutineScheduler()
    private val places = FakePlaces()
    private val settings = FakeMarketSettingsStore().let {
        MarketHomeSettings(it, MarketFavoritesMenuService(it, mockk(relaxed = true)))
    }
    private val usd = Currency("USD", "$", 2)
    private val currencyManager = mockk<CurrencyManager> {
        every { baseCurrency } returns usd
        every { currencies } returns listOf(usd)
        every { baseCurrencyUpdatedFlow } returns MutableSharedFlow()
    }
    private val holdings = MutableStateFlow(holdings())
    private val walletHoldings = object : MarketWalletHoldings {
        override fun observe() = holdings
    }

    @Before
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher(scheduler))

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val piratePlaces = mockk<PiratePlaceRepository> {
        coEvery { getStakingRoi() } returns mapOf("piratecash" to StakingRoi(BigDecimal(5), StakingRoiStatus.AVAILABLE))
        coEvery { getCalculatorData(any(), any()) } answers { calculator(secondArg()) }
    }

    private fun createViewModel(tab: FinanceTab = FinanceTab.Portfolio) = FinanceViewModel(
        tab, places, walletHoldings, settings, currencyManager, piratePlaces, FakeFormatter(),
    ).also { scheduler.advanceUntilIdle() }

    /** A day earns a hundredth of the stake. */
    private fun calculator(stake: BigDecimal) = CalculatorData(
        listOf(PeriodType.DAY to 1, PeriodType.WEEK to 7, PeriodType.MONTH to 30, PeriodType.YEAR to 365).map {
            CalculatorItemData(it.first, stake.divide(BigDecimal(100)) * BigDecimal(it.second), mapOf("usd" to 0.5))
        },
    )

    private fun FinanceViewModel.settled(): FinanceState {
        scheduler.advanceUntilIdle()
        return uiState.value
    }

    private fun holdings(vararg items: MarketHolding, isTotalHidden: Boolean = false, hasAccount: Boolean = true) =
        MarketHoldings("account".takeIf { hasAccount }, "USD", isTotalHidden, items.toList())

    private fun FinanceViewModel.staking(): StakingState = settled().staking

    private fun holding(
        uid: String,
        value: String,
        isHidden: Boolean = false,
        isCustom: Boolean = false,
        wallets: List<HoldingWallet> = emptyList(),
    ) = MarketHolding(
        coinUid = uid, symbol = uid.uppercase(), name = uid, imageUrl = null, isCustom = isCustom,
        amount = BigDecimal(value), price = BigDecimal.ONE, value = BigDecimal(value),
        countedValue = BigDecimal(value), isPartlyExcluded = false, isHidden = isHidden, wallets = wallets,
    )

    private fun wallet(type: TokenType, blockchain: BlockchainType, value: String, isHidden: Boolean = false) =
        HoldingWallet(
            wallet = mockk<Wallet> {
                every { token.type } returns type
                every { token.blockchainType } returns blockchain
            },
            isSynced = true, isEmpty = false, amount = BigDecimal(value), isHidden = isHidden,
        )

    private fun bep20(contract: String, value: String, isHidden: Boolean = false) =
        wallet(TokenType.Eip20(contract), BlockchainType.BinanceSmartChain, value, isHidden)

    /** PIRATE held on its BEP-20 staking wallet only; [isHidden] hides that wallet, not the coin. */
    private fun pirate(value: String, isHidden: Boolean = false) =
        holding("piratecash", value, wallets = listOf(bep20(PirateContracts.PIRATE_CONTRACT, value, isHidden)))

    private fun answer(vararg changes: Pair<String, Map<ChartPeriod, String>>) {
        places.byIdsHandler = { ids ->
            changes.filter { it.first in ids }.map { marketCoin(it.first, changes = it.second) }
        }
    }

    @Test
    fun portfolio_emptyBalances_areLeftOutAndTheRestGoesByValue() {
        holdings.value = holdings(holding("small", "20"), holding("empty", "0"), holding("big", "80"))

        val portfolio = createViewModel().uiState.value.portfolio

        assertEquals(listOf("big", "small"), portfolio.rows.map { it.id })
        assertEquals(listOf(80, 20), portfolio.rows.map { it.holding.share?.toInt() })
        assertEquals(listOf(true, true), portfolio.rows.map { it.shareText.orEmpty().endsWith("%") })
    }

    @Test
    fun portfolio_change_isCountedFromMoneyAndFollowsThePeriodWithoutARequest() {
        holdings.value = holdings(holding("a", "150"), holding("b", "50"))
        answer(
            "a" to mapOf(ChartPeriod.DAY to "50", ChartPeriod.WEEK to "0"),
            "b" to mapOf(ChartPeriod.DAY to "-50", ChartPeriod.WEEK to "100"),
        )
        val viewModel = createViewModel()

        // 100 + 100 became 150 + 50, though the percents of the coins do not cancel out by weight.
        assertEquals(0, viewModel.settled().portfolio.summary?.change?.number()?.signum())

        places.byIdsHandler = { error("no request expected") }
        settings.setPeriod(ChartPeriod.WEEK)
        val week = viewModel.settled()

        assertEquals(ChartPeriod.WEEK, week.portfolio.period)
        // 150 + 25 became 200.
        val change = week.portfolio.summary?.change?.number()
        assertEquals(BigDecimal("14.28"), change?.setScale(2, RoundingMode.DOWN))
        assertEquals(LoadStatus.Content, week.status)
    }

    @Test
    fun portfolio_hiddenBalances_haveNoNumbers() {
        holdings.value = holdings(holding("a", "10", isHidden = true), isTotalHidden = true)
        answer("a" to mapOf(ChartPeriod.DAY to "5"))

        val portfolio = createViewModel().uiState.value.portfolio
        val row = portfolio.rows.single()

        assertTrue(row.holding.isHidden)
        assertNull(row.holding.value)
        assertNull(row.holding.amount)
        assertNull(row.holding.share)
        assertNull(row.shareText)
        assertNull(portfolio.summary?.total)
        assertNull(portfolio.summary?.change)
    }

    @Test
    fun portfolio_ownToken_isNotAskedForAndHasNoPage() {
        var asked = emptyList<String>()
        places.byIdsHandler = { ids -> emptyList<MarketCoin>().also { asked = ids } }
        holdings.value = holdings(holding("custom", "10", isCustom = true))

        val row = createViewModel().uiState.value.portfolio.rows.single()

        assertFalse(row.canOpen)
        assertEquals(GAP, row.change.text)
        assertEquals(ECOSYSTEM_COINS, asked)
    }

    @Test
    fun portfolio_marketRequestFailed_balancesStayAndRetryBringsTheChange() {
        holdings.value = holdings(holding("a", "10"))
        places.byIdsHandler = { error("no network") }
        val viewModel = createViewModel()
        val failed = viewModel.uiState.value

        assertEquals(LoadStatus.Error, failed.status)
        assertEquals("$10", failed.portfolio.summary?.total)
        assertEquals(GAP, failed.portfolio.rows.single().change.text)

        answer("a" to mapOf(ChartPeriod.DAY to "5"))
        viewModel.onRetry()

        assertEquals("+5%", viewModel.settled().portfolio.rows.single().change.text)
    }

    @Test
    fun portfolio_nothingHeld_tellsWhy() {
        val viewModel = createViewModel()
        assertEquals(EmptyReason.NoWalletCoins, viewModel.uiState.value.portfolio.emptyReason)
        assertNull(viewModel.uiState.value.portfolio.summary)

        holdings.value = holdings(hasAccount = false)
        assertEquals(EmptyReason.NoWalletAccount, viewModel.settled().portfolio.emptyReason)

        holdings.value = holdings().copy(isLoading = true)
        val loading = viewModel.settled().portfolio
        assertTrue(loading.isLoading)
        assertNull(loading.emptyReason)
    }

    @Test
    fun ecosystem_keepsItsOrderAndOnlyWrappedDashIsCompared() {
        places.byIdsHandler = { ids -> ids.reversed().map { marketCoin(it, rank = 7, cap = "5", volume = "3") } }

        val coins = createViewModel().uiState.value.ecosystem

        assertEquals(ECOSYSTEM_COINS, coins.map { it.id })
        assertEquals(listOf(null, null, "dash"), coins.map { it.compareWith })
        assertEquals(7, coins.first().facts.rank)
    }

    @Test
    fun ecosystem_changeIsForTheDayWhateverThePeriodIs() {
        answer("dash" to emptyMap(), "wdash" to mapOf(ChartPeriod.DAY to "5", ChartPeriod.WEEK to "9"))
        settings.setPeriod(ChartPeriod.WEEK)

        assertEquals("+5%", createViewModel().uiState.value.ecosystem.single().change.text)
    }

    @Test
    fun onStakeInput_coinsKeepTheirOwnAmounts() {
        val viewModel = createViewModel(FinanceTab.Staking)

        viewModel.onStakeInput("250")
        viewModel.onSelectStakingCoin(StackingType.COSANTA)
        val cosa = viewModel.staking()
        viewModel.onStakeInput("7")
        viewModel.onSelectStakingCoin(StackingType.PCASH)

        assertEquals(StackingType.COSANTA.exampleAmount.toPlainString(), cosa.input)
        assertEquals("250", viewModel.staking().input)
        assertEquals("+2.5", viewModel.staking().rows.first().coin)
    }

    @Test
    fun onStakeInput_outOfTheRule_showsTheErrorKeepsTheTextAndAsksNothing() {
        val viewModel = createViewModel(FinanceTab.Staking)
        clearMocks(piratePlaces, answers = false)

        val texts = listOf("0", "-1", "abc", "12345678", "1.1234567", "00000001", "1.1234560", "1.0000000", ".5")
        val states = texts.map { text -> viewModel.onStakeInput(text).let { viewModel.staking() } }

        assertEquals(texts, states.map { it.input })
        assertTrue(states.all { it.isInvalid })
        assertTrue(states.all { state -> state.rows.all { it.coin == GAP && it.fiat == GAP } })
        coVerify(exactly = 0) { piratePlaces.getCalculatorData(any(), any()) }
    }

    @Test
    fun onStakeInput_emptyField_hasNoResultAndNoError() {
        val viewModel = createViewModel(FinanceTab.Staking)

        viewModel.onStakeInput("")
        val state = viewModel.staking()

        assertFalse(state.isInvalid)
        assertEquals(GAP, state.rows.first().coin)
        assertEquals(LoadStatus.Content, state.status)
    }

    @Test
    fun onStakeInput_limitsOfTheRule_areAccepted() {
        val viewModel = createViewModel(FinanceTab.Staking)

        val accepted = listOf("0.000001", "9999999.999999", "9 999 999,5").map { text ->
            viewModel.onStakeInput(text)
            !viewModel.staking().isInvalid
        }

        assertEquals(listOf(true, true, true), accepted)
    }

    @Test
    fun onStakeInput_validAfterWrong_bringsTheResultBack() {
        val viewModel = createViewModel(FinanceTab.Staking)
        viewModel.onStakeInput("0")

        viewModel.onStakeInput("300")
        val state = viewModel.staking()

        assertFalse(state.isInvalid)
        assertEquals(listOf("+3", "+21", "+90", "+1095"), state.rows.map { it.coin })
        assertEquals("+0.5", state.rows.first().fiat)
    }

    @Test
    fun calculator_failedRequest_showsErrorAndRetryRecovers() {
        coEvery { piratePlaces.getCalculatorData(any(), any()) } throws IllegalStateException("down")
        val viewModel = createViewModel(FinanceTab.Staking)
        assertEquals(LoadStatus.Error, viewModel.staking().status)

        coEvery { piratePlaces.getCalculatorData(any(), any()) } answers { calculator(secondArg()) }
        viewModel.onRetry()

        val state = viewModel.staking()
        assertEquals(LoadStatus.Content, state.status)
        assertEquals("+100", state.rows.first().coin)
    }

    @Test
    fun calculator_rateComesFromRoiAndPriceGivesTheWorth() {
        answer("piratecash" to emptyMap())
        val viewModel = createViewModel(FinanceTab.Staking)
        val pirate = viewModel.staking()
        viewModel.onSelectStakingCoin(StackingType.COSANTA)

        assertEquals(StakingRate.Percent("5%"), pirate.rate)
        assertEquals("≈ $10000", pirate.worth)
        assertEquals(StakingRate.Unknown, viewModel.staking().rate)
    }

    @Test
    fun calculator_priceReloadFails_worthIsAGapAndRetryBringsItBack() {
        answer("piratecash" to emptyMap())
        val viewModel = createViewModel(FinanceTab.Staking)
        val answered = viewModel.staking()

        places.byIdsHandler = { error("no network") }
        viewModel.onRetry()
        val failed = viewModel.staking()
        answer("piratecash" to emptyMap())
        viewModel.onRetry()

        assertEquals(listOf("≈ $10000", GAP), listOf(answered.worth, failed.worth))
        assertEquals(listOf(LoadStatus.Content, StakingRate.Percent("5%")), listOf(failed.status, failed.rate))
        assertTrue(failed.canRetry)
        assertEquals("≈ $10000", viewModel.staking().worth)
        assertFalse(viewModel.staking().canRetry)
    }

    @Test
    fun roi_failedWhileTheCalculatorWorks_offersRetryThatBringsTheRate() {
        val answer = mapOf("piratecash" to StakingRoi(BigDecimal(5), StakingRoiStatus.AVAILABLE))
        coEvery { piratePlaces.getStakingRoi() } throws IllegalStateException("down")
        val viewModel = createViewModel(FinanceTab.Staking)
        val failed = viewModel.staking()

        coEvery { piratePlaces.getStakingRoi() } returns answer
        viewModel.onRetry()

        assertEquals(LoadStatus.Content, failed.status)
        assertEquals(StakingRate.Failed, failed.rate)
        assertTrue(failed.canRetry)
        assertEquals(StakingRate.Percent("5%"), viewModel.staking().rate)
        assertFalse(viewModel.staking().canRetry)
    }

    @Test
    fun roi_reloadFailsAfterAnAnswer_formerRateIsNotShown() {
        coEvery { piratePlaces.getCalculatorData(any(), any()) } throws IllegalStateException("down")
        val viewModel = createViewModel(FinanceTab.Staking)
        val answered = viewModel.staking().rate

        coEvery { piratePlaces.getCalculatorData(any(), any()) } answers { calculator(secondArg()) }
        coEvery { piratePlaces.getStakingRoi() } throws IllegalStateException("down")
        viewModel.onRetry()

        val state = viewModel.staking()
        assertEquals(StakingRate.Percent("5%"), answered)
        assertEquals(LoadStatus.Content, state.status)
        assertEquals(StakingRate.Failed, state.rate)
        assertTrue(state.canRetry)
    }

    @Test
    fun onInsertBalance_roundsDownToSixDigits() {
        holdings.value = holdings(pirate("6250.1234569"))
        val viewModel = createViewModel(FinanceTab.Staking)

        viewModel.onInsertBalance()
        val state = viewModel.staking()

        assertEquals("6250.123456", state.input)
        assertEquals("6250.123456", state.balance)
    }

    @Test
    fun onInsertBalance_balanceOutOfTheRule_isUnavailable() {
        val viewModel = createViewModel(FinanceTab.Staking)
        listOf("0.0000001", "10000000").forEach { amount ->
            holdings.value = holdings(pirate(amount))
            scheduler.advanceUntilIdle()

            viewModel.onInsertBalance()

            assertFalse(viewModel.staking().canInsertBalance)
            assertEquals("10000", viewModel.staking().input)
        }
    }

    @Test
    fun onInsertBalance_hiddenBalance_isNotShownNorInserted() {
        holdings.value = holdings(pirate("50", isHidden = true))
        val viewModel = createViewModel(FinanceTab.Staking)

        viewModel.onInsertBalance()
        val state = viewModel.staking()

        assertEquals(HIDDEN_BALANCE, state.balance)
        assertFalse(state.canInsertBalance)
        assertEquals(StackingType.PCASH.exampleAmount.toPlainString(), state.input)
    }

    @Test
    fun holdings_insertedBalanceBecomesHidden_clearsTheAmountAndResult() {
        holdings.value = holdings(pirate("50"))
        val viewModel = createViewModel(FinanceTab.Staking)
        viewModel.onInsertBalance()
        assertEquals("+0.5", viewModel.staking().rows.first().coin)

        holdings.value = holdings(pirate("50", isHidden = true))
        val state = viewModel.staking()

        assertEquals("", state.input)
        assertEquals(GAP, state.rows.first().coin)
    }

    @Test
    fun holdings_accountSwitched_clearsTheInsertedAmountOnly() {
        holdings.value = holdings(pirate("50"))
        val viewModel = createViewModel(FinanceTab.Staking)
        viewModel.onInsertBalance()
        viewModel.onSelectStakingCoin(StackingType.COSANTA)
        viewModel.onStakeInput("3")

        holdings.value = MarketHoldings("other", "USD", false, listOf(pirate("50")))

        assertEquals("3", viewModel.staking().input)
        viewModel.onSelectStakingCoin(StackingType.PCASH)
        assertEquals("", viewModel.staking().input)
    }

    @Test
    fun onCalculateStaking_opensTheStakingTabWithThatCoin() {
        val viewModel = createViewModel(FinanceTab.PCash)

        viewModel.onCalculateStaking(StackingType.COSANTA)
        val state = viewModel.settled()

        assertEquals(FinanceTab.Staking, state.tab)
        assertEquals(StackingType.COSANTA, state.staking.coin)
    }

    @Test
    fun ecosystem_everyEcosystemCoinHasTheCalculator() {
        places.byIdsHandler = { ids -> ids.map { marketCoin(it) } }

        val coins = createViewModel().uiState.value.ecosystem

        assertEquals(listOf(StackingType.PCASH, StackingType.COSANTA, StackingType.WDASH), coins.map { it.stakingCoin })
    }

    @Test
    fun onInsertBalance_coinOnSeveralNetworks_takesTheStakingWalletOnly() {
        val native = wallet(TokenType.Native, BlockchainType.PirateCash, "100")
        val bsc = bep20(PirateContracts.PIRATE_CONTRACT, "40")
        holdings.value = holdings(holding("piratecash", "140", wallets = listOf(native, bsc)))
        val viewModel = createViewModel(FinanceTab.Staking)

        viewModel.onInsertBalance()
        val state = viewModel.staking()

        assertEquals("40", state.input)
    }

    @Test
    fun onSelectStakingCoin_wrappedDashUnderTheDashCoin_insertsTheWdashWalletOnly() {
        val native = wallet(TokenType.Native, BlockchainType.Dash, "10")
        val wrapped = bep20(PirateContracts.WDASH_CONTRACT, "2.5")
        holdings.value = holdings(holding("dash", "12.5", wallets = listOf(native, wrapped)))
        val viewModel = createViewModel(FinanceTab.Staking)

        viewModel.onSelectStakingCoin(StackingType.WDASH)
        viewModel.onInsertBalance()
        val state = viewModel.staking()

        assertEquals("2.5", state.input)
    }

    @Test
    fun onSelectStakingCoin_wrappedDash_asksTheDashCalculatorAndShowsTheWdashRate() {
        coEvery { piratePlaces.getStakingRoi() } returns
            mapOf("wdash" to StakingRoi(BigDecimal(4), StakingRoiStatus.AVAILABLE))
        val viewModel = createViewModel(FinanceTab.Staking)

        viewModel.onSelectStakingCoin(StackingType.WDASH)
        val state = viewModel.staking()

        assertEquals("3.5", state.input)
        assertEquals(StakingRate.Percent("4%"), state.rate)
        coVerify { piratePlaces.getCalculatorData("dash", BigDecimal("3.5")) }
    }

    private fun String.number() = BigDecimal(trim('+', '%'))
}

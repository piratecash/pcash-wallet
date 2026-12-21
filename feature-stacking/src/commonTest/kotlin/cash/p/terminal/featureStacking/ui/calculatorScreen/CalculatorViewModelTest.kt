package cash.p.terminal.featureStacking.ui.calculatorScreen

import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StakingPriceProvider
import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.network.pirate.domain.enity.CalculatorData
import cash.p.terminal.network.pirate.domain.enity.CalculatorItemData
import cash.p.terminal.network.pirate.domain.enity.PeriodType
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
class CalculatorViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val repository = mockk<PiratePlaceRepository>()
    private val priceProvider = mockk<StakingPriceProvider>()
    private val currencyManager = mockk<CurrencyManager>()
    private val formatter = mockk<IAppNumberFormatter>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { currencyManager.baseCurrency } returns Currency("USD", "$", 2)
        every { formatter.format(any(), any(), any(), any(), any()) } answers {
            arg<String>(3) + plain(firstArg()) + arg<String>(4)
        }
        every { formatter.formatFiatShort(any(), any(), any()) } answers { "$" + plain(firstArg()) }
        coEvery { priceProvider.price(any(), any()) } returns BigDecimal("2")
        coEvery { repository.getCalculatorData(any(), any()) } returns result("5")
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun setCalculatorValue_validAmount_showsRowsWithFiat() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.open(StackingType.PCASH, "100")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("+5", state.calculateResult.first().amount)
        assertEquals("+$10", state.calculateResult.first().amountSecondary)
        assertEquals("100 PIRATE = $200", state.coinExchange)
    }

    @Test
    fun setCalculatorValue_cleared_staysEmptyWithoutRequest() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.open(StackingType.PCASH, "100")
        advanceUntilIdle()

        viewModel.setCalculatorValue("")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("", state.amount)
        assertTrue(state.calculateResult.isEmpty())
        assertEquals(CalculatorInput.Empty, state.input)
        coVerify(exactly = 1) { repository.getCalculatorData(any(), any()) }
    }

    @Test
    fun open_afterEarlierResult_noOldAmountOrResultRemains() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.open(StackingType.PCASH, "777")
        advanceUntilIdle()

        viewModel.open(StackingType.COSANTA, "")

        val state = viewModel.uiState.value
        assertEquals("", state.amount)
        assertEquals(StackingType.COSANTA, state.stackingType)
        assertTrue(state.calculateResult.isEmpty())
        assertEquals("", state.coinExchange)
    }

    @Test
    fun setCalculatorValue_requestFails_marksErrorWithoutResult() = runTest(dispatcher) {
        coEvery { repository.getCalculatorData(any(), any()) } throws IllegalStateException("down")
        val viewModel = createViewModel()

        viewModel.open(StackingType.PCASH, "100")
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.error)
        assertTrue(viewModel.uiState.value.calculateResult.isEmpty())
    }

    @Test
    fun setCalculatorValue_newValueWhileRequestPending_olderResultIgnored() = runTest(dispatcher) {
        val pending = CompletableDeferred<CalculatorData>()
        coEvery { repository.getCalculatorData(any(), BigDecimal("100")) } coAnswers { pending.await() }
        coEvery { repository.getCalculatorData(any(), BigDecimal("200")) } returns result("9")
        val viewModel = createViewModel()
        viewModel.open(StackingType.PCASH, "100")
        advanceTimeBy(400)

        viewModel.setCalculatorValue("200")
        advanceUntilIdle()
        pending.complete(result("1"))
        advanceUntilIdle()

        assertEquals("+9", viewModel.uiState.value.calculateResult.first().amount)
    }

    @Test
    fun setCalculatorValue_invalidInput_noRequestAndFlagged() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.open(StackingType.PCASH, "0")
        advanceUntilIdle()

        assertEquals(CalculatorInput.Invalid, viewModel.uiState.value.input)
        assertFalse(viewModel.uiState.value.error)
        coVerify(exactly = 0) { repository.getCalculatorData(any(), any()) }
    }

    @Test
    fun setCalculatorValue_noPrice_blankFiatAndNoExchangeText() = runTest(dispatcher) {
        coEvery { priceProvider.price(any(), any()) } returns null
        val viewModel = createViewModel()

        viewModel.open(StackingType.PCASH, "100")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("", state.calculateResult.first().amountSecondary)
        assertEquals("", state.coinExchange)
    }

    @Test
    fun setCalculatorValue_currencyChangedDuringRequest_keepsCurrencyOfPrice() = runTest(dispatcher) {
        coEvery { priceProvider.price(any(), "USD") } coAnswers {
            every { currencyManager.baseCurrency } returns Currency("EUR", "E", 2)
            BigDecimal("2")
        }
        val viewModel = createViewModel()

        viewModel.open(StackingType.PCASH, "100")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("USD", state.coinSecondary)
        assertEquals("100 PIRATE = $200", state.coinExchange)
    }

    private fun plain(value: BigDecimal) = value.stripTrailingZeros().toPlainString()

    private fun createViewModel() = CalculatorViewModel(repository, priceProvider, currencyManager, formatter)

    private fun result(amount: String) = CalculatorData(
        listOf(CalculatorItemData(PeriodType.entries.first(), BigDecimal(amount), emptyMap())),
    )
}

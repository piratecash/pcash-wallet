package cash.p.terminal.modules.multiswap

import androidx.lifecycle.ViewModelStore
import cash.p.terminal.core.ServiceStateFlow
import cash.p.terminal.modules.multiswap.providers.ZcashRefundAddressReservation
import cash.p.terminal.modules.premium.PremiumReserve
import cash.p.terminal.modules.premium.PremiumSpendGuard
import cash.p.terminal.modules.send.register
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.testCoinAmountFormatter
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.math.BigDecimal
import cash.p.terminal.entities.Address
import cash.p.terminal.modules.multiswap.settings.SwapSettingRecipient
import cash.p.terminal.modules.multiswap.action.ISwapProviderAction
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider

@OptIn(ExperimentalCoroutinesApi::class)
class SwapViewModelInputTest : SwapViewModelTestFixture() {
    private val eth = token("ethereum", "ETH", 18)
    private val usdt = token("tether", "USDT", 6)
    private val ethRate = MutableStateFlow<BigDecimal?>(BigDecimal("2000"))
    private val usdtRate = MutableStateFlow<BigDecimal?>(null)

    override fun fiatRate(token: Token): Flow<BigDecimal?> = when (token) {
        eth -> ethRate
        usdt -> usdtRate
        else -> super.fiatRate(token)
    }

    @Test
    fun onEnterAmountPercentage_max_entersMaxSpendAmount() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        emitBalance(BigDecimal("1.5"))
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onEnterAmountPercentage(100)
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.setAmount(BigDecimal("1.5"), SwapAmountDirection.In) }
        assertEquals("1.5", viewModel.uiState.topInput.coinText)
        assertEquals(BigDecimal("1.5"), viewModel.uiState.maxSpendAmount)
    }

    @Test
    fun onEnterAmountPercentage_amountOverPremiumFree_entersFreeAmount() = runTest(dispatcher) {
        val pirate = Token(
            coin = Coin(uid = "piratecash", name = "PirateCash", code = "PIRATE", marketCapRank = null, image = null),
            blockchain = Blockchain(BlockchainType.BinanceSmartChain, "BSC", null),
            type = TokenType.Eip20(PremiumCoin.PIRATE.contract),
            decimals = 8,
        )
        val reserve = PremiumReserve(free = BigDecimal("4"), reserve = BigDecimal("6"))
        every { premiumSpendGuard.reserve(account, pirate) } returns flowOf(reserve)
        every { premiumSpendGuard.maxSpend(reserve, BigDecimal("10")) } returns BigDecimal("4")
        val viewModel = createViewModel()
        setTokens(pirate, usdt)
        emitBalance(BigDecimal("10"))
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "10")
        advanceUntilIdle()

        viewModel.onEnterAmountPercentage(100)
        advanceUntilIdle()

        assertEquals("4", viewModel.uiState.topInput.coinText)
        verify { quoteService.setAmount(BigDecimal("4"), SwapAmountDirection.In) }
    }

    @Test
    fun onAmountText_invalid_noQuoteAndCannotProceed() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1.2.3")
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.setAmount(null, SwapAmountDirection.In) }
        verify(exactly = 0) { quoteService.setAmount(ofType(BigDecimal::class), any(), any()) }
        val state = viewModel.uiState
        assertEquals(SwapAmountFormatError(SwapAmountDirection.In, 18), state.formatError)
        assertFalse(state.canProceed)
        assertTrue(state.topInput.formatError)
        assertEquals("1.2.3", state.topInput.coinText)
    }

    @Test
    fun onAmountText_validAfterInvalid_clearsFormatError() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1.2.3")

        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1.2")
        advanceUntilIdle()

        assertNull(viewModel.uiState.formatError)
        verify { quoteService.setAmount(BigDecimal("1.2"), SwapAmountDirection.In) }
    }

    @Test
    fun onClearAmounts_receiveSide_keepsExactOutDirection() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.Out, SwapInputMode.Token, "5")
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onClearAmounts(SwapAmountDirection.Out)
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.setAmount(null, SwapAmountDirection.Out) }
        verify(exactly = 0) { quoteService.setAmount(any(), SwapAmountDirection.In, any()) }
        assertEquals("", viewModel.uiState.bottomInput.coinText)
    }

    @Test
    fun onClearAmounts_typedAmount_clearsTextAndKeepsPair() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "abc")
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onClearAmounts(SwapAmountDirection.In)
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.setAmount(null, SwapAmountDirection.In) }
        verify(exactly = 0) { quoteService.setTokenIn(any()) }
        verify(exactly = 0) { quoteService.setTokenOut(any()) }
        assertEquals("", viewModel.uiState.topInput.coinText)
        assertNull(viewModel.uiState.formatError)
    }

    @Test
    fun onSelectTokenIn_textTooPreciseForNewCoin_formatErrorWithoutQuote() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, null)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1,1234567")
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onSelectTokenIn(usdt)
        advanceUntilIdle()

        verifyOrder {
            quoteService.setAmount(null, SwapAmountDirection.In)
            quoteService.setTokenIn(usdt)
        }
        verify(exactly = 0) { quoteService.setAmount(ofType(BigDecimal::class), any(), any()) }
        assertEquals(SwapAmountFormatError(SwapAmountDirection.In, 6), viewModel.uiState.formatError)
        assertEquals("1,1234567", viewModel.uiState.topInput.coinText)
    }

    @Test
    fun onSelectTokenIn_backToCoinThatTakesText_requestsQuote() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, null)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1,1234567")
        viewModel.onSelectTokenIn(usdt)
        setTokens(usdt, null)
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onSelectTokenIn(eth)
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.setAmount(BigDecimal("1.1234567"), SwapAmountDirection.In) }
        assertNull(viewModel.uiState.formatError)
    }

    @Test
    fun onSwitchPairs_typedOnReceiveSide_thenUsdtOnPaySide_noError() = runTest(dispatcher) {
        every { quoteService.switchPairs() } returns BigDecimal.ONE
        val viewModel = createViewModel()
        setTokens(usdt, eth)
        viewModel.onAmountText(SwapAmountDirection.Out, SwapInputMode.Token, "1")
        viewModel.onSwitchPairs()
        setTokens(eth, usdt)

        viewModel.onSelectTokenIn(usdt)
        advanceUntilIdle()

        assertNull(viewModel.uiState.formatError)
        assertEquals("1", viewModel.uiState.topInput.coinText)
    }

    @Test
    fun onSwitchPairs_tooPreciseTextOnReceiveSide_movesUpWithError() = runTest(dispatcher) {
        every { quoteService.switchPairs() } returns null
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.Out, SwapInputMode.Token, "1,1234567")

        viewModel.onSwitchPairs()
        setTokens(usdt, eth)

        val top = viewModel.uiState.topInput
        assertEquals("1,1234567", top.coinText)
        assertTrue(top.formatError)
        assertFalse(viewModel.uiState.bottomInput.formatError)
    }

    @Test
    fun onSwitchPairs_quoteNotForCurrentInput_newPaySideEmpty() = runTest(dispatcher) {
        every { quoteService.switchPairs() } returns null
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "2")

        viewModel.onSwitchPairs()
        advanceUntilIdle()

        assertEquals("", viewModel.uiState.topInput.coinText)
    }

    @Test
    fun onSelectTokenIn_fiatShownAndTextTooPreciseForNewCoin_coinKeepsTypedTextFiatEmpty() = runTest(dispatcher) {
        usdtRate.value = BigDecimal.ONE
        val viewModel = createViewModel()
        setTokens(eth, null)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1.1234567")
        advanceUntilIdle()
        assertEquals("2246.91", viewModel.uiState.topInput.fiatText)

        viewModel.onSelectTokenIn(usdt)
        setTokens(usdt, null)

        val top = viewModel.uiState.topInput
        assertTrue(top.formatError)
        assertEquals(SwapInputMode.Token, top.source)
        assertEquals("1.1234567", top.coinText)
        assertEquals("", top.fiatText)
    }

    @Test
    fun onSelectTokenIn_invalidFiatTextAndCoinWithoutPrice_fieldNotEditable() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, null)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Fiat, "1 2")
        assertTrue(viewModel.uiState.topInput.fiatEditable)

        viewModel.onSelectTokenIn(usdt)
        setTokens(usdt, null)

        val top = viewModel.uiState.topInput
        assertEquals(SwapInputMode.Fiat, top.source)
        assertEquals("1 2", top.fiatText)
        assertFalse(top.fiatEditable)
    }

    @Test
    fun calculatingVisible_invalidAmountCorrectedSoonAfter_waitsFullDelayForValidAmount() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        // The service debounces the null amount of an invalid text, then drops it
        quoteStateFlow.value = quoteStateFlow.value.copy(quoting = true)
        advanceTimeBy(600)
        quoteStateFlow.value = quoteStateFlow.value.copy(quoting = false)
        advanceTimeBy(200)

        quoteStateFlow.value = quoteStateFlow.value.copy(quoting = true, amountIn = BigDecimal.ONE)
        advanceTimeBy(100)
        assertFalse(viewModel.uiState.calculatingVisible)

        advanceTimeBy(450)
        assertTrue(viewModel.uiState.calculatingVisible)
    }

    @Test
    fun bottomInput_amountWithoutQuoteAndNothingPending_unavailable() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1")

        quoteStateFlow.value = quoteStateFlow.value.copy(amountIn = BigDecimal.ONE, error = NoSupportedSwapProvider())
        advanceUntilIdle()

        val bottom = viewModel.uiState.bottomInput
        assertTrue(bottom.unavailable)
        assertEquals("", bottom.coinText)
        assertFalse(viewModel.uiState.topInput.unavailable)
    }

    @Test
    fun bottomInput_quotePending_notUnavailable() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1")

        quoteStateFlow.value = quoteStateFlow.value.copy(amountIn = BigDecimal.ONE, quoting = true)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.bottomInput.unavailable)
        assertTrue(viewModel.uiState.bottomInput.pending)
    }

    @Test
    fun bottomInput_amountClearedPreviousQuoteKept_empty() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1")
        publishQuoteWithAmountOut(BigDecimal("8"))

        viewModel.onClearAmounts(SwapAmountDirection.In)
        quoteStateFlow.value = quoteStateFlow.value.copy(amountIn = null, quoteMatchesInput = false)
        advanceUntilIdle()

        assertEquals("", viewModel.uiState.bottomInput.coinText)
    }

    @Test
    fun onSelectTokenIn_fiatSource_convertsWithNewCoinRateOnceItArrives() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, null)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Fiat, "1")
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onSelectTokenIn(usdt)
        setTokens(usdt, null)
        usdtRate.value = BigDecimal("3")
        advanceUntilIdle()

        verify(exactly = 1) {
            quoteService.setAmount(BigDecimal("0.333333"), SwapAmountDirection.In, followsRate = true)
        }
        assertEquals("1", viewModel.uiState.topInput.fiatText)
        assertEquals(SwapInputMode.Fiat, viewModel.uiState.topInput.source)
    }

    @Test
    fun onSelectTokenOut_coinWithoutPriceWhileFiatSourceOnTop_keepsTopSource() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Fiat, "1")
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)

        val noPrice = token("noprice", "NOP", 8)
        viewModel.onSelectTokenOut(noPrice)
        setTokens(eth, noPrice)

        verify(exactly = 0) { quoteService.setAmount(any(), SwapAmountDirection.In, any()) }
        assertEquals("1", viewModel.uiState.topInput.fiatText)
        assertEquals(SwapInputMode.Fiat, viewModel.uiState.topInput.source)
    }

    @Test
    fun onReplaceAmountIn_premiumFreeAmount_replacesText() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Fiat, "100")

        viewModel.onReplaceAmountIn(BigDecimal("0.50"))
        advanceUntilIdle()

        assertEquals("0.5", viewModel.uiState.topInput.coinText)
        assertEquals(SwapInputMode.Token, viewModel.uiState.topInput.source)
        verify { quoteService.setAmount(BigDecimal("0.50"), SwapAmountDirection.In) }
    }

    @Test
    fun fiatRate_zero_fiatUnavailable() = runTest(dispatcher) {
        val viewModel = createViewModel()
        ethRate.value = BigDecimal.ZERO
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1")

        val state = viewModel.uiState
        assertFalse(state.fiatAmountInInputEnabled)
        assertFalse(state.topInput.fiatEditable)
        assertNull(state.topInput.price)
        assertEquals("", state.topInput.fiatText)
    }

    @Test
    fun topInput_coinTyped_fiatFieldShowsFiatAmount() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, usdt)

        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1,5")
        advanceUntilIdle()

        val top = viewModel.uiState.topInput
        assertEquals("1,5", top.coinText)
        assertEquals("3000", top.fiatText)
        assertEquals(SwapInputMode.Token, top.source)
        assertEquals(BigDecimal("2000"), top.price)
    }

    @Test
    fun topInput_fiatTyped_coinFieldShowsConvertedAndFiatKeepsRawText() = runTest(dispatcher) {
        val viewModel = createViewModel()
        setTokens(eth, usdt)

        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Fiat, "3000,0")
        advanceUntilIdle()
        verify(exactly = 1) { quoteService.setAmount(BigDecimal("1.5"), SwapAmountDirection.In) }
        quoteStateFlow.value = quoteStateFlow.value.copy(amountIn = BigDecimal("1.5"))
        advanceUntilIdle()

        val top = viewModel.uiState.topInput
        assertEquals("1.5", top.coinText)
        assertEquals("3000,0", top.fiatText)
        assertEquals(SwapInputMode.Fiat, top.source)
    }

    @Test
    fun bottomInput_quotePending_bothFieldsEmptyAndPending() = runTest(dispatcher) {
        usdtRate.value = BigDecimal.ONE
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1")
        publishQuoteWithAmountOut(BigDecimal("8"))
        assertEquals("8", viewModel.uiState.bottomInput.fiatText)

        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "2")
        quoteStateFlow.value = quoteStateFlow.value.copy(
            amountIn = BigDecimal("2"),
            quoting = true,
            quoteMatchesInput = false,
        )
        advanceUntilIdle()

        val bottom = viewModel.uiState.bottomInput
        assertTrue(bottom.pending)
        assertEquals("", bottom.coinText)
        assertEquals("", bottom.fiatText)
    }

    @Test
    fun onSwitchPairs_newQuote_fiatPriceImpactFromShownFiatAmounts() = runTest(dispatcher) {
        usdtRate.value = BigDecimal.ONE
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1")
        publishQuoteWithAmountOut(BigDecimal("1960"))
        assertEquals(BigDecimal("-2"), viewModel.uiState.fiatPriceImpact)
        every { quoteService.switchPairs() } returns BigDecimal("1960")

        viewModel.onSwitchPairs()
        publishReversedPair(BigDecimal("1960"))
        publishQuoteWithAmountOut(BigDecimal("0.97"), amountIn = BigDecimal("1960"))

        assertEquals(BigDecimal("-1.02"), viewModel.uiState.fiatPriceImpact)
        assertEquals(PriceImpactLevel.Warning, viewModel.uiState.fiatPriceImpactLevel)
    }

    @Test
    fun marketDeviation_outputWithoutMarketPrice_hidden() = runTest(dispatcher) {
        usdtRate.value = BigDecimal.ONE
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1")
        publishQuoteWithAmountOut(BigDecimal("1960"))
        assertEquals(BigDecimal("-2"), viewModel.uiState.copy(priceImpact = null).marketDeviation)

        usdtRate.value = BigDecimal.ZERO
        advanceUntilIdle()

        assertNull(viewModel.uiState.copy(priceImpact = null).marketDeviation)
    }

    @Test
    fun onSwitchPairs_fiatTypedOnPaySide_topFiatFromMovedAmountTimesRate() = runTest(dispatcher) {
        every { quoteService.switchPairs() } returns BigDecimal("0.0512345")
        val viewModel = fiatTypedOnPaySide()

        viewModel.onSwitchPairs()
        publishReversedPair(BigDecimal("0.0512345"))

        val top = viewModel.uiState.topInput
        assertEquals("102.46", top.fiatText)
        assertEquals(SwapInputMode.Fiat, top.source)
        verify(exactly = 1) { quoteService.setAmount(BigDecimal("0.05123"), SwapAmountDirection.In) }
    }

    @Test
    fun onSwitchPairs_fiatTypedOnPaySideQuoteNotForInput_topEmptyInCoin() = runTest(dispatcher) {
        every { quoteService.switchPairs() } returns null
        val viewModel = fiatTypedOnPaySide()

        viewModel.onSwitchPairs()
        publishReversedPair(null)

        val top = viewModel.uiState.topInput
        assertEquals("", top.coinText)
        assertEquals("", top.fiatText)
        assertEquals(SwapInputMode.Token, top.source)
        verify(exactly = 0) { quoteService.setAmount(any(), any(), any()) }
    }

    @Test
    fun onSwitchPairs_fiatTypedOnPaySideZeroRate_keepsMovedCoinAmount() = runTest(dispatcher) {
        ethRate.value = BigDecimal.ZERO
        every { quoteService.switchPairs() } returns BigDecimal("0.05")
        val viewModel = fiatTypedOnPaySide()

        viewModel.onSwitchPairs()
        publishReversedPair(BigDecimal("0.05"))

        val top = viewModel.uiState.topInput
        assertEquals("0.05", top.coinText)
        assertEquals(SwapInputMode.Token, top.source)
        verify(exactly = 0) { quoteService.setAmount(any(), any(), any()) }
    }

    @Test
    fun onSwitchPairs_fiatTypedOnReceiveSide_sameTextMovesUpAsFiat() = runTest(dispatcher) {
        every { quoteService.switchPairs() } returns BigDecimal("100.5")
        val viewModel = fiatTypedOnReceiveSide("100,5")

        viewModel.onSwitchPairs()
        publishReversedPair(BigDecimal("100.5"))

        val state = viewModel.uiState
        assertEquals("100,5", state.topInput.fiatText)
        assertEquals("100.5", state.topInput.coinText)
        assertEquals(SwapInputMode.Fiat, state.topInput.source)
        assertNull(state.bottomInput.source)
    }

    @Test
    fun onSwitchPairs_fiatTypedOnReceiveSide_rateChangeReconvertsCoinAmount() = runTest(dispatcher) {
        every { quoteService.switchPairs() } returns BigDecimal("100")
        val viewModel = fiatTypedOnReceiveSide("100")
        viewModel.onSwitchPairs()
        publishReversedPair(BigDecimal("100"))
        clearMocks(quoteService, answers = false, recordedCalls = true)

        usdtRate.value = BigDecimal("2")
        advanceUntilIdle()

        verify(exactly = 1) {
            quoteService.setAmount(BigDecimal("50").stripTrailingZeros(), SwapAmountDirection.In, followsRate = true)
        }
        assertEquals("100", viewModel.uiState.topInput.fiatText)
    }

    @Test
    fun onSwitchPairs_afterSwap_rateUpdateOfFormerInServiceLandsOnOut() = runTest(dispatcher) {
        usdtRate.value = BigDecimal.ONE
        every { quoteService.switchPairs() } returns null
        val viewModel = createViewModel()
        setTokens(eth, usdt)

        viewModel.onSwitchPairs()
        ethRate.value = BigDecimal("3000")
        advanceUntilIdle()

        assertEquals(BigDecimal("3000"), viewModel.uiState.bottomInput.price)
        assertEquals(BigDecimal.ONE, viewModel.uiState.topInput.price)
    }

    @Test
    fun onSwitchPairs_quoteStateCollectedInline_fiatSourceKeptAndOwnershipRight() = runTest(dispatcher) {
        every { quoteService.switchPairs() } answers {
            quoteStateFlow.value = reversedPair(BigDecimal("0.05"))
            testScheduler.runCurrent()
            BigDecimal("0.05")
        }
        val viewModel = fiatTypedOnPaySide()

        viewModel.onSwitchPairs()
        advanceUntilIdle()

        val top = viewModel.uiState.topInput
        assertEquals("100", top.fiatText)
        assertEquals(SwapInputMode.Fiat, top.source)
        assertEquals(BigDecimal("2000"), top.price)
        assertEquals(BigDecimal.ONE, viewModel.uiState.bottomInput.price)
        verify(exactly = 1) { quoteService.setAmount(BigDecimal("0.05"), SwapAmountDirection.In) }

        ethRate.value = BigDecimal("2500")
        advanceUntilIdle()

        verify(exactly = 1) { quoteService.setAmount(BigDecimal("0.04"), SwapAmountDirection.In, followsRate = true) }
    }

    @Test
    fun onSwitchPairs_fiatTypedOnPaySide_laterReversedQuoteUpdatesReceiveFiat() = runTest(dispatcher) {
        every { quoteService.switchPairs() } returns BigDecimal("0.05")
        val viewModel = fiatTypedOnPaySide()
        viewModel.onSwitchPairs()
        publishReversedPair(BigDecimal("0.05"))

        publishQuoteWithAmountOut(BigDecimal("99"), amountIn = BigDecimal("0.05"))

        val state = viewModel.uiState
        assertEquals("99", state.bottomInput.coinText)
        assertEquals("99", state.bottomInput.fiatText)
        assertEquals(SwapInputMode.Fiat, state.topInput.source)

        publishQuoteWithAmountOut(BigDecimal("98"), amountIn = BigDecimal("0.05"))

        assertEquals("98", viewModel.uiState.bottomInput.fiatText)
        verify(exactly = 0) { quoteService.setAmount(any(), SwapAmountDirection.Out, any()) }
    }

    @Test
    fun onClearAmounts_fiatTyped_allFourFieldsEmpty() = runTest(dispatcher) {
        usdtRate.value = BigDecimal.ONE
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Fiat, "100")
        publishQuoteWithAmountOut(BigDecimal("99"), amountIn = BigDecimal("0.05"))

        viewModel.onClearAmounts(SwapAmountDirection.In)
        quoteStateFlow.value = quoteStateFlow.value.copy(amountIn = null, quoteMatchesInput = false)
        advanceUntilIdle()

        val state = viewModel.uiState
        val texts = listOf(state.topInput, state.bottomInput).flatMap { listOf(it.coinText, it.fiatText) }
        assertEquals(listOf("", "", "", ""), texts)
    }

    @Test
    fun fiatRate_changesUnderFiatSource_requotesAsRateFollow() = runTest(dispatcher) {
        fiatTypedOnPaySide()

        usdtRate.value = BigDecimal("2")
        advanceUntilIdle()

        verify(exactly = 1) {
            quoteService.setAmount(BigDecimal("50").stripTrailingZeros(), SwapAmountDirection.In, followsRate = true)
        }
    }

    @Test
    fun onAmountText_fiatTyped_requotesAsNewInput() = runTest(dispatcher) {
        val viewModel = fiatTypedOnPaySide()

        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Fiat, "200")
        advanceUntilIdle()

        verify(exactly = 1) {
            quoteService.setAmount(BigDecimal("200").stripTrailingZeros(), SwapAmountDirection.In, followsRate = false)
        }
    }

    /** USDT (rate 1) pays 100 typed in fiat for ETH (rate 2000). */
    private fun TestScope.fiatTypedOnPaySide(): SwapViewModel {
        usdtRate.value = BigDecimal.ONE
        val viewModel = createViewModel()
        setTokens(usdt, eth)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Fiat, "100")
        publishQuoteWithAmountOut(BigDecimal("0.05"), amountIn = BigDecimal("100"))
        clearMocks(quoteService, answers = false, recordedCalls = true)
        return viewModel
    }

    /** ETH pays for USDT (rate 1) whose amount is typed in fiat. */
    private fun TestScope.fiatTypedOnReceiveSide(text: String): SwapViewModel {
        usdtRate.value = BigDecimal.ONE
        val viewModel = createViewModel()
        setTokens(eth, usdt)
        viewModel.onAmountText(SwapAmountDirection.Out, SwapInputMode.Fiat, text)
        advanceUntilIdle()
        clearMocks(quoteService, answers = false, recordedCalls = true)
        return viewModel
    }

    private fun reversedPair(amountIn: BigDecimal?) = quoteStateFlow.value.let {
        it.copy(
            tokenIn = it.tokenOut,
            tokenOut = it.tokenIn,
            amountIn = amountIn,
            direction = SwapAmountDirection.In,
            quote = null,
            quoting = true,
            quoteMatchesInput = false,
        )
    }

    private fun TestScope.publishReversedPair(amountIn: BigDecimal?) {
        quoteStateFlow.value = reversedPair(amountIn)
        advanceUntilIdle()
    }

    private fun token(uid: String, code: String, decimals: Int) = Token(
        coin = Coin(uid = uid, name = code, code = code, marketCapRank = null, image = null),
        blockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null),
        type = TokenType.Eip20(uid),
        decimals = decimals,
    )

    private fun TestScope.setTokens(tokenIn: Token, tokenOut: Token?) {
        quoteStateFlow.value = quoteStateFlow.value.copy(tokenIn = tokenIn, tokenOut = tokenOut)
        advanceUntilIdle()
    }

    private suspend fun TestScope.emitBalance(balance: BigDecimal) {
        balanceStateFlow.emit(balanceState(balance))
        advanceUntilIdle()
    }

    private fun TestScope.publishQuoteWithAmountOut(amountOut: BigDecimal, amountIn: BigDecimal = BigDecimal.ONE) {
        quoteStateFlow.value = quoteStateFlow.value.copy(
            amountIn = amountIn,
            quote = mockk(relaxed = true) { every { this@mockk.amountOut } returns amountOut },
            quoting = false,
            quoteMatchesInput = true,
        )
        advanceUntilIdle()
    }
}

/** A [SwapViewModel] over mocked services; only [tokenOut] has a fiat rate unless [fiatRate] says otherwise. */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class SwapViewModelTestFixture {

    protected lateinit var dispatcher: TestDispatcher
    protected open val bitcoinUnit = BitcoinUnit.Btc
    protected val currency = Currency("USD", "$", 2)
    protected val tokenOut = Token(
        coin = Coin(uid = "test-coin", name = "Test Coin", code = "TST", marketCapRank = null, image = null),
        blockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null),
        type = TokenType.Native,
        decimals = 2,
    )
    protected val rateFlow = MutableStateFlow<BigDecimal?>(BigDecimal("0.25"))
    protected val quoteStateFlow = MutableStateFlow(
        SwapQuoteService.State(
            amountIn = null,
            tokenIn = tokenOut,
            tokenOut = tokenOut,
            quoting = false,
            quotes = emptyList(),
            preferredProvider = null,
            quote = null,
            error = null,
            multiSwapRoute = null,
            direction = SwapAmountDirection.In,
            requestedAmountOut = null,
            amountInMax = null,
        )
    )
    protected val searchingOtherOptionsFlow = MutableStateFlow(false)
    protected val fixedRateOfferFlow = MutableStateFlow<FixedRateOffer>(FixedRateOffer.None)
    protected val quoteService = mockk<SwapQuoteService>(relaxed = true) {
        every { stateFlow } returns quoteStateFlow
        every { fixedRateOffer } returns fixedRateOfferFlow
        every { searchingOtherOptions } returns searchingOtherOptionsFlow
        every { swapSettings } returns emptyMap()
    }
    protected val balanceStateFlow = MutableSharedFlow<TokenBalanceService.State>(replay = 1).also {
        it.tryEmit(balanceState(balance = null))
    }
    protected val balanceService = mockk<TokenBalanceService>(relaxed = true) {
        every { stateFlow } returns ServiceStateFlow(balanceStateFlow.asSharedFlow())
    }
    protected val timerStateFlow = MutableSharedFlow<TimerService.State>(replay = 1).also {
        it.tryEmit(TimerService.State(remaining = null, timeout = false))
    }
    protected val timerService = mockk<TimerService>(relaxed = true) {
        every { stateFlow } returns ServiceStateFlow(timerStateFlow.asSharedFlow())
    }
    protected val networkStateFlow = MutableSharedFlow<NetworkAvailabilityService.State>(replay = 1).also {
        it.tryEmit(NetworkAvailabilityService.State(networkAvailable = true, error = null))
    }
    protected val networkAvailabilityService = mockk<NetworkAvailabilityService>(relaxed = true) {
        every { stateFlow } returns ServiceStateFlow(networkStateFlow.asSharedFlow())
    }
    protected val tronAccountWarningStateFlow = MutableSharedFlow<Boolean>(replay = 1).also { it.tryEmit(false) }
    protected val tronAccountWarningService = mockk<SwapTronAccountWarningService>(relaxed = true) {
        every { stateFlow } returns ServiceStateFlow(tronAccountWarningStateFlow.asSharedFlow())
    }
    protected val marketKit = mockk<MarketKitWrapper>(relaxed = true)
    private val assetFiatRateService = mockk<AssetFiatRateService> {
        every { rateFlow("swap", any(), currency) } answers { this@SwapViewModelTestFixture.fiatRate(secondArg()) }
    }
    private val currencyManager = mockk<CurrencyManager> {
        every { baseCurrency } returns currency
    }
    private val balanceHiddenManager = mockk<IBalanceHiddenManager>(relaxed = true) {
        every { anyWalletVisibilityChangedFlow } returns MutableSharedFlow()
    }
    protected val refundAddressReservation = mockk<ZcashRefundAddressReservation>(relaxed = true)
    protected val account = mockk<Account>()
    protected val premiumSpendGuard = mockk<PremiumSpendGuard> {
        every { reserve(any(), any()) } returns flowOf(null)
    }
    private val viewModelStore = ViewModelStore()

    protected open fun fiatRate(token: Token): Flow<BigDecimal?> =
        if (token == tokenOut) rateFlow else flowOf(null)

    protected fun balanceState(balance: BigDecimal?) = TokenBalanceService.State(
        balance = balance,
        displayBalance = balance,
        error = null,
        fee = null,
        feeLoading = false,
        feeToken = null,
        feeCoinBalance = null,
        insufficientFeeBalance = false,
        feeBalanceRequired = null,
    )

    @Before
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        startKoin {
            modules(
                module {
                    single { testCoinAmountFormatter(mockk(relaxed = true), bitcoinUnit) }
                    single<IBalanceHiddenManager> { balanceHiddenManager }
                    single<WalletUseCase> { mockk(relaxed = true) }
                    single<ZcashRefundAddressReservation> { refundAddressReservation }
                    single<PremiumSpendGuard> { premiumSpendGuard }
                    single<IAccountManager> { mockk { every { activeAccount } returns account } }
                }
            )
        }
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        dispatcher.scheduler.advanceUntilIdle()
        Dispatchers.resetMain()
        stopKoin()
        unmockkAll()
    }

    protected fun quoteFrom(
        provider: IMultiSwapProvider,
        actionRequired: ISwapProviderAction? = null,
    ): SwapProviderQuote {
        val token = tokenOut
        return mockk<SwapProviderQuote>(relaxed = true) {
            every { this@mockk.provider } returns provider
            every { this@mockk.actionRequired } returns actionRequired
            every { tokenIn } returns token
            every { tokenOut } returns token
        }
    }

    protected val recipientSettings = mapOf("recipient" to Address("recipient-address"))

    protected fun recipientSetting(settings: Map<String, Any?>) = SwapSettingRecipient(settings, tokenOut)

    protected suspend fun TestScope.setMultiSwapRoute(timeout: Boolean): MultiSwapRoute {
        advanceUntilIdle()
        val route = multiSwapRouteFixture()
        quoteStateFlow.value = quoteStateFlow.value.copy(
            quote = route.selectedLeg1Quote,
            error = null,
            multiSwapRoute = route,
        )
        timerStateFlow.emit(TimerService.State(remaining = if (timeout) 0 else 20, timeout = timeout))
        advanceUntilIdle()
        return route
    }

    protected fun createViewModel(): SwapViewModel = SwapViewModel(
        quoteService = quoteService,
        balanceService = balanceService,
        priceImpactService = PriceImpactService(),
        currencyManager = currencyManager,
        fiatServiceIn = FiatService(assetFiatRateService, dispatcher),
        fiatServiceOut = FiatService(assetFiatRateService, dispatcher),
        timerService = timerService,
        networkAvailabilityService = networkAvailabilityService,
        tronAccountWarningService = tronAccountWarningService,
        marketKit = marketKit,
        tokenIn = null,
        tokenOut = null,
    ).let { viewModelStore.register(it) }
}

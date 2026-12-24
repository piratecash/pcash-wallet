package cash.p.terminal.modules.multiswap

import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
class SwapViewModelSatsInputTest : SwapViewModelTestFixture() {
    override val bitcoinUnit = BitcoinUnit.Sats

    private val btc = token(BlockchainType.Bitcoin, "BTC", TokenType.Derived(TokenType.Derivation.Bip84), 8)
    private val eth = token(BlockchainType.Ethereum, "ETH", TokenType.Native, 18)

    override fun fiatRate(token: Token): Flow<BigDecimal?> =
        flowOf(if (token == btc) BigDecimal("50000") else BigDecimal("2000"))

    @Test
    fun onAmountText_sats_quoteAskedInBtc() = runTest(dispatcher) {
        val viewModel = viewModelWith(btc, eth)

        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "300000")
        advanceUntilIdle()

        assertQuotedOnce(BigDecimal("0.003"))
        assertInput(viewModel.uiState.topInput, "300000", sats = true)
        assertEquals("150", viewModel.uiState.topInput.fiatText)
    }

    @Test
    fun onAmountText_satsWithSeparator_noQuoteAndWholeSatsError() = runTest(dispatcher) {
        val viewModel = viewModelWith(btc, eth)

        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1,000")
        advanceUntilIdle()

        assertNoQuote()
        assertEquals(true, viewModel.uiState.formatError?.wholeSats)
    }

    @Test
    fun onEnterAmountPercentage_btc_textInSatsAmountInBtc() = runTest(dispatcher) {
        val viewModel = viewModelWith(btc, eth)
        balanceStateFlow.emit(balanceState(BigDecimal("0.0124")))
        advanceUntilIdle()

        viewModel.onEnterAmountPercentage(100)
        advanceUntilIdle()

        assertQuotedOnce(BigDecimal("0.0124"))
        assertInput(viewModel.uiState.topInput, "1240000", sats = true)
    }

    @Test
    fun onSelectTokenIn_btcToEthAndBack_sameAmountInTheUnitOfEachCoin() = runTest(dispatcher) {
        val viewModel = viewModelWith(btc, null)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "300000")

        viewModel.onSelectTokenIn(eth)
        setTokens(eth, null)
        assertInput(viewModel.uiState.topInput, "0.003", sats = false)

        viewModel.onSelectTokenIn(btc)
        setTokens(btc, null)
        assertInput(viewModel.uiState.topInput, "300000", sats = true)
        verify(exactly = 3) { quoteService.setAmount(BigDecimal("0.003"), SwapAmountDirection.In) }
    }

    @Test
    fun onSelectTokenIn_fiatTyped_fiatTextStays() = runTest(dispatcher) {
        val viewModel = viewModelWith(eth, null)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Fiat, "100")

        viewModel.onSelectTokenIn(btc)
        setTokens(btc, null)

        assertEquals("100", viewModel.uiState.topInput.fiatText)
        assertEquals(SwapInputMode.Fiat, viewModel.uiState.topInput.source)
    }

    @Test
    fun onSelectTokenIn_ethAmountFinerThanSat_errorWithoutQuoteAndIntactBackInEth() = runTest(dispatcher) {
        val viewModel = viewModelWith(eth, null)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "0.123456789")
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onSelectTokenIn(btc)
        setTokens(btc, null)

        assertNoQuote()
        verify(exactly = 1) { quoteService.setAmount(null, SwapAmountDirection.In) }
        assertInput(viewModel.uiState.topInput, "12345678.9", sats = true)
        assertTrue(viewModel.uiState.topInput.formatError)

        viewModel.onSelectTokenIn(eth)
        setTokens(eth, null)

        assertQuotedOnce(BigDecimal("0.123456789"))
        assertInput(viewModel.uiState.topInput, "0.123456789", sats = false)
        assertNull(viewModel.uiState.formatError)
    }

    @Test
    fun onSelectTokenIn_btcAfterTypingWithoutCoin_textStaysAndIsReadInSats() = runTest(dispatcher) {
        val viewModel = viewModelWith(null, eth)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1000")
        clearMocks(quoteService, answers = false, recordedCalls = true)

        viewModel.onSelectTokenIn(btc)
        setTokens(btc, eth)

        assertQuotedOnce(BigDecimal("0.00001"))
        assertInput(viewModel.uiState.topInput, "1000", sats = true)
    }

    @Test
    fun onSelectTokenOut_coinOfPaySide_satsKeptAndConvertedForTheNextCoin() = runTest(dispatcher) {
        val viewModel = viewModelWith(btc, null)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "200000")
        viewModel.onSelectTokenOut(btc)
        setTokens(null, btc)
        assertInput(viewModel.uiState.topInput, "200000", sats = true)

        // The field still says sats, so what is typed now is sats too
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "300000")
        viewModel.onSelectTokenIn(eth)
        setTokens(eth, btc)

        assertInput(viewModel.uiState.topInput, "0.003", sats = false)
    }

    @Test
    fun onSwitchPairs_ethTypedOnPaySide_movedBtcAmountShownInSats() = runTest(dispatcher) {
        every { quoteService.switchPairs() } answers {
            quoteStateFlow.value = quoteStateFlow.value.copy(tokenIn = btc, tokenOut = eth)
            testScheduler.runCurrent()
            BigDecimal("0.00300000")
        }
        val viewModel = viewModelWith(eth, btc)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "0.075")

        viewModel.onSwitchPairs()
        advanceUntilIdle()

        assertInput(viewModel.uiState.topInput, "300000", sats = true)
    }

    @Test
    fun onSwitchPairs_satsTypedOnReceiveSide_moveUpAsTyped() = runTest(dispatcher) {
        every { quoteService.switchPairs() } returns BigDecimal("0.003")
        val viewModel = viewModelWith(eth, btc)
        viewModel.onAmountText(SwapAmountDirection.Out, SwapInputMode.Token, "300000")

        viewModel.onSwitchPairs()
        setTokens(btc, eth)

        assertInput(viewModel.uiState.topInput, "300000", sats = true)
        assertNull(viewModel.uiState.bottomInput.source)
    }

    @Test
    fun bottomInput_calculatedBtc_cutDownToWholeSat() = runTest(dispatcher) {
        val viewModel = viewModelWith(eth, btc)
        viewModel.onAmountText(SwapAmountDirection.In, SwapInputMode.Token, "1")

        quoteStateFlow.value = quoteStateFlow.value.copy(
            amountIn = BigDecimal.ONE,
            quote = mockk(relaxed = true) { every { amountOut } returns BigDecimal("0.040000019") },
            quoteMatchesInput = true,
        )
        advanceUntilIdle()

        assertInput(viewModel.uiState.bottomInput, "4000001", sats = true)
    }

    private fun TestScope.viewModelWith(tokenIn: Token?, tokenOut: Token?): SwapViewModel =
        createViewModel().also { setTokens(tokenIn, tokenOut) }

    private fun TestScope.setTokens(tokenIn: Token?, tokenOut: Token?) {
        quoteStateFlow.value = quoteStateFlow.value.copy(tokenIn = tokenIn, tokenOut = tokenOut)
        advanceUntilIdle()
    }

    private fun assertQuotedOnce(amount: BigDecimal) =
        verify(exactly = 1) { quoteService.setAmount(amount, SwapAmountDirection.In) }

    private fun assertNoQuote() =
        verify(exactly = 0) { quoteService.setAmount(ofType(BigDecimal::class), any(), any()) }

    private fun assertInput(side: SwapInputSideState, text: String, sats: Boolean) {
        assertEquals(text, side.coinText)
        assertEquals(sats, side.unit?.isSats)
    }

    private fun token(blockchainType: BlockchainType, code: String, type: TokenType, decimals: Int) = Token(
        coin = Coin(uid = code, name = code, code = code, marketCapRank = null, image = null),
        blockchain = Blockchain(blockchainType, code, null),
        type = type,
        decimals = decimals,
    )
}

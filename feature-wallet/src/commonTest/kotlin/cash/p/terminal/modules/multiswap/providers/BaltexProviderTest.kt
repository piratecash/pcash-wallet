package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.modules.multiswap.SwapAmountOutOfRange
import cash.p.terminal.modules.multiswap.SwapDepositTooSmall
import cash.p.terminal.modules.multiswap.SwapExecutionMode
import cash.p.terminal.modules.multiswap.SwapFinalQuoteEvm
import cash.p.terminal.modules.multiswap.SwapFixedRateUnavailable
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.network.baltex.data.entity.BackendBaltexResponseError
import cash.p.terminal.network.baltex.data.repository.BaltexRepository
import cash.p.terminal.network.baltex.domain.entity.BaltexCurrency
import cash.p.terminal.network.baltex.domain.entity.BaltexExchange
import cash.p.terminal.network.baltex.domain.entity.BaltexRate
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertFailsWith
import kotlin.time.Clock
import kotlin.time.Instant

class BaltexProviderTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private var now = 1_000_000L
    private val longAmount = BigDecimal("0.011912309")
    private val truncatedAmount = BigDecimal("0.01191230")
    private val walletUseCase = mockk<WalletUseCase>(relaxed = true)
    private val repository = mockk<BaltexRepository>()
    private val accountManager = mockk<IAccountManager>(relaxed = true) {
        every { activeAccount } returns buildTestAccount("acc-1")
    }
    private val marketKit = mockk<MarketKitWrapper>(relaxed = true)

    private val provider = BaltexProvider(
        walletUseCase = walletUseCase,
        baltexRepository = repository,
        accountManager = accountManager,
        dispatcherProvider = TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)),
        providerSupport = buildOffChainSwapProviderSupport(
            walletUseCase = walletUseCase,
            accountManager = accountManager,
            storage = mockk(relaxed = true),
            marketKit = marketKit,
        ),
    )

    private val btc = nativeTestToken(BlockchainType.Bitcoin, "BTC")
    private val bch = nativeTestToken(BlockchainType.BitcoinCash, "BCH")
    private val ton = nativeTestToken(BlockchainType.Ton, "TON")
    private val xlm = nativeTestToken(BlockchainType.Stellar, "XLM")
    private val zecUnified = zecToken(TokenType.AddressSpecType.Unified)
    private val zecTransparent = zecToken(TokenType.AddressSpecType.Transparent)

    init {
        coEvery { repository.getEnabledCurrencies() } returns listOf(
            native("btc", "btc"),
            native("bch", "bch"),
            native("gram", "ton"),
            native("xlm", "xlm"),
            native("zec", "zec"),
            BaltexCurrency("usdt", "eth", isNative = false, contractAddress = USDT_ERC20),
            native("eth", "eth"),
        )
        coEvery { repository.getRate(any(), any(), any(), any(), any()) } returns
            BaltexRate(min = BigDecimal("0.001"), toAmount = BigDecimal("2"))
        coEvery { repository.createExchange(any()) } returns exchange()
    }

    @Test
    fun fetchQuote_tonNative_requestsGramOnTonNetwork() = runTest(dispatcher) {
        provider.start()

        provider.fetchQuote(ton, btc, BigDecimal.ONE, emptyMap())

        coVerify { repository.getRate("gram", "ton", "btc", "btc", BigDecimal.ONE) }
    }

    @Test
    fun supports_evmContractInOtherCase_true() = runTest(dispatcher) {
        provider.start()
        val usdt = nativeTestToken(BlockchainType.Ethereum, "USDT").copy(type = TokenType.Eip20(USDT_ERC20.lowercase()))

        assertTrue(provider.supports(usdt))
    }

    @Test
    fun supports_zecDestination_onlyTransparent() = runTest(dispatcher) {
        provider.start()

        assertFalse(provider.supports(btc, zecUnified))
        assertTrue(provider.supports(btc, zecTransparent))
        assertTrue(provider.supports(zecUnified, btc))
    }

    @Test
    fun start_failedLoad_throwsAndNextStartRetries() = runTest(dispatcher) {
        coEvery { repository.getEnabledCurrencies() } throws IllegalStateException("offline") andThen
            listOf(native("btc", "btc"))

        assertFailsWith<IllegalStateException> { provider.start() }
        assertFalse(provider.supports(btc))

        provider.start()
        assertTrue(provider.supports(btc))
    }

    @Test
    fun fetchQuote_belowMin_throwsDepositTooSmall() = runTest(dispatcher) {
        provider.start()
        coEvery { repository.getRate(any(), any(), any(), any(), any()) } returns
            BaltexRate(min = BigDecimal("0.1"), toAmount = null)

        val error = assertFailsWith<SwapDepositTooSmall> {
            provider.fetchQuote(btc, ton, BigDecimal("0.01"), emptyMap())
        }

        assertEquals(BigDecimal("0.1"), error.minValue)
    }

    @Test
    fun fetchQuote_belowCachedMin_skipsRateRequest() = runTest(dispatcher) {
        provider.start()
        coEvery { repository.getRate(any(), any(), any(), any(), any()) } returns
            BaltexRate(min = BigDecimal("0.1"), toAmount = null)
        assertFailsWith<SwapDepositTooSmall> { provider.fetchQuote(btc, ton, BigDecimal("0.05"), emptyMap()) }

        assertFailsWith<SwapDepositTooSmall> { provider.fetchQuote(btc, ton, BigDecimal("0.01"), emptyMap()) }

        coVerify(exactly = 1) { repository.getRate(any(), any(), any(), any(), any()) }
    }

    @Test
    fun fetchQuote_noAmountAndNoMin_throwsNotDepositTooSmall() = runTest(dispatcher) {
        provider.start()
        coEvery { repository.getRate(any(), any(), any(), any(), any()) } returns
            BaltexRate(min = null, toAmount = null)

        assertFailsWith<IllegalStateException> { provider.fetchQuote(btc, ton, BigDecimal.ONE, emptyMap()) }
    }

    @Test
    fun fetchFinalQuote_unifiedZecIn_refundsToReservedTransparentAddress() = runTest(dispatcher) {
        provider.start()
        marketKit.stubZcashTransparentToken(zecTransparent)
        coEvery { walletUseCase.getOneTimeReceiveAddress(zecTransparent) } returns "t1refund"

        provider.fetchFinalQuote(zecUnified, btc)

        coVerify { repository.createExchange(match { it.fromNetwork == "zec" && it.refundAddress == "t1refund" }) }
    }

    @Test
    fun fetchFinalQuote_bch_sendsAddressesWithoutCashAddrPrefix() = runTest(dispatcher) {
        provider.start()
        every { walletUseCase.getReceiveAddress(bch) } returns "bitcoincash:qbch"

        provider.fetchFinalQuote(bch, btc)
        provider.fetchFinalQuote(btc, bch)

        coVerify { repository.createExchange(match { it.fromNetwork == "bch" && it.refundAddress == "qbch" }) }
        coVerify { repository.createExchange(match { it.toNetwork == "bch" && it.address == "qbch" }) }
    }

    @Test
    fun fetchFinalQuote_depositWithMemo_sendsMemoAndHasNoGuaranteedAmount() = runTest(dispatcher) {
        provider.start()
        coEvery { repository.createExchange(any()) } returns exchange(memo = "777")

        val quote = provider.fetchFinalQuote(xlm, btc) as SwapFinalQuoteEvm

        assertEquals(SendTransactionData.Stellar.Regular("deposit", "777", BigDecimal.ONE), quote.sendTransactionData)
        assertNull(quote.amountOutMin)
        assertEquals(BigDecimal("0.5"), quote.amountOut)
    }

    @Test
    fun fetchFinalQuote_memoOnInputChainWithoutMemo_throwsAndRetryCreatesNewExchange() = runTest(dispatcher) {
        provider.start()
        coEvery { repository.createExchange(any()) } returns exchange(memo = "777")

        assertFailsWith<SwapDepositMemoUnsupported> { provider.fetchFinalQuote(btc, ton) }
        coEvery { repository.createExchange(any()) } returns exchange()

        provider.fetchFinalQuote(btc, ton)
        coVerify(exactly = 2) { repository.createExchange(any()) }
    }

    @Test
    fun onDepositStarted_afterFinalQuote_nextFinalQuoteCreatesNewExchange() = runTest(dispatcher) {
        provider.start()

        provider.fetchFinalQuote(btc, ton)
        provider.fetchFinalQuote(btc, ton)
        coVerify(exactly = 1) { repository.createExchange(any()) }

        provider.onDepositStarted(buildSwapProviderTransaction(SwapProvider.BALTEX, "bx-1"))
        provider.fetchFinalQuote(btc, ton)

        coVerify(exactly = 2) { repository.createExchange(any()) }
    }

    @Test
    fun fetchFixedRateQuote_available_asksFixedFlow() = runTest(dispatcher) {
        provider.start()
        fixedRateIs(BaltexRate(null, BigDecimal("1.9"), rateId = "rate"))

        val quote = provider.fetchFixedRateQuote(btc, ton, BigDecimal.ONE, SwapExecutionMode.ExactIn)

        assertEquals(BigDecimal("1.9"), quote.amountOut)
        assertTrue(quote.fixedRate)
    }

    @Test
    fun fetchFixedRateQuote_longAmount_quotesTruncatedAmount() = runTest(dispatcher) {
        startWithFixedOrders()

        val quote = fixedQuote(btc.copy(decimals = 18), longAmount)

        assertEquals(truncatedAmount, quote.amountIn)
        coVerify { repository.getRate("btc", "btc", "gram", "ton", truncatedAmount, "fixed-rate") }
    }

    @Test
    fun fetchFixedRateQuote_limitCrossed_throwsThatLimit() = runTest(dispatcher) {
        provider.start()

        fixedRateIs(BaltexRate(min = BigDecimal("3"), toAmount = null))
        assertEquals(BigDecimal("3"), assertFailsWith<SwapDepositTooSmall> { fixedQuote() }.minValue)

        fixedRateIs(BaltexRate(min = BigDecimal("0.1"), toAmount = null, max = BigDecimal("0.5")))
        assertEquals(BigDecimal("0.5"), assertFailsWith<SwapAmountOutOfRange> { fixedQuote() }.maxValue)
    }

    @Test
    fun fetchFixedRateQuote_noFixedRateForPair_throwsUnavailable() = runTest(dispatcher) {
        provider.start()

        fixedRateIs(BaltexRate(min = null, toAmount = BigDecimal("2"), rateId = null))
        assertFailsWith<SwapFixedRateUnavailable> { fixedQuote() }

        coEvery { repository.getRate(any(), any(), any(), any(), any(), "fixed-rate") } throws
            BackendBaltexResponseError(statusCode = 404)
        assertFailsWith<SwapFixedRateUnavailable> { fixedQuote() }
    }

    @Test
    fun fetchFixedRateFinalQuote_order_isFixedAndValidForTwoMinutes() = runTest(dispatcher) {
        startWithFixedOrders()

        val quote = fixedFinalQuote()

        assertEquals(BigDecimal("0.5"), quote.amountOutMin)
        assertEquals(now + 120_000, quote.validUntilMillis)
        assertEquals(true, quote.swapProviderTransaction?.fixedRate)
        coVerify { repository.createExchange(match { it.flow == "fixed-rate" && it.rateId == "rate" }) }
    }

    @Test
    fun fetchFixedRateFinalQuote_requestedAgain_reusesOrderUntilItExpires() = runTest(dispatcher) {
        startWithFixedOrders()

        fixedFinalQuote()
        now += 118_999
        fixedFinalQuote()
        coVerify(exactly = 1) { repository.createExchange(any()) }

        now += 1
        fixedFinalQuote()
        coVerify(exactly = 2) { repository.createExchange(any()) }
    }

    @Test
    fun fetchFixedRateFinalQuote_longAmount_paysOrderAmountAndReusesOrder() = runTest(dispatcher) {
        startWithFixedOrders()
        coEvery { repository.createExchange(any()) } returns
            exchange().copy(amountFrom = BigDecimal("0.0119123"), flow = "fixed-rate")

        val btc18Decimals = btc.copy(decimals = 18)
        val quote = fixedFinalQuote(btc18Decimals, longAmount)
        fixedFinalQuote(btc18Decimals, quote.amountIn)

        assertEquals(truncatedAmount, quote.amountIn)
        assertEquals(truncatedAmount, (quote.sendTransactionData as SendTransactionData.Btc).amount)
        assertEquals(truncatedAmount, quote.swapProviderTransaction?.amountIn)
        coVerify { repository.getRate("btc", "btc", "gram", "ton", truncatedAmount, "fixed-rate") }
        coVerify(exactly = 1) { repository.createExchange(any()) }
        coVerify { repository.createExchange(match { it.fromAmount == "0.01191230" }) }
    }

    @Test
    fun fetchFixedRateFinalQuote_orderIsNotWhatWasAsked_isRejected() = runTest(dispatcher) {
        startWithFixedOrders()

        listOf(
            exchange().copy(amountFrom = BigDecimal.ONE, flow = "standard"),
            exchange().copy(amountFrom = BigDecimal("1.1"), flow = "fixed-rate"),
            exchange().copy(amountFrom = null, flow = "fixed-rate"),
        ).forEach { order ->
            coEvery { repository.createExchange(any()) } returns order
            assertFailsWith<IllegalStateException> { fixedFinalQuote() }
        }
        coVerify(exactly = 3) { repository.createExchange(any()) }
    }

    @Test
    fun fetchFixedRateFinalQuote_memoOnInputChainWithoutMemo_isRejected() = runTest(dispatcher) {
        startWithFixedOrders()
        coEvery { repository.createExchange(any()) } returns
            exchange(memo = "777").copy(amountFrom = BigDecimal.ONE, flow = "fixed-rate")

        assertFailsWith<SwapDepositMemoUnsupported> { fixedFinalQuote() }
    }

    @Test
    fun fetchFinalQuote_afterFixedOrder_createsFloatingOrderWithoutRateId() = runTest(dispatcher) {
        startWithFixedOrders()
        fixedFinalQuote()

        val quote = provider.fetchFinalQuote(btc, ton)

        assertNull(quote.amountOutMin)
        assertEquals(false, quote.swapProviderTransaction?.fixedRate)
        coVerify(exactly = 1) { repository.createExchange(match { it.flow == null && it.rateId == null }) }
    }

    @Test
    fun onDepositStarted_paidFixedOrder_isNotOfferedAgain() = runTest(dispatcher) {
        startWithFixedOrders()
        fixedFinalQuote()

        provider.onDepositStarted(buildSwapProviderTransaction(SwapProvider.BALTEX, "bx-1").copy(fixedRate = true))
        fixedFinalQuote()

        coVerify(exactly = 2) { repository.createExchange(any()) }
    }

    private suspend fun startWithFixedOrders() {
        provider.start()
        provider.fixedRateOrders.clock = object : Clock {
            override fun now() = Instant.fromEpochMilliseconds(now)
        }
        fixedRateIs(BaltexRate(null, BigDecimal("0.5"), rateId = "rate"))
        coEvery { repository.createExchange(any()) } returns
            exchange().copy(amountFrom = BigDecimal("1.0"), flow = "fixed-rate")
    }

    private fun fixedRateIs(rate: BaltexRate) {
        coEvery { repository.getRate(any(), any(), any(), any(), any(), "fixed-rate") } returns rate
    }

    private suspend fun fixedQuote(tokenIn: Token = btc, amount: BigDecimal = BigDecimal.ONE) =
        provider.fetchFixedRateQuote(tokenIn, ton, amount, SwapExecutionMode.ExactIn)

    private suspend fun fixedFinalQuote(tokenIn: Token = btc, amount: BigDecimal = BigDecimal.ONE) =
        provider.fetchFixedRateFinalQuote(tokenIn, ton, amount, SwapExecutionMode.ExactIn)

    private suspend fun BaltexProvider.fetchFinalQuote(from: Token, to: Token) =
        fetchFinalQuote(from, to, BigDecimal.ONE, emptyMap(), null, mockk(relaxed = true))

    private fun native(ticker: String, network: String) =
        BaltexCurrency(ticker, network, isNative = true, contractAddress = null)

    private fun zecToken(spec: TokenType.AddressSpecType) =
        nativeTestToken(BlockchainType.Zcash, "ZEC").copy(type = TokenType.AddressSpecTyped(spec))

    private fun exchange(memo: String? = null) =
        BaltexExchange(id = "bx-1", depositAddress = "deposit", depositMemo = memo, amountTo = BigDecimal("0.5"))

    private companion object {
        const val USDT_ERC20 = "0xdAC17F958D2ee523a2206206994597C13D831ec7"
    }
}

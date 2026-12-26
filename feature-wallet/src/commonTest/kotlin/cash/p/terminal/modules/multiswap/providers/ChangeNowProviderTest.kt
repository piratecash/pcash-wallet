package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.modules.multiswap.SwapDepositTooSmall
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.network.changenow.data.entity.BackendChangeNowResponseError
import cash.p.terminal.network.changenow.data.entity.request.NewTransactionRequest
import cash.p.terminal.network.changenow.domain.entity.ChangeNowCurrency
import cash.p.terminal.network.changenow.domain.entity.NewTransactionResponse
import cash.p.terminal.network.changenow.domain.repository.ChangeNowRepository
import cash.p.terminal.network.pirate.domain.useCase.GetChangeNowAssociatedCoinTickerUseCase
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.math.BigDecimal
import kotlin.test.assertFailsWith

class ChangeNowProviderTest {

    private val walletUseCase = mockk<WalletUseCase>(relaxed = true)
    private val changeNowRepository = mockk<ChangeNowRepository>(relaxed = true)
    private val getTickerUseCase = mockk<GetChangeNowAssociatedCoinTickerUseCase>(relaxed = true)
    private val storage = mockk<SwapProviderTransactionsStorage>(relaxed = true)
    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val marketKit = mockk<MarketKitWrapper>(relaxed = true)

    private val tokenIn = nativeTestToken(BlockchainType.Bitcoin, "BTC")
    private val tokenOut = nativeTestToken(BlockchainType.Litecoin, "LTC")

    @Before
    fun setUp() {
        every { accountManager.activeAccount } returns buildTestAccount("acc-1")
        startKoin {
            modules(module { single { marketKit } })
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        unmockkAll()
    }

    @Test
    fun onTransactionCompleted_savesTransactionWithRecordUidAndUpdatedDate() {
        val provider = createProvider()
        val transaction = buildSwapProviderTransaction(SwapProvider.CHANGENOW, "tx-123")
        val result = mockk<SendTransactionResult>(relaxed = true)
        every { result.getRecordUid() } returns "record-uid-99"

        provider.onTransactionCompleted(transaction, result)

        verify {
            storage.save(
                match {
                    it.transactionId == "tx-123" &&
                        it.outgoingRecordUid == "record-uid-99" &&
                        it.date >= transaction.date
                }
            )
        }
    }

    @Test
    fun activeAccountChanged_invalidatesZcashTransparentAddressCache() = runTest {
        val transparentToken = mockZcashToken(TokenType.AddressSpecType.Transparent)
        marketKit.stubZcashTransparentToken(transparentToken)
        coEvery { walletUseCase.getOneTimeReceiveAddress(transparentToken) } returnsMany
            listOf("address-acc-1", "address-acc-2")

        val zcashUnifiedToken = mockZcashToken(TokenType.AddressSpecType.Unified)
        val anyToken = mockk<Token>(relaxed = true)

        val provider = createProvider()

        val before = provider.temporaryRefundAddress(zcashUnifiedToken, anyToken)
        assertEquals("address-acc-1", before)

        every { accountManager.activeAccount } returns buildTestAccount("acc-2")

        val after = provider.temporaryRefundAddress(zcashUnifiedToken, anyToken)
        assertEquals("address-acc-2", after)
    }

    @Test
    fun sameAccount_reusesZcashTransparentAddressCache() = runTest {
        val transparentToken = mockZcashToken(TokenType.AddressSpecType.Transparent)
        marketKit.stubZcashTransparentToken(transparentToken)
        coEvery { walletUseCase.getOneTimeReceiveAddress(transparentToken) } returns "addr-cached"

        val zcashUnifiedToken = mockZcashToken(TokenType.AddressSpecType.Unified)
        val anyToken = mockk<Token>(relaxed = true)

        val provider = createProvider()

        repeat(3) { provider.temporaryRefundAddress(zcashUnifiedToken, anyToken) }

        coEvery { walletUseCase.getOneTimeReceiveAddress(transparentToken) } returns "addr-fresh"

        val cached = provider.temporaryRefundAddress(zcashUnifiedToken, anyToken)
        assertEquals("addr-cached", cached)
    }

    @Test
    fun temporaryRefundAddress_zecPostQuantumTokenIn_returnsTransparentAddress() = runTest {
        val transparentToken = mockZcashToken(TokenType.AddressSpecType.Transparent)
        marketKit.stubZcashTransparentToken(transparentToken)
        coEvery { walletUseCase.getOneTimeReceiveAddress(transparentToken) } returns "t-refund"
        val postQuantumToken = Token(
            coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC"),
            blockchain = Blockchain(BlockchainType.Zcash, "Zcash", null),
            type = TokenType.AddressSpecTyped(TokenType.AddressSpecType.PostQuantum),
            decimals = 8,
        )

        coEvery { walletUseCase.getReceiveAddress(postQuantumToken) } returns "tu1pq"
        coEvery { getTickerUseCase(any(), any()) } returns "zec"
        val request = slot<NewTransactionRequest>()
        coEvery { changeNowRepository.createTransaction(capture(request)) } returns newTransactionResponse()
        val provider = createProvider()

        val address = provider.temporaryRefundAddress(postQuantumToken, mockk(relaxed = true))
        provider.fetchFinalQuote(postQuantumToken, tokenOut, BigDecimal.ONE, emptyMap(), null, mockk(relaxed = true))

        assertEquals("t-refund", address)
        assertEquals("t-refund", request.captured.refundAddress)
    }

    @Test
    fun temporaryRefundAddress_nonZcashTokenIn_returnsNull() = runTest {
        val provider = createProvider()

        assertNull(provider.temporaryRefundAddress(mockNonZcashNativeToken(), mockk(relaxed = true)))
    }

    @Test
    fun onTransactionCompleted_afterFinalQuote_nextFinalQuoteCreatesNewTransaction() = runTest {
        coEvery { getTickerUseCase(any(), any()) } returns "btc"
        coEvery { changeNowRepository.createTransaction(any()) } returns newTransactionResponse()
        val provider = createProvider()

        provider.fetchFinalQuote()
        provider.fetchFinalQuote()
        provider.onTransactionCompleted(
            buildSwapProviderTransaction(SwapProvider.CHANGENOW, "tx-123"),
            mockk(relaxed = true),
        )
        provider.fetchFinalQuote()

        coVerify(exactly = 2) { changeNowRepository.createTransaction(any()) }
    }

    @Test
    fun onTransactionCompleted_fixedRateOrder_keepsFloatingOrder() = runTest {
        coEvery { getTickerUseCase(any(), any()) } returns "btc"
        coEvery { changeNowRepository.createTransaction(any()) } returns newTransactionResponse()
        val provider = createProvider()

        provider.fetchFinalQuote()
        provider.onTransactionCompleted(
            buildSwapProviderTransaction(SwapProvider.CHANGENOW, "fixed").copy(fixedRate = true),
            mockk(relaxed = true),
        )
        provider.fetchFinalQuote()

        coVerify(exactly = 1) { changeNowRepository.createTransaction(any()) }
    }

    @Test
    fun start_refreshInProgress_keepsPreviousCurrencies() = runTest {
        coEvery { getTickerUseCase(any(), any()) } returns "btc"
        val load = firstThenHang(listOf(currency("btc")))
        coEvery { changeNowRepository.getAvailableCurrencies() } coAnswers { load() }

        assertSupportedWhileRefreshing(createProvider().apply { start() }, tokenIn)
    }

    @Test
    fun start_refreshFails_keepsPreviousCurrencies() = runTest {
        coEvery { getTickerUseCase(any(), any()) } returns "btc"
        coEvery { changeNowRepository.getAvailableCurrencies() } returns
            listOf(currency("btc")) andThenThrows RuntimeException("offline")

        assertSupportedAfterFailedRefresh(createProvider().apply { start() }, tokenIn)
    }

    @Test
    fun fetchFinalQuote_floatingRate_hasNoGuaranteeAndNoFixedOrder() = runTest {
        coEvery { getTickerUseCase(any(), any()) } returns "btc"
        coEvery { changeNowRepository.createTransaction(any()) } returns newTransactionResponse()

        val quote = createProvider().fetchFinalQuote()

        assertEquals(BigDecimal("0.5"), quote.amountOut)
        assertNull(quote.amountOutMin)
        assertNull(quote.validUntilMillis)
        assertEquals(false, quote.swapProviderTransaction?.fixedRate)
        coVerify(exactly = 0) { changeNowRepository.createFixedRateTransaction(any(), any()) }
    }

    @Test
    fun fetchFinalQuote_outOfRangeWithMinimum_throwsDepositTooSmall() = runTest {
        coEvery { getTickerUseCase(any(), any()) } returns "btc"
        coEvery { changeNowRepository.createTransaction(any()) } throws
            backendError(BackendChangeNowResponseError.OUT_OF_RANGE, "Out of min amount: 1.25 btc")

        val error = assertFailsWith<SwapDepositTooSmall> { createProvider().fetchFinalQuote() }

        assertEquals(BigDecimal("1.25"), error.minValue)
    }

    private fun currency(ticker: String) = ChangeNowCurrency(
        ticker = ticker,
        name = ticker,
        image = "",
        hasExternalId = false,
        isExtraIdSupported = false,
        isFiat = false,
        featured = false,
        isStable = false,
        supportsFixedRate = false,
    )

    private suspend fun ChangeNowProvider.fetchFinalQuote() =
        fetchFinalQuote(tokenIn, tokenOut, BigDecimal.ONE, emptyMap(), null, mockk(relaxed = true))

    private fun backendError(code: String, message: String? = null) = BackendChangeNowResponseError(code, message)

    private fun newTransactionResponse() = NewTransactionResponse(
        payinAddress = "deposit",
        payoutAddress = "payout",
        payoutExtraId = null,
        fromCurrency = "btc",
        toCurrency = "ltc",
        refundAddress = null,
        refundExtraId = null,
        payinExtraId = null,
        payinExtraIdName = null,
        id = "cn-order-1",
        amount = BigDecimal("0.5"),
    )

    private fun createProvider() = ChangeNowProvider(
        walletUseCase = walletUseCase,
        changeNowRepository = changeNowRepository,
        getChangeNowAssociatedCoinTickerUseCase = getTickerUseCase,
        accountManager = accountManager,
        providerSupport = buildOffChainSwapProviderSupport(
            walletUseCase = walletUseCase,
            accountManager = accountManager,
            storage = storage,
            marketKit = marketKit,
        ),
    )
}

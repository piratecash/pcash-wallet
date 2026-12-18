package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.modules.multiswap.SwapFinalQuoteEvm
import cash.p.terminal.modules.multiswap.SwapRouteNotFound
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.network.unstoppable.domain.entity.UnstoppableAttachment
import cash.p.terminal.network.unstoppable.domain.entity.UnstoppableExecution
import cash.p.terminal.network.unstoppable.domain.entity.UnstoppableProviderTokens
import cash.p.terminal.network.unstoppable.domain.entity.UnstoppableRoute
import cash.p.terminal.network.unstoppable.domain.entity.UnstoppableToken
import cash.p.terminal.network.unstoppable.domain.repository.UnstoppableRepository
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class UnstoppableSwapProviderTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val walletUseCase = mockk<WalletUseCase>(relaxed = true)
    private val repository = mockk<UnstoppableRepository>(relaxed = true)
    private val storage = mockk<SwapProviderTransactionsStorage>(relaxed = true)
    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val marketKit = mockk<MarketKitWrapper>(relaxed = true)

    private val tokenIn = nativeTestToken(BlockchainType.Solana, "SOL")
    private val tokenOut = nativeTestToken(BlockchainType.Ethereum, "ETH")
    private val rune = nativeTestToken(BlockchainType.Thorchain, "RUNE")
    private val cacao = nativeTestToken(BlockchainType.Mayachain, "CACAO")

    @Before
    fun setUp() {
        every { accountManager.activeAccount } returns buildTestAccount("acc-1")
        coEvery { repository.getTokens("NEAR") } returns UnstoppableProviderTokens(
            tokens = listOf(
                UnstoppableToken(chain = "solana", chainId = "solana", address = null, identifier = "SOL"),
                UnstoppableToken(chain = "ethereum", chainId = "1", address = null, identifier = "ETH"),
            ),
            supportedChainIds = emptyList(),
        )
        every { marketKit.token(match { it.blockchainType == BlockchainType.Solana }) } returns tokenIn
        every { marketKit.token(match { it.blockchainType == BlockchainType.Ethereum }) } returns tokenOut
        coEvery { repository.getTokens("STEALTHEX") } returns UnstoppableProviderTokens(
            tokens = listOf(
                UnstoppableToken(chain = "solana", chainId = "solana", address = null, identifier = "SOL"),
                UnstoppableToken(chain = "ethereum", chainId = "1", address = null, identifier = "ETH"),
                UnstoppableToken(
                    chain = "thorchain", chainId = "thorchain-1", address = null, identifier = "THOR.RUNE",
                ),
                UnstoppableToken(
                    chain = "mayachain", chainId = "mayachain-mainnet-v1", address = null, identifier = "MAYA.CACAO",
                ),
            ),
            supportedChainIds = emptyList(),
        )
        every {
            marketKit.token(match { it.blockchainType == BlockchainType.Thorchain && it.tokenType == TokenType.Native })
        } returns rune
        every {
            marketKit.token(match { it.blockchainType == BlockchainType.Mayachain && it.tokenType == TokenType.Native })
        } returns cacao
        coEvery { walletUseCase.getReceiveAddress(rune) } returns THOR_ADDRESS
        coEvery { walletUseCase.getReceiveAddress(cacao) } returns MAYA_ADDRESS
        coEvery { repository.swap(any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns route()
    }

    @Test
    fun onTransactionCompleted_afterFinalQuote_nextFinalQuoteCommitsNewRoute() = runTest(dispatcher) {
        val provider = createProvider()

        provider.fetchFinalQuote()
        provider.fetchFinalQuote()
        provider.onTransactionCompleted(
            buildSwapProviderTransaction(SwapProvider.UNSTOPPABLE, "route-uuid"),
            mockk(relaxed = true),
        )
        provider.fetchFinalQuote()

        coVerify(exactly = 2) { repository.swap(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun supports_runeAndCacao_trueInBothDirections() = runTest(dispatcher) {
        val provider = createProvider(UnstoppableProvider.StealthEx)

        listOf(rune, cacao).forEach { native ->
            assertTrue(provider.supports(native, tokenOut))
            assertTrue(provider.supports(tokenOut, native))
        }
    }

    @Test
    fun supports_zecPostQuantum_refusedAsReceiverAllowedAsSender() = runTest(dispatcher) {
        coEvery { repository.getTokens("NEAR") } returns UnstoppableProviderTokens(
            tokens = listOf(
                UnstoppableToken(chain = "zcash", chainId = "zcash", address = null, identifier = "ZEC.ZEC"),
            ),
            supportedChainIds = emptyList(),
        )
        val postQuantum = zcashTestToken(TokenType.AddressSpecType.PostQuantum)
        val transparent = zcashTestToken(TokenType.AddressSpecType.Transparent)
        every { marketKit.tokens(any<List<TokenQuery>>()) } returns listOf(transparent, postQuantum)
        val provider = createProvider()

        assertTrue(provider.supports(postQuantum, transparent))
        assertFalse(provider.supports(transparent, postQuantum))
    }

    @Test
    fun supports_chainOnlyCatalog_onlyTokensWithDerivableIdentifier() = runTest(dispatcher) {
        coEvery { repository.getTokens("NEAR") } returns UnstoppableProviderTokens(
            tokens = emptyList(),
            supportedChainIds = listOf("thorchain-1", "1"),
        )
        val usdt = yiFiTestToken(BlockchainType.Ethereum, TokenType.Eip20(USDT_CONTRACT), "USDT")
        val resolver = UnstoppableTokenResolver(UnstoppableProvider.Near, repository, marketKit)

        assertFalse(resolver.supports(rune))
        assertTrue(resolver.supports(usdt))
    }

    @Test
    fun supports_tonJettonInCatalog_supportsItInBothWalletVersions() = runTest(dispatcher) {
        coEvery { repository.getTokens("NEAR") } returns UnstoppableProviderTokens(
            tokens = listOf(
                UnstoppableToken(chain = "ton", chainId = "ton", address = TON_MASTER, identifier = "TON.USDT"),
            ),
            supportedChainIds = emptyList(),
        )
        val v4r2 = yiFiTestToken(BlockchainType.Ton, TokenType.Jetton(TON_MASTER), "USDT")
        val w5 = yiFiTestToken(BlockchainType.Ton, TokenType.TonW5Jetton(TON_MASTER), "USDT")
        every {
            marketKit.tokens(listOf(TokenQuery(BlockchainType.Ton, v4r2.type), TokenQuery(BlockchainType.Ton, w5.type)))
        } returns listOf(v4r2, w5)
        val resolver = UnstoppableTokenResolver(UnstoppableProvider.Near, repository, marketKit)

        assertEquals("TON.USDT", resolver.resolve(v4r2)?.identifier)
        assertEquals("TON.USDT", resolver.resolve(w5)?.identifier)
    }

    @Test
    fun chainId_thorchainAndMaya_mapBackToCatalogChainIds() {
        val resolver = UnstoppableTokenResolver(UnstoppableProvider.StealthEx, repository, marketKit)

        assertEquals("thorchain-1", resolver.chainId(BlockchainType.Thorchain))
        assertEquals("mayachain-mainnet-v1", resolver.chainId(BlockchainType.Mayachain))
    }

    @Test
    fun fetchFinalQuote_nativeIn_sendsThorchainTransferWithMemoAndOwnRefund() = runTest(dispatcher) {
        coEvery { repository.swap(any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            route(memo = "=:ETH.ETH:0xuser")
        val provider = createProvider(UnstoppableProvider.StealthEx)

        natives().forEach { (native, identifier, address) ->
            val quote = provider.fetchFinalQuote(native, tokenOut) as SwapFinalQuoteEvm

            assertEquals(
                SendTransactionData.Thorchain.Send("deposit", BigDecimal.ONE, "=:ETH.ETH:0xuser"),
                quote.sendTransactionData,
            )
            coVerify { repository.swap(identifier, "ETH", any(), any(), any(), any(), address, any(), any()) }
        }
    }

    @Test
    fun fetchFinalQuote_nativeOut_paysToOwnAddress() = runTest(dispatcher) {
        val provider = createProvider(UnstoppableProvider.StealthEx)

        natives().forEach { (native, identifier, address) ->
            provider.fetchFinalQuote(tokenIn, native)

            coVerify { repository.swap("SOL", identifier, any(), any(), any(), address, any(), any(), any()) }
        }
    }

    @Test
    fun fetchFinalQuote_newSessionAfterOrderSent_doesNotReuseCachedOrder() = runTest(dispatcher) {
        val zec = yiFiTestToken(
            BlockchainType.Zcash, TokenType.AddressSpecTyped(TokenType.AddressSpecType.Unified), "ZEC",
        )
        val transparent = mockZcashToken(TokenType.AddressSpecType.Transparent)
        coEvery { repository.getTokens("NEAR") } returns UnstoppableProviderTokens(
            tokens = listOf(
                UnstoppableToken(chain = "zcash", chainId = "zcash", address = null, identifier = "ZEC.ZEC"),
                UnstoppableToken(chain = "ethereum", chainId = "1", address = null, identifier = "ETH"),
            ),
            supportedChainIds = emptyList(),
        )
        every {
            marketKit.tokens(match<List<TokenQuery>> { it.any { q -> q.blockchainType == BlockchainType.Zcash } })
        } returns listOf(zec)
        marketKit.stubZcashTransparentToken(transparent)
        val dao = InMemoryZcashSingleUseAddressDao()
        val issued = mutableListOf("t1-visit-a", "t1-visit-b")
        coEvery { walletUseCase.getOneTimeReceiveAddress(transparent) } coAnswers {
            issued.removeAt(0).also { dao.saveIssued("acc-1", it) }
        }
        val reservation = buildZcashRefundAddressReservation(walletUseCase, accountManager, marketKit, dao)
        val provider = createProvider(reservation = reservation)

        reservation.startSession()
        provider.fetchFinalQuote(zec, tokenOut)
        reservation.startSession()
        provider.fetchFinalQuote(zec, tokenOut)

        listOf("t1-visit-a", "t1-visit-b").forEach { refund ->
            coVerify(exactly = 1) {
                repository.swap("ZEC.ZEC", "ETH", any(), any(), any(), any(), refund, any(), any())
            }
        }
    }

    @Test
    fun fetchFinalQuote_nonZcashInputWithoutZcashWallet_refundsToOwnReceiveAddress() = runTest(dispatcher) {
        every { marketKit.token(match<TokenQuery> { it.blockchainType == BlockchainType.Zcash }) } returns null
        coEvery { walletUseCase.getReceiveAddress(tokenIn) } returns "sol-own"
        val provider = createProvider()

        provider.fetchFinalQuote()

        coVerify { repository.swap("SOL", "ETH", any(), any(), any(), any(), "sol-own", any(), any()) }
        coVerify(exactly = 0) { walletUseCase.getOneTimeReceiveAddress(any()) }
    }

    @Test
    fun fetchQuote_noBuyAmountInResponse_throwsRouteNotFound() = runTest(dispatcher) {
        coEvery { repository.rate(any(), any(), any(), any(), any(), any()) } returns
            listOf(route().copy(expectedBuyAmount = null))

        assertFailsWith<SwapRouteNotFound> {
            createProvider().fetchQuote(tokenIn, tokenOut, BigDecimal.ONE, emptyMap())
        }
    }

    @Test
    fun fetchFinalQuote_noBuyAmountInResponse_failsAndRefreshAsksAgain() = runTest(dispatcher) {
        coEvery { repository.swap(any(), any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
            listOf(route().copy(expectedBuyAmount = null), route().copy(expectedBuyAmount = BigDecimal("42")))
        val provider = createProvider()

        assertFailsWith<IllegalStateException> { provider.fetchFinalQuote() }

        val quote = provider.fetchFinalQuote()
        assertEquals(BigDecimal("42"), quote.amountOut)
        assertEquals(BigDecimal("42"), quote.swapProviderTransaction?.amountOut)
    }

    private fun natives() = listOf(
        Triple(rune, "THOR.RUNE", THOR_ADDRESS),
        Triple(cacao, "MAYA.CACAO", MAYA_ADDRESS),
    )

    private suspend fun UnstoppableSwapProvider.fetchFinalQuote(
        from: Token = tokenIn,
        to: Token = tokenOut,
    ) = fetchFinalQuote(from, to, BigDecimal.ONE, emptyMap(), null, mockk(relaxed = true))

    private fun createProvider(
        descriptor: UnstoppableProvider = UnstoppableProvider.Near,
        reservation: ZcashRefundAddressReservation =
            buildZcashRefundAddressReservation(walletUseCase, accountManager, marketKit),
    ) = UnstoppableSwapProvider(
        descriptor = descriptor,
        walletUseCase = walletUseCase,
        repository = repository,
        marketKit = marketKit,
        accountManager = accountManager,
        dispatcherProvider = TestDispatcherProvider(dispatcher, TestScope(dispatcher)),
        providerSupport =
            buildOffChainSwapProviderSupport(walletUseCase, accountManager, storage, marketKit, reservation),
    )

    private fun route(memo: String? = null) = UnstoppableRoute(
        expectedBuyAmount = BigDecimal("100"),
        minBuyAmount = null,
        estimatedTimeSeconds = null,
        approvalSpender = null,
        execution = UnstoppableExecution(
            method = UnstoppableExecution.METHOD_TRANSFER,
            chain = "solana",
            transactions = emptyList(),
            approval = null,
            depositAddress = "deposit",
            attachment = memo?.let { UnstoppableAttachment(type = "memo", value = it) },
            unsignedTx = null,
        ),
        uuid = "route-uuid",
    )

    private companion object {
        const val THOR_ADDRESS = "thor1user"
        const val MAYA_ADDRESS = "maya1user"
        const val USDT_CONTRACT = "0xdac17f958d2ee523a2206206994597c13d831ec7"
        const val TON_MASTER = "EQmaster"
    }
}

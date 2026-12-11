package cash.p.terminal.modules.multiswap

import cash.p.terminal.core.usecase.FetchSwapQuotesUseCase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class ZcashAddressHintResolverTest {

    private val shielded = zec(AddressSpecType.Shielded)
    private val transparent = zec(AddressSpecType.Transparent)
    private val unified = zec(AddressSpecType.Unified)
    private val bnb = Token(
        coin = Coin(uid = "binancecoin", name = "BNB", code = "BNB"),
        blockchain = Blockchain(BlockchainType.BinanceSmartChain, "BSC", null),
        type = TokenType.Native,
        decimals = 18,
    )
    private val marketKit = mockk<MarketKitWrapper> {
        every { tokens(any<List<TokenQuery>>()) } returns
            listOf(shielded, transparent, unified)
    }
    private val account = mockk<Account> { every { type } returns mockk<AccountType.Mnemonic>() }
    private val accountManager = mockk<IAccountManager> { every { activeAccount } returns account }
    private val fetch = mockk<FetchSwapQuotesUseCase> {
        coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } returns emptyList()
    }
    private val routeResolver = mockk<MultiSwapRouteResolver> {
        coEvery { findRoute(any(), any(), any(), any(), any(), any()) } returns null
    }
    private val resolver = ZcashAddressHintResolver(marketKit, accountManager, fetch, routeResolver)

    @Test
    fun resolve_exactIn_prefersLargestReceivedAmount() = runTest {
        quotes(transparent, amountOut = "5")
        quotes(shielded, amountOut = "6")

        val hint = resolve(unified)

        assertEquals(shielded, hint?.best)
        assertEquals(
            listOf(
                ZcashAddressOption(transparent, BigDecimal("5")),
                ZcashAddressOption(unified, null),
                ZcashAddressOption(shielded, BigDecimal("6")),
            ),
            hint?.options,
        )
    }

    @Test
    fun resolve_exactOut_prefersSmallestPaidAmount() = runTest {
        quotes(transparent, amountIn = "6")
        quotes(shielded, amountIn = "5")

        val hint = resolve(unified, direction = SwapAmountDirection.Out)

        assertEquals(shielded, hint?.best)
        assertEquals(BigDecimal("5"), hint?.options?.last()?.estimate)
    }

    @Test
    fun resolve_onlyTwoStepRoute_usesItsFinalAmount() = runTest {
        val finalQuote = mockk<SwapProviderQuote> { every { amountOut } returns BigDecimal("3") }
        val route = mockk<MultiSwapRoute> { every { selectedLeg2Quote } returns finalQuote }
        coEvery { routeResolver.findRoute(any(), any(), transparent, any(), any(), any()) } returns route

        assertEquals(BigDecimal("3"), resolve(unified)?.options?.first()?.estimate)
    }

    @Test
    fun resolve_zeroPayout_isUnavailable() = runTest {
        quotes(transparent, amountOut = "0")

        assertNull(resolve(unified))
    }

    @Test
    fun resolve_typeNotSupportedByAccount_isListedButNotQuoted() = runTest {
        every { account.type } returns AccountType.ZCashSaplingKey("key")
        quotes(transparent, amountOut = "5")
        quotes(shielded, amountOut = "4")

        val hint = resolve(unified)

        assertEquals(shielded, hint?.best)
        assertEquals(listOf(transparent, unified, shielded), hint?.options?.map { it.token })
        coVerify(exactly = 0) { fetch(any(), any(), transparent, any(), any(), any(), any()) }
    }

    @Test
    fun resolve_payingWithZec_doesNotOfferTheSpentType() = runTest {
        quotes(transparent, amountOut = "5")

        assertNull(resolve(unified, tokenIn = transparent))
    }

    @Test
    fun resolve_notZec_doesNotRequestQuotes() = runTest {
        assertNull(resolve(tokenOut = bnb, tokenIn = unified))

        coVerify(exactly = 0) { fetch(any(), any(), any(), any(), any(), any(), any()) }
    }

    private suspend fun resolve(
        tokenOut: Token,
        tokenIn: Token = bnb,
        direction: SwapAmountDirection = SwapAmountDirection.In,
    ) = resolver.resolve(emptyList(), tokenIn, tokenOut, BigDecimal.ONE, direction, emptyMap())

    private fun quotes(tokenOut: Token, amountIn: String = "1", amountOut: String = "1") {
        val quote = mockk<SwapProviderQuote> {
            every { this@mockk.amountIn } returns BigDecimal(amountIn)
            every { this@mockk.amountOut } returns BigDecimal(amountOut)
        }
        coEvery { fetch(any(), any(), tokenOut, any(), any(), any(), any()) } returns listOf(quote)
    }

    private fun zec(type: AddressSpecType) = Token(
        coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC"),
        blockchain = Blockchain(BlockchainType.Zcash, "Zcash", null),
        type = TokenType.AddressSpecTyped(type),
        decimals = 8,
    )
}

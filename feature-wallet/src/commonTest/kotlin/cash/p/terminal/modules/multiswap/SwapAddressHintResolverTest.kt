package cash.p.terminal.modules.multiswap

import cash.p.terminal.core.testAccount
import cash.p.terminal.core.testAccountTokenSupport
import cash.p.terminal.core.testBtc
import cash.p.terminal.core.testTon
import cash.p.terminal.core.testZec
import cash.p.terminal.core.usecase.FetchSwapQuotesUseCase
import cash.p.terminal.entities.Address
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import cash.p.terminal.wallet.entities.TokenType.AddressType
import cash.p.terminal.wallet.entities.TokenType.Derivation
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger

class SwapAddressHintResolverTest {

    private val shielded = testZec(AddressSpecType.Shielded)
    private val transparent = testZec(AddressSpecType.Transparent)
    private val unified = testZec(AddressSpecType.Unified)

    private val btcBip44 = testBtc(Derivation.Bip44)
    private val btcBip49 = testBtc(Derivation.Bip49)
    private val btcBip84 = testBtc(Derivation.Bip84)
    private val btcBip86 = testBtc(Derivation.Bip86)

    private val ltcBip44 = ltc(TokenType.Derived(Derivation.Bip44))
    private val ltcBip49 = ltc(TokenType.Derived(Derivation.Bip49))
    private val ltcBip84 = ltc(TokenType.Derived(Derivation.Bip84))
    private val ltcBip86 = ltc(TokenType.Derived(Derivation.Bip86))
    private val ltcMweb = ltc(TokenType.Mweb)

    private val bchType0 = bch(AddressType.Type0)
    private val bchType145 = bch(AddressType.Type145)

    private val tonV4r2 = testTon(TokenType.Native)
    private val tonW5 = testTon(TokenType.TonW5Native)
    private val tonJettonV4r2 = testTon(TokenType.Jetton("EQMaster"))
    private val tonJettonW5 = testTon(TokenType.TonW5Jetton("EQMaster"))

    private val bnb = Token(
        coin = Coin(uid = "binancecoin", name = "BNB", code = "BNB"),
        blockchain = Blockchain(BlockchainType.BinanceSmartChain, "BSC", null),
        type = TokenType.Native,
        decimals = 18,
    )
    private val binancePegZec = Token(
        coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC"),
        blockchain = Blockchain(BlockchainType.BinanceSmartChain, "BSC", null),
        type = TokenType.Eip20("0x1ba42e5193dfa8b03d15dd1b86a3113bbbef8eeb"),
        decimals = 18,
    )
    private val thorchainBtc = Token(
        coin = Coin(uid = "bitcoin", name = "Bitcoin", code = "BTC"),
        blockchain = Blockchain(BlockchainType.Thorchain, "THORChain", null),
        type = TokenType.ThorchainAsset("btc-btc"),
        decimals = 8,
    )
    private val beam = Token(
        coin = Coin(uid = "beam", name = "Beam", code = "BEAM"),
        blockchain = Blockchain(BlockchainType.Beam, "Beam", null),
        type = TokenType.Native,
        decimals = 8,
    )
    private val dash = Token(
        coin = Coin(uid = "dash", name = "Dash", code = "DASH"),
        blockchain = Blockchain(BlockchainType.Dash, "Dash", null),
        type = TokenType.Native,
        decimals = 8,
    )
    private val pirateCash = Token(
        coin = Coin(uid = "piratecash", name = "PirateCash", code = "PIRATE"),
        blockchain = Blockchain(BlockchainType.PirateCash, "PirateCash", null),
        type = TokenType.Native,
        decimals = 8,
    )
    private val cosanta = Token(
        coin = Coin(uid = "cosanta", name = "Cosanta", code = "COSA"),
        blockchain = Blockchain(BlockchainType.Cosanta, "Cosanta", null),
        type = TokenType.Native,
        decimals = 8,
    )

    // Intentionally shuffled to verify SwapAddressHintResolver enforces canonical display ordering.
    private val allCatalogTokens = listOf(
        shielded, transparent, unified,
        btcBip86, btcBip44, btcBip84, btcBip49,
        ltcMweb, ltcBip86, ltcBip49, ltcBip44, ltcBip84,
        bchType145, bchType0,
        tonW5, tonV4r2,
    )

    private val marketKit = mockk<MarketKitWrapper> {
        every { tokens(any<List<TokenQuery>>()) } answers {
            val requested = firstArg<List<TokenQuery>>().toSet()
            allCatalogTokens.filter { it.tokenQuery in requested }
        }
    }
    private var activeAccount: Account = testAccount(AccountType.Mnemonic(
        List(12) { "word" },
        "",
        MnemonicScheme.Standard,
    ))
    private val accountManager = mockk<IAccountManager> {
        every { activeAccount } answers { this@SwapAddressHintResolverTest.activeAccount }
    }
    private val accountTokenSupport = testAccountTokenSupport()

    private val fetch = mockk<FetchSwapQuotesUseCase> {
        coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } returns emptyList()
    }
    private val routeResolver = mockk<MultiSwapRouteResolver> {
        coEvery { findRoute(any(), any(), any(), any(), any(), any()) } returns null
    }
    private val resolver = SwapAddressHintResolver(
        marketKit = marketKit,
        accountManager = accountManager,
        accountTokenSupport = accountTokenSupport,
        fetchSwapQuotesUseCase = fetch,
        routeResolver = routeResolver,
    )

    @Test
    fun resolve_exactIn_prefersLargestReceivedAmount() = runTest {
        quotes(transparent, amountOut = "5")
        quotes(shielded, amountOut = "6")

        val hint = resolve(unified)

        assertEquals(shielded, hint?.best)
        assertEquals(
            listOf(
                SwapAddressOption(transparent, BigDecimal("5")),
                SwapAddressOption(unified, null),
                SwapAddressOption(shielded, BigDecimal("6")),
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
        activeAccount = testAccount(AccountType.ZCashSaplingKey("key"))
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
    fun resolve_btcTaproot_offersBip84InCanonicalOrder() = runTest {
        quotes(btcBip84, amountOut = "0.5")

        val hint = resolve(btcBip86)

        assertEquals(btcBip84, hint?.best)
        assertEquals(
            listOf(btcBip44, btcBip49, btcBip84, btcBip86),
            hint?.options?.map { it.token },
        )
    }

    @Test
    fun resolve_ltcMweb_offersBip84WithAllFiveTypes() = runTest {
        quotes(ltcBip84, amountOut = "12")

        val hint = resolve(ltcMweb)

        assertEquals(ltcBip84, hint?.best)
        assertEquals(
            listOf(ltcBip44, ltcBip49, ltcBip84, ltcBip86, ltcMweb),
            hint?.options?.map { it.token },
        )
    }

    @Test
    fun resolve_bchType0_offersType145() = runTest {
        quotes(bchType145, amountOut = "2.5")

        val hint = resolve(bchType0)

        assertEquals(bchType145, hint?.best)
        assertEquals(listOf(bchType0, bchType145), hint?.options?.map { it.token })
    }

    @Test
    fun resolve_bchType145_offersType0() = runTest {
        quotes(bchType0, amountOut = "2.1")

        val hint = resolve(bchType145)

        assertEquals(bchType0, hint?.best)
        assertEquals(listOf(bchType0, bchType145), hint?.options?.map { it.token })
    }

    @Test
    fun resolve_nativeTonW5_offersV4r2() = runTest {
        quotes(tonV4r2, amountOut = "10")

        val hint = resolve(tonW5)

        assertEquals(tonV4r2, hint?.best)
        assertEquals(listOf(tonV4r2, tonW5), hint?.options?.map { it.token })
    }

    @Test
    fun resolve_nativeTonV4r2_offersW5() = runTest {
        quotes(tonW5, amountOut = "10")

        val hint = resolve(tonV4r2)

        assertEquals(tonW5, hint?.best)
        assertEquals(listOf(tonV4r2, tonW5), hint?.options?.map { it.token })
    }

    @Test
    fun resolve_unsupportedCoinsAndWrappedCopies_skipCatalogAndQuotes() = runTest {
        listOf(
            bnb, binancePegZec, thorchainBtc, beam, dash, pirateCash, cosanta, tonJettonV4r2, tonJettonW5,
        ).forEach { tokenOut ->
            assertNull(resolve(tokenOut = tokenOut, tokenIn = unified))
        }

        verify(exactly = 0) { marketKit.tokens(any<List<TokenQuery>>()) }
        coVerify(exactly = 0) { fetch(any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun resolve_tangemHardwareCard_doesNotQuoteExcludedBip86() = runTest {
        activeAccount = testAccount(AccountType.HardwareCard("card-id", 0, "pub", 0))
        quotes(btcBip86, amountOut = "9")
        quotes(btcBip49, amountOut = "4")

        val hint = resolve(btcBip84)

        assertEquals(btcBip49, hint?.best)
        assertNull(hint?.options?.first { it.token == btcBip86 }?.estimate)
        coVerify(exactly = 0) { fetch(any(), any(), btcBip86, any(), any(), any(), any()) }
    }

    @Test
    fun resolve_evmPrivateKey_doesNotQuoteBitcoinAlternatives() = runTest {
        activeAccount = testAccount(AccountType.EvmPrivateKey(BigInteger.ONE))
        quotes(btcBip84, amountOut = "1")

        assertNull(resolve(btcBip86))
        coVerify(exactly = 0) { fetch(any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun resolve_tonAddressAccount_doesNotQuoteW5() = runTest {
        activeAccount = testAccount(AccountType.TonAddress("EQAddress"))
        quotes(tonW5, amountOut = "10")

        assertNull(resolve(tonV4r2))
        coVerify(exactly = 0) { fetch(any(), any(), tonW5, any(), any(), any(), any()) }
    }

    @Test
    fun resolve_customRecipientInSettings_returnsNullWithoutQuoting() = runTest {
        quotes(btcBip84, amountOut = "0.5")

        val hint = resolver.resolve(
            providers = emptyList(),
            tokenIn = bnb,
            tokenOut = btcBip86,
            amount = BigDecimal.ONE,
            direction = SwapAmountDirection.In,
            settings = mapOf("recipient" to Address("bc1qcustom"), "slippage" to BigDecimal.ONE),
        )

        assertNull(hint)
        coVerify(exactly = 0) { fetch(any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun resolve_missingCatalogTwin_returnsNullWithoutQuoting() = runTest {
        every { marketKit.tokens(any<List<TokenQuery>>()) } returns listOf(tonV4r2)

        assertNull(resolve(tonV4r2))
        coVerify(exactly = 0) { fetch(any(), any(), any(), any(), any(), any(), any()) }
    }

    private suspend fun resolve(
        tokenOut: Token,
        tokenIn: Token = bnb,
        direction: SwapAmountDirection = SwapAmountDirection.In,
    ) = resolver.resolve(emptyList<IMultiSwapProvider>(), tokenIn, tokenOut, BigDecimal.ONE, direction, emptyMap())

    private fun quotes(tokenOut: Token, amountIn: String = "1", amountOut: String = "1") {
        val quote = mockk<SwapProviderQuote> {
            every { this@mockk.amountIn } returns BigDecimal(amountIn)
            every { this@mockk.amountOut } returns BigDecimal(amountOut)
        }
        coEvery { fetch(any(), any(), tokenOut, any(), any(), any(), any()) } returns listOf(quote)
    }

    private fun ltc(type: TokenType) = Token(
        coin = Coin(uid = "litecoin", name = "Litecoin", code = "LTC"),
        blockchain = Blockchain(BlockchainType.Litecoin, "Litecoin", null),
        type = type,
        decimals = 8,
    )

    private fun bch(type: AddressType) = Token(
        coin = Coin(uid = "bitcoin-cash", name = "Bitcoin Cash", code = "BCH"),
        blockchain = Blockchain(BlockchainType.BitcoinCash, "Bitcoin Cash", null),
        type = TokenType.AddressTyped(type),
        decimals = 8,
    )

    @Test
    fun addressTypeLabel_zcashSpecs_isTheShortTitleWithPqForPostQuantum() {
        assertEquals(
            listOf("Shielded", "Transparent", "Unified", "PQ"),
            AddressSpecType.entries.map { testZec(it).addressTypeLabel },
        )
    }

}

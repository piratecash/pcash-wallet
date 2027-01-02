package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.core.AccountTokenSupport
import cash.p.terminal.core.testAccount
import cash.p.terminal.core.testAccountTokenSupport
import cash.p.terminal.core.testBtc
import cash.p.terminal.core.testZec
import cash.p.terminal.entities.Address
import cash.p.terminal.modules.multiswap.ISwapFinalQuote
import cash.p.terminal.modules.multiswap.SwapQuoteThorChain
import cash.p.terminal.modules.multiswap.action.ActionCreate
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.settings.SwapSettingRecipient
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IReceiveAdapter
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.math.BigDecimal
import kotlin.test.assertFailsWith

class BaseThorChainProviderTest {

    private val api = mockk<ThornodeAPI>()
    private val marketKit = mockk<MarketKitWrapper>()
    private val walletUseCase = mockk<WalletUseCase>(relaxed = true)
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private var activeAccount: Account = testAccount(AccountType.Mnemonic(
        List(12) { "word" },
        "",
        MnemonicScheme.Standard,
    ))
    private val accountManager = mockk<IAccountManager> {
        every { activeAccount } answers { this@BaseThorChainProviderTest.activeAccount }
    }

    private val rune = token(BlockchainType.Thorchain, TokenType.Native, "RUNE", 8)
    private val tcy = token(BlockchainType.Thorchain, TokenType.ThorchainAsset("tcy"), "TCY", 8)
    private val securedBtc = token(BlockchainType.Thorchain, TokenType.ThorchainAsset("btc-btc"), "BTC", 8)
    private val cacao = token(BlockchainType.Mayachain, TokenType.Native, "CACAO", 10)
    private val eth = token(BlockchainType.Ethereum, TokenType.Native, "ETH", 18)
    private val btcBip84 = testBtc(TokenType.Derivation.Bip84)
    private val btcBip86 = testBtc(TokenType.Derivation.Bip86)
    private val ltcBip84 = token(BlockchainType.Litecoin, TokenType.Derived(TokenType.Derivation.Bip84), "LTC", 8)
    private val ltcMweb = token(BlockchainType.Litecoin, TokenType.Mweb, "LTC", 8)
    private val zecTransparent = testZec(TokenType.AddressSpecType.Transparent)
    private val zecTokens = TokenType.AddressSpecType.entries.map(::testZec)
    private val tokens = (
        listOf(rune, tcy, securedBtc, cacao, eth, btcBip84, btcBip86, ltcBip84, ltcMweb) + zecTokens
    ).associateBy { it.tokenQuery }
    private val providers = listOf(ThorChainProvider, MayaProvider)
    private val originalApis = providers.map { it.thornodeAPI }

    @Before
    fun setUp() {
        startKoin {
            modules(module {
                single<SwapProviderTransactionFactory> { mockk(relaxed = true) }
                single<WalletUseCase> { walletUseCase }
                single<IAdapterManager> { adapterManager }
                single<IAccountManager> { accountManager }
                single<AccountTokenSupport> { testAccountTokenSupport() }
                single<MarketKitWrapper> { marketKit }
            })
        }
        every { marketKit.token(any<TokenQuery>()) } answers { tokens[firstArg()] }
        every { marketKit.tokens(any<List<TokenQuery>>()) } answers {
            firstArg<List<TokenQuery>>().mapNotNull(tokens::get)
        }
        providers.forEach { it.setThornodeApi(api) }
        coEvery { api.securedAssets() } returns listOf(ThornodeAPI.Response.SecuredAsset("BTC-BTC"))
    }

    @After
    fun tearDown() {
        providers.zip(originalApis).forEach { (provider, original) -> provider.setThornodeApi(original) }
        unmockkAll()
        stopKoin()
    }

    @Test
    fun start_thorchainPools_mapsRuneTcyAndSecuredAssets() = runTest {
        pools("ETH.ETH", "THOR.TCY", "GAIA.ATOM")

        ThorChainProvider.start()

        assertTrue(ThorChainProvider.supports(eth, rune))
        assertTrue(ThorChainProvider.supports(eth, tcy))
        assertTrue(ThorChainProvider.supports(rune, securedBtc))
    }

    @Test
    fun start_securedAssetsUnavailable_keepsPools() = runTest {
        pools("ETH.ETH", "THOR.TCY")
        coEvery { api.securedAssets() } throws IOException("offline")

        ThorChainProvider.start()

        assertTrue(ThorChainProvider.supports(eth, tcy))
        assertFalse(ThorChainProvider.supports(eth, securedBtc))
    }

    @Test
    fun start_maya_mapsCacaoAndThorRuneWithoutSecuredAssets() = runTest {
        pools("THOR.RUNE", "ETH.ETH")

        MayaProvider.start()

        assertTrue(MayaProvider.supports(cacao, rune))
        assertTrue(MayaProvider.supports(eth, cacao))
        coVerify(exactly = 0) { api.securedAssets() }
    }

    @Test
    fun start_litecoinPool_excludesMwebSource() = runTest {
        pools("LTC.LTC")

        ThorChainProvider.start()

        assertTrue(ThorChainProvider.supports(ltcBip84, rune))
        assertFalse(ThorChainProvider.supports(ltcMweb, rune))
    }

    @Test
    fun supports_zecPool_onlyTransparentInBothDirections() = runTest {
        pools("THOR.RUNE", "ZEC.ZEC")

        providers.forEach { provider ->
            provider.start()

            assertEquals(listOf(zecTransparent), zecTokens.filter { provider.supports(rune, it) })
            assertEquals(listOf(zecTransparent), zecTokens.filter { provider.supports(it, rune) })
        }
    }

    @Test
    fun supports_zecOnHardwareWallet_onlyAsOutput() = runTest {
        pools("THOR.RUNE", "ZEC.ZEC")
        activeAccount = testAccount(AccountType.HardwareCard("card-id", 0, "pub", 0))

        providers.forEach { provider ->
            provider.start()

            assertTrue(provider.supports(rune, zecTransparent))
            assertFalse(provider.supports(zecTransparent, rune))
        }
    }

    @Test
    fun fetchFinalQuote_zecInput_paysTheVaultWithTheText() = runTest {
        pools("THOR.RUNE", "ZEC.ZEC")

        listOf(MayaProvider to "t1vault", ThorChainProvider to "tex1vault").forEach { (provider, vault) ->
            provider.start()
            stubQuote(inboundAddress = vault, recommendedGasRate = "90000")

            val quote = finalQuote(provider, zecTransparent, rune, BigDecimal("0.05"))

            assertEquals(
                SendTransactionData.ZcashVault(vault, BigDecimal("0.05"), MEMO),
                quote.sendTransactionData,
            )
        }
    }

    @Test
    fun fetchFinalQuote_zecInputTextOf80Bytes_isPaid() = runTest {
        val text = "é".repeat(40)

        assertEquals(text, (zecFinalQuote(memo = text).sendTransactionData as SendTransactionData.ZcashVault).opReturn)
    }

    @Test
    fun fetchFinalQuote_zecInputTextBlankOrOver80Bytes_isRefused() = runTest {
        listOf("", " ", "x".repeat(81), "é".repeat(41)).forEach { text ->
            assertFailsWith<SwapDepositMemoUnsupported> { zecFinalQuote(memo = text) }
        }
    }

    @Test
    fun fetchFinalQuote_zecVaultNotPayableWithText_fails() = runTest {
        listOf("u1vault", "t3vault", "zs1vault").forEach { vault ->
            assertFailsWith<IllegalStateException> { zecFinalQuote(vault = vault) }
        }
    }

    @Test
    fun fetchFinalQuote_protocolRefusesTheTextLength_isMemoUnsupported() = runTest {
        pools("THOR.RUNE", "BTC.BTC")
        ThorChainProvider.start()
        stubQuoteRefusal("generated memo too long for source chain: invalid request")

        assertFailsWith<SwapDepositMemoUnsupported> {
            finalQuote(ThorChainProvider, btcBip84, rune, BigDecimal.ONE)
        }
    }

    @Test
    fun fetchFinalQuote_otherRefusal_isKept() = runTest {
        pools("THOR.RUNE", "BTC.BTC")
        ThorChainProvider.start()
        stubQuoteRefusal("amount less than min swap amount: invalid request")

        assertFailsWith<HttpException> { finalQuote(ThorChainProvider, btcBip84, rune, BigDecimal.ONE) }
    }

    @Test
    fun fetchQuote_zecOutput_offersNoCustomRecipient() = runTest {
        pools("THOR.RUNE", "ETH.ETH", "ZEC.ZEC")
        stubQuote(inboundAddress = VAULT)

        providers.forEach { provider ->
            provider.start()
            val (zecSettings, ethSettings) = listOf(zecTransparent, eth).map { tokenOut ->
                provider.fetchQuote(rune, tokenOut, BigDecimal.ONE, emptyMap()).settings
            }

            assertEquals(listOf("slippage"), zecSettings.map { it.id })
            assertTrue(ethSettings.any { it is SwapSettingRecipient })
        }
    }

    @Test
    fun fetchFinalQuote_zecOutputWithoutRecipient_sendsToWalletAddress() = runTest {
        pools("THOR.RUNE", "ZEC.ZEC")
        stubQuote(inboundAddress = VAULT, expectedAmountOut = BigDecimal(4_546_603))
        every { adapterManager.getAdapterForToken<IReceiveAdapter>(zecTransparent) } returns mockk {
            every { receiveAddress } returns ZEC_ADDRESS
        }

        providers.forEach { provider ->
            provider.start()

            val quote = finalQuote(provider, rune, zecTransparent, BigDecimal.ONE, recipient = null)

            assertEquals(0, BigDecimal("0.04546603").compareTo(quote.amountOut))
        }
        coVerify(exactly = providers.size) {
            api.quoteSwap(
                fromAsset = "THOR.RUNE",
                toAsset = "ZEC.ZEC",
                amount = any(),
                streamingInterval = any(),
                streamingQuantity = any(),
                destination = ZEC_ADDRESS,
                affiliate = any(),
                affiliateBps = any(),
                toleranceBps = any(),
            )
        }
    }

    @Test
    fun fetchFinalQuote_runeWithoutInboundAddress_depositsRune() = runTest {
        pools("ETH.ETH")
        ThorChainProvider.start()
        stubQuote(inboundAddress = null)

        val quote = finalQuote(ThorChainProvider, rune, eth, BigDecimal("1.5"))

        assertEquals(
            SendTransactionData.Thorchain.Deposit("THOR.RUNE", BigDecimal("1.5"), MEMO),
            quote.sendTransactionData,
        )
        coVerify {
            api.quoteSwap(
                fromAsset = "THOR.RUNE",
                toAsset = "ETH.ETH",
                amount = 150_000_000,
                streamingInterval = any(),
                streamingQuantity = any(),
                destination = RECIPIENT,
                affiliate = any(),
                affiliateBps = any(),
                toleranceBps = any(),
            )
        }
    }

    @Test
    fun fetchFinalQuote_runeWithInboundAddress_sendsToVault() = runTest {
        pools("THOR.RUNE")
        MayaProvider.start()
        stubQuote(inboundAddress = VAULT)

        val quote = finalQuote(MayaProvider, rune, cacao, BigDecimal("1.5"))

        assertEquals(
            SendTransactionData.Thorchain.Send(VAULT, BigDecimal("1.5"), MEMO),
            quote.sendTransactionData,
        )
    }

    @Test
    fun fetchFinalQuote_cacaoInput_scalesAmountByTenDecimals() = runTest {
        pools("THOR.RUNE")
        MayaProvider.start()
        stubQuote(inboundAddress = null)

        finalQuote(MayaProvider, cacao, rune, BigDecimal("1.5"))

        coVerify {
            api.quoteSwap(
                fromAsset = "MAYA.CACAO",
                toAsset = "THOR.RUNE",
                amount = 15_000_000_000,
                streamingInterval = any(),
                streamingQuantity = any(),
                destination = RECIPIENT,
                affiliate = any(),
                affiliateBps = any(),
                toleranceBps = any(),
            )
        }
    }

    @Test
    fun fetchFinalQuote_cacaoOutput_scalesAmountOutByTenDecimals() = runTest {
        pools("THOR.RUNE")
        MayaProvider.start()
        stubQuote(inboundAddress = VAULT, expectedAmountOut = BigDecimal(15_000_000_000))

        val quote = finalQuote(MayaProvider, rune, cacao, BigDecimal.ONE)

        assertEquals(0, BigDecimal("1.5").compareTo(quote.amountOut))
    }

    @Test
    fun fetchQuote_omitsDestinationAndSucceedsWithoutWalletOrMemo() = runTest {
        pools("ETH.ETH", "BTC.BTC")
        ThorChainProvider.start()
        every { walletUseCase.getWallet(eth) } returns mockk(relaxed = true)
        every { walletUseCase.getWallet(btcBip84) } returns null
        every { adapterManager.getAdapterForToken<Any>(btcBip84) } returns null
        stubQuote(inboundAddress = VAULT, memo = null, expectedAmountOut = BigDecimal(200_000_000))

        val quote = ThorChainProvider.fetchQuote(eth, btcBip84, BigDecimal.ONE, emptyMap())

        assertEquals(0, BigDecimal("2").compareTo(quote.amountOut))
        assertTrue(quote.actionRequired is ActionCreate)
        coVerify {
            api.quoteSwap(
                fromAsset = "ETH.ETH",
                toAsset = "BTC.BTC",
                amount = any(),
                streamingInterval = any(),
                streamingQuantity = any(),
                destination = isNull(),
                affiliate = any(),
                affiliateBps = any(),
                toleranceBps = any(),
            )
        }
    }

    @Test(expected = SwapError.NoDestinationAddress::class)
    fun fetchQuote_unsupportedHardwareWalletOutput_throwsNoDestinationAddress() = runTest {
        pools("ETH.ETH", "BTC.BTC")
        ThorChainProvider.start()
        activeAccount = testAccount(AccountType.HardwareCard("card-id", 0, "pub", 0))

        ThorChainProvider.fetchQuote(eth, btcBip86, BigDecimal.ONE, emptyMap())
    }

    @Test
    fun fetchQuote_withExplicitRecipient_forwardsDestination() = runTest {
        pools("ETH.ETH", "BTC.BTC")
        ThorChainProvider.start()
        activeAccount = testAccount(AccountType.HardwareCard("card-id", 0, "pub", 0))
        stubQuote(inboundAddress = VAULT, memo = null)

        ThorChainProvider.fetchQuote(eth, btcBip86, BigDecimal.ONE, mapOf("recipient" to Address(RECIPIENT)))

        coVerify {
            api.quoteSwap(
                fromAsset = "ETH.ETH",
                toAsset = "BTC.BTC",
                amount = any(),
                streamingInterval = any(),
                streamingQuantity = any(),
                destination = RECIPIENT,
                affiliate = any(),
                affiliateBps = any(),
                toleranceBps = any(),
            )
        }
    }

    @Test(expected = IllegalStateException::class)
    fun fetchFinalQuote_protocolInputWithNullMemo_throws() = runTest {
        pools("ETH.ETH")
        ThorChainProvider.start()
        stubQuote(inboundAddress = null, memo = null)

        finalQuote(ThorChainProvider, rune, eth, BigDecimal.ONE)
    }

    @Test(expected = IllegalStateException::class)
    fun fetchFinalQuote_evmInputWithNullMemo_throws() = runTest {
        pools("ETH.ETH", "BTC.BTC")
        ThorChainProvider.start()
        stubQuote(inboundAddress = VAULT, recommendedGasRate = "10", memo = null)

        finalQuote(ThorChainProvider, eth, btcBip84, BigDecimal.ONE)
    }

    // The providers are singletons that read the API field directly, so a getter stub never reaches start().
    private fun BaseThorChainProvider.setThornodeApi(value: ThornodeAPI) {
        BaseThorChainProvider::class.java.getDeclaredField("thornodeAPI").apply { isAccessible = true }.set(this, value)
    }

    private fun pools(vararg assets: String) {
        coEvery { api.pools() } returns assets.map { ThornodeAPI.Response.Pool(it, "Available") }
    }

    private suspend fun zecFinalQuote(vault: String = "t1vault", memo: String = MEMO): ISwapFinalQuote {
        pools("THOR.RUNE", "ZEC.ZEC")
        MayaProvider.start()
        stubQuote(inboundAddress = vault, recommendedGasRate = "90000", memo = memo)
        return finalQuote(MayaProvider, zecTransparent, rune, BigDecimal.ONE)
    }

    private fun stubQuoteRefusal(message: String) {
        coEvery {
            api.quoteSwap(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } throws HttpException(Response.error<Any>(400, """{"code":3,"message":"$message"}""".toResponseBody()))
    }

    private fun stubQuote(
        inboundAddress: String?,
        expectedAmountOut: BigDecimal = BigDecimal(100_000_000),
        recommendedGasRate: String? = null,
        memo: String? = MEMO,
    ) {
        coEvery {
            api.quoteSwap(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns
            ThornodeAPI.Response.QuoteSwap(
                inbound_address = inboundAddress,
                fees = ThornodeAPI.Response.QuoteSwap.Fees(
                    affiliate = BigDecimal.ZERO,
                    outbound = BigDecimal.ZERO,
                    liquidity = BigDecimal.ZERO,
                    total = BigDecimal.ZERO,
                ),
                router = null,
                expiry = 0,
                dust_threshold = null,
                recommended_gas_rate = recommendedGasRate,
                memo = memo,
                expected_amount_out = expectedAmountOut,
            )
    }

    private suspend fun finalQuote(
        provider: BaseThorChainProvider,
        tokenIn: Token,
        tokenOut: Token,
        amountIn: BigDecimal,
        recipient: String? = RECIPIENT,
    ) = provider.fetchFinalQuote(
        tokenIn = tokenIn,
        tokenOut = tokenOut,
        amountIn = amountIn,
        swapSettings = mapOf("recipient" to recipient?.let(::Address)),
        sendTransactionSettings = null,
        swapQuote = SwapQuoteThorChain(
            amountOut = BigDecimal.ONE,
            priceImpact = null,
            fields = emptyList(),
            settings = emptyList(),
            tokenIn = tokenIn,
            tokenOut = tokenOut,
            amountIn = amountIn,
            actionRequired = null,
            cautions = emptyList(),
            slippageThreshold = BigDecimal.ZERO,
        ),
    )

    private fun token(blockchainType: BlockchainType, type: TokenType, code: String, decimals: Int) = Token(
        coin = Coin(uid = code.lowercase(), name = code, code = code),
        blockchain = Blockchain(blockchainType, blockchainType.uid, null),
        type = type,
        decimals = decimals,
    )

    private companion object {
        const val MEMO = "=:ETH.ETH:0xrecipient"
        const val VAULT = "thor1vault"
        const val ZEC_ADDRESS = "t1recipient"
        const val RECIPIENT = "0x1111111111111111111111111111111111111111"
    }
}

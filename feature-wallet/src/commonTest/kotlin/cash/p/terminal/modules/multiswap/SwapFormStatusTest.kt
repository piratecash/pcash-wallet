package cash.p.terminal.modules.multiswap

import cash.p.terminal.entities.CoinValue
import cash.p.terminal.modules.balance.monero.MoneroAwaitingInfo
import cash.p.terminal.modules.premium.PremiumAmountHintState
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class SwapFormStatusTest {
    private val eth = Token(
        coin = Coin(uid = "ethereum", name = "Ethereum", code = "ETH", marketCapRank = null, image = null),
        blockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null),
        type = TokenType.Native,
        decimals = 18,
    )
    private val usdt = Token(
        coin = Coin(uid = "tether", name = "Tether", code = "USDT", marketCapRank = null, image = null),
        blockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null),
        type = TokenType.Eip20("0xdac17f958d2ee523a2206206994597c13d831ec7"),
        decimals = 6,
    )
    private val quote = mockk<SwapProviderQuote>(relaxed = true)

    @Test
    fun formStatus_formatError_invalidAmountBeforeAmountAndQuoteErrors() {
        val status = state(
            formatError = SwapAmountFormatError(SwapAmountDirection.In, 6),
            amountIn = null,
            error = NoSupportedSwapProvider(),
        ).formStatus()

        assertEquals(SwapFormStatus.Error(SwapStatusText.InvalidAmount(6)), status)
    }

    @Test
    fun formStatus_formatErrorInSats_asksForWholeSats() {
        val error = SwapAmountFormatError(SwapAmountDirection.In, 0, wholeSats = true)

        val status = state(formatError = error).formStatus()

        assertEquals(SwapFormStatus.Error(SwapStatusText.InvalidAmount(0, wholeSats = true)), status)
    }

    @Test
    fun formStatus_formatErrorWithoutTokenOut_asksForToken() {
        val status = state(formatError = SwapAmountFormatError(SwapAmountDirection.In, 2), tokenOut = null).formStatus()

        assertEquals(SwapFormStatus.Hint(SwapStatusText.SelectTokenOut), status)
    }

    @Test
    fun formStatus_noTokens_asksForTokens() {
        assertEquals(SwapFormStatus.Hint(SwapStatusText.SelectTokenIn), state(tokenIn = null).formStatus())
        assertEquals(SwapFormStatus.Hint(SwapStatusText.SelectTokenOut), state(tokenOut = null).formStatus())
    }

    @Test
    fun formStatus_noAmount_asksForAmount() {
        assertEquals(SwapFormStatus.Hint(SwapStatusText.EnterAmount), state(amountIn = null).formStatus())
    }

    @Test
    fun formStatus_zeroAmount_zeroError() {
        assertEquals(SwapFormStatus.Error(SwapStatusText.Zero), state(amountIn = BigDecimal.ZERO).formStatus())
    }

    @Test
    fun formStatus_insufficientBalance_showsMaxSpendAmount() {
        val status = insufficient(balance = BigDecimal("2"), maxSpend = BigDecimal("1.5")).formStatus()

        assertEquals(SwapFormStatus.Error(SwapStatusText.Insufficient(CoinValue(eth, BigDecimal("1.5")))), status)
    }

    @Test
    fun formStatus_insufficientBalanceHidden_doesNotRevealAmount() {
        val status = insufficient(balance = BigDecimal("2"), maxSpend = BigDecimal("1.5"), hidden = true).formStatus()

        assertEquals(SwapFormStatus.Error(SwapStatusText.InsufficientHidden("ETH")), status)
    }

    @Test
    fun formStatus_zeroBalance_noCoin() {
        val status = insufficient(balance = BigDecimal.ZERO, maxSpend = BigDecimal.ZERO).formStatus()

        assertEquals(SwapFormStatus.Error(SwapStatusText.NoCoin("ETH")), status)
    }

    @Test
    fun formStatus_zeroSpendableButWalletBalance_insufficientNotNoCoin() {
        val status = state(
            error = SwapError.InsufficientBalanceFrom,
            availableBalance = BigDecimal.ZERO,
            displayBalance = BigDecimal("0.05"),
            maxSpendAmount = BigDecimal.ZERO,
        ).formStatus()

        assertEquals(SwapFormStatus.Error(SwapStatusText.Insufficient(CoinValue(eth, BigDecimal.ZERO))), status)
    }

    @Test
    fun formStatus_allBalanceAwaitingConfirmations_insufficientNotNoCoin() {
        val status = state(
            error = SwapError.InsufficientBalanceFrom,
            availableBalance = BigDecimal.ZERO,
            maxSpendAmount = BigDecimal.ZERO,
        ).copy(
            moneroAwaiting = MoneroAwaitingInfo(
                total = BigDecimal("30"),
                available = BigDecimal.ZERO,
                awaiting = BigDecimal("30"),
                progress = null,
            ),
        ).formStatus()

        assertEquals(SwapFormStatus.Error(SwapStatusText.Insufficient(CoinValue(eth, BigDecimal.ZERO))), status)
    }

    @Test
    fun formStatus_zeroBalanceHidden_doesNotRevealEmptyWallet() {
        val status = insufficient(balance = BigDecimal.ZERO, maxSpend = BigDecimal.ZERO, hidden = true).formStatus()

        assertEquals(SwapFormStatus.Error(SwapStatusText.InsufficientHidden("ETH")), status)
    }

    @Test
    fun formStatus_depositTooSmall_minAmountInPayCoin() {
        val status = state(error = SwapDepositTooSmall(BigDecimal("0.1"))).formStatus()

        assertEquals(SwapFormStatus.Error(SwapStatusText.MinAmount(CoinValue(eth, BigDecimal("0.1")))), status)
    }

    @Test
    fun formStatus_depositTooSmallWithoutNetwork_minAmountKeepsCoin() {
        val status = state(error = SwapDepositTooSmall(BigDecimal("0.1")), networkAvailable = false).formStatus()

        assertEquals(SwapFormStatus.Error(SwapStatusText.MinAmount(CoinValue(eth, BigDecimal("0.1")))), status)
    }

    @Test
    fun formStatus_cexMinimumOnExactOut_minAmountInReceiveCoin() {
        val status = state(error = SwapDepositTooSmall(BigDecimal("1"), belowCexThreshold = true))
            .copy(direction = SwapAmountDirection.Out, requestedAmountOut = BigDecimal("0.5"))
            .formStatus()

        assertEquals(SwapFormStatus.Error(SwapStatusText.MinAmount(CoinValue(usdt, BigDecimal("1")))), status)
    }

    @Test
    fun formStatus_amountOverMaximum_maxAmountInPayCoin() {
        val status = state(error = SwapAmountOutOfRange(BigDecimal("5"))).formStatus()

        assertEquals(SwapFormStatus.Error(SwapStatusText.MaxAmount(CoinValue(eth, BigDecimal("5")))), status)
    }

    @Test
    fun formStatus_outOfRangeWithoutMaximum_errorText() {
        val error = SwapAmountOutOfRange()

        assertEquals(SwapFormStatus.Error(SwapStatusText.FromError(error)), state(error = error).formStatus())
    }

    @Test
    fun formStatus_noEnabledProvider_configure() {
        val error = NoEnabledSwapProvider()

        assertEquals(
            SwapFormStatus.Error(SwapStatusText.FromError(error), listOf(SwapFormStatusAction.ConfigureProviders)),
            state(error = error).formStatus(),
        )
    }

    @Test
    fun formStatus_noNetwork_errorWithoutActions() {
        val error = IllegalStateException("offline")

        assertEquals(
            SwapFormStatus.Error(SwapStatusText.FromError(error)),
            state(error = error, networkAvailable = false).formStatus(),
        )
    }

    @Test
    fun formStatus_noQuotes_errorWithoutActions() {
        listOf(NoSupportedSwapProvider(), SwapRouteNotFound(), NoExactOutSwapProvider()).forEach { error ->
            assertEquals(
                SwapFormStatus.Error(SwapStatusText.FromError(error)),
                state(error = error).formStatus(),
            )
        }
    }

    @Test
    fun formStatus_noQuotesWithDisabledProviders_configure() {
        val error = NoExactOutSwapProvider()

        assertEquals(
            SwapFormStatus.Error(SwapStatusText.FromError(error), listOf(SwapFormStatusAction.ConfigureProviders)),
            state(error = error, hasDisabledProviders = true).formStatus(),
        )
    }

    @Test
    fun formStatus_walletSyncing_hintWithProgress() {
        val error = WalletSyncing()

        assertEquals(
            SwapFormStatus.Hint(SwapStatusText.FromError(error), progress = true),
            state(error = error).formStatus(),
        )
    }

    @Test
    fun formStatus_otherError_errorText() {
        val error = PriceImpactTooHigh("Provider")

        assertEquals(SwapFormStatus.Error(SwapStatusText.FromError(error)), state(error = error).formStatus())
    }

    @Test
    fun formStatus_addressHint_none() {
        val status = state(error = NoSupportedSwapProvider(), addressHint = mockk()).formStatus()

        assertEquals(SwapFormStatus.None, status)
    }

    @Test
    fun formStatus_calculatingForNewInput_shownOnlyWhenVisible() {
        assertEquals(SwapFormStatus.None, state(quoting = true).formStatus())
        assertEquals(SwapFormStatus.Calculating, state(quoting = true, calculatingVisible = true).formStatus())
    }

    @Test
    fun calculating_noTokenOutWhileQuoting_false() {
        assertFalse(state(tokenOut = null, quoting = true).calculating)
    }

    @Test
    fun calculating_amountClearedWhileQuoting_false() {
        assertFalse(state(amountIn = null, quoting = true).calculating)
    }

    @Test
    fun formStatus_quoteArrivedWhileCalculatingVisible_staysCalculating() {
        val status = state(quote = quote, quoteMatchesInput = true, calculatingVisible = true).formStatus()

        assertEquals(SwapFormStatus.Calculating, status)
    }

    @Test
    fun formStatus_errorWhileCalculatingVisible_showsError() {
        val status = state(error = SwapDepositTooSmall(BigDecimal("0.1")), calculatingVisible = true).formStatus()

        assertEquals(SwapFormStatus.Error(SwapStatusText.MinAmount(CoinValue(eth, BigDecimal("0.1")))), status)
    }

    @Test
    fun formStatus_searchingOtherOptions_hint() {
        val status = state(quoting = true, searchingOtherOptions = true).formStatus()

        assertEquals(SwapFormStatus.Hint(SwapStatusText.CheckingOtherOptions, progress = true), status)
    }

    @Test
    fun formStatus_backgroundRefresh_none() {
        val status = state(quoting = true, quoteMatchesInput = true, quote = quote).formStatus()

        assertEquals(SwapFormStatus.None, status)
    }

    @Test
    fun formStatus_feeBalanceShort_feeShortWithFeeCoin() {
        val status = state(quote = quote, insufficientFeeBalance = true, feeToken = eth).formStatus()

        assertEquals(SwapFormStatus.Error(SwapStatusText.FeeShort("ETH")), status)
    }

    @Test
    fun formStatus_readyQuote_none() {
        assertEquals(SwapFormStatus.None, state(quote = quote, quoteMatchesInput = true).formStatus())
    }

    @Test
    fun amountHighlighted_amountError_marksInputSideOnly() {
        val state = insufficient(balance = BigDecimal.ONE, maxSpend = BigDecimal.ONE)

        assertTrue(state.amountHighlighted(SwapAmountDirection.In))
        assertFalse(state.amountHighlighted(SwapAmountDirection.Out))
    }

    @Test
    fun amountHighlighted_overPremiumFree_marksPaySide() {
        val premiumHint = PremiumAmountHintState(BigDecimal.ONE, BigDecimal.TEN, amountExceedsFree = true)

        assertTrue(state(quote = quote, premiumHint = premiumHint).amountHighlighted(SwapAmountDirection.In))
    }

    private fun insufficient(balance: BigDecimal, maxSpend: BigDecimal, hidden: Boolean = false) = state(
        error = SwapError.InsufficientBalanceFrom,
        availableBalance = balance,
        maxSpendAmount = maxSpend,
        balanceHidden = hidden,
    )

    @Suppress("LongParameterList")
    private fun state(
        tokenIn: Token? = eth,
        tokenOut: Token? = usdt,
        amountIn: BigDecimal? = BigDecimal.ONE,
        error: Throwable? = null,
        quoting: Boolean = false,
        quote: SwapProviderQuote? = null,
        formatError: SwapAmountFormatError? = null,
        availableBalance: BigDecimal? = BigDecimal.TEN,
        displayBalance: BigDecimal? = availableBalance,
        maxSpendAmount: BigDecimal? = BigDecimal.TEN,
        balanceHidden: Boolean = false,
        networkAvailable: Boolean = true,
        hasDisabledProviders: Boolean = false,
        addressHint: SwapAddressHint? = null,
        searchingOtherOptions: Boolean = false,
        calculatingVisible: Boolean = false,
        quoteMatchesInput: Boolean = false,
        insufficientFeeBalance: Boolean = false,
        feeToken: Token? = null,
        premiumHint: PremiumAmountHintState? = null,
    ) = SwapUiState(
        amountIn = amountIn,
        displayAmountOut = null,
        tokenIn = tokenIn,
        tokenOut = tokenOut,
        quoting = quoting,
        quotes = emptyList(),
        preferredProvider = null,
        quote = quote,
        error = error,
        availableBalance = availableBalance,
        displayBalance = displayBalance,
        networkFee = null,
        networkFeeLoading = false,
        networkFeeFiatAmount = null,
        feeToken = feeToken,
        feeCoinBalance = null,
        insufficientFeeBalance = insufficientFeeBalance,
        feeBalanceRequired = null,
        balanceHidden = balanceHidden,
        refundNotice = null,
        refundAddressError = false,
        priceImpact = null,
        priceImpactLevel = null,
        priceImpactCaution = null,
        fiatAmountIn = null,
        fiatAmountOut = null,
        currency = Currency("USD", "$", 2),
        fiatAmountInInputEnabled = false,
        fiatAmountOutInputEnabled = false,
        timeout = false,
        multiSwapRoute = null,
        direction = SwapAmountDirection.In,
        requestedAmountOut = null,
        amountInMax = null,
        amountOutAccuracy = SwapAmountAccuracy.Exact,
        quoteCautions = emptyList(),
        addressHint = addressHint,
        searchingOtherOptions = searchingOtherOptions,
        premiumHint = premiumHint,
        formatError = formatError,
        quoteMatchesInput = quoteMatchesInput,
        calculatingVisible = calculatingVisible,
        hasDisabledProviders = hasDisabledProviders,
        networkAvailable = networkAvailable,
        maxSpendAmount = maxSpendAmount,
    )
}

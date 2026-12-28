package cash.p.terminal.screenshots

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.core.HSCaution
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.wallet.testCoinAmountFormatter
import io.horizontalsystems.core.entities.CurrencyValue
import cash.p.terminal.modules.multiswap.MultiSwapRoute
import cash.p.terminal.modules.multiswap.NoEnabledSwapProvider
import cash.p.terminal.modules.multiswap.NoSupportedSwapProvider
import cash.p.terminal.modules.multiswap.SwapAmountAccuracy
import cash.p.terminal.modules.multiswap.SwapAmountDirection
import cash.p.terminal.modules.multiswap.SwapAmountFormatError
import cash.p.terminal.modules.multiswap.SwapAmountOutOfRange
import cash.p.terminal.modules.multiswap.SwapConfirmBalanceParams
import cash.p.terminal.modules.multiswap.SwapConfirmNavigation
import cash.p.terminal.modules.multiswap.SwapConfirmScreenSnapshot
import cash.p.terminal.modules.multiswap.SwapConfirmUiState
import cash.p.terminal.modules.multiswap.SwapDepositTooSmall
import cash.p.terminal.modules.multiswap.SwapError
import cash.p.terminal.modules.multiswap.SwapInputMode
import cash.p.terminal.modules.multiswap.SwapInputSideState
import cash.p.terminal.modules.multiswap.SwapProviderQuote
import cash.p.terminal.modules.multiswap.SwapRouteNotFound
import cash.p.terminal.modules.multiswap.SwapScreenSnapshot
import cash.p.terminal.modules.multiswap.swapTotalDebit
import cash.p.terminal.modules.multiswap.SwapUiState
import cash.p.terminal.modules.multiswap.WalletSyncing
import cash.p.terminal.modules.multiswap.ISwapQuote
import cash.p.terminal.modules.multiswap.ZcashRefundNotice
import cash.p.terminal.modules.multiswap.PriceImpactLevel
import cash.p.terminal.modules.multiswap.action.ActionApprove
import cash.p.terminal.modules.multiswap.action.ISwapProviderAction
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.ProviderRiskType
import cash.p.terminal.modules.multiswap.settings.ISwapSetting
import cash.p.terminal.modules.multiswap.ui.DataField
import cash.p.terminal.modules.multiswap.ui.DataFieldRecipient
import cash.p.terminal.modules.multiswap.ui.DataFieldSlippage
import cash.p.terminal.entities.Address
import cash.p.terminal.modules.premium.PremiumAmountHintState
import cash.p.terminal.modules.send.SendModule
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.swap_help_text
import cash.p.terminal.resources.swap_help_title
import cash.p.terminal.resources.uniswap
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui_compose.components.InfoBottomSheet
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import com.github.takahirom.roborazzi.captureRoboImage
import cash.p.terminal.strings.helpers.AndroidLocalizedResources
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.LocalizedResources
import cash.p.terminal.strings.helpers.LibraryInitializer
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.MockKAnswerScope
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.UnknownHostException
import org.jetbrains.compose.resources.stringResource
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Local-only design check. Run with:
 * `./gradlew :app:recordRoborazziDebug -Pscreenshots --tests "*SwapRedesignScreenshotTest"`.
 * Every frame is captured light and dark; Russian locale; the narrow class renders at 320 dp, the other at 393 dp.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
abstract class SwapScreenshotFixture(private val fileSuffix: String) {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val numberFormatter = mockk<IAppNumberFormatter>()

    @Before
    fun setUp() {
        stopKoin()
        every { numberFormatter.formatFiatFull(any(), any()) } answers {
            val rounded = firstArg<BigDecimal>().setScale(2, RoundingMode.HALF_UP).stripTrailingZeros()
            "${secondArg<String>()}${rounded.toPlainString()}"
        }
        every { numberFormatter.format(any(), any(), any(), any(), any()) } answers {
            "${firstArg<Number>()}${lastArg<String>()}"
        }
        every { numberFormatter.formatCoinFull(any(), any(), any()) } answers { coinText() }
        every { numberFormatter.formatCoinNotRounded(any(), any(), any()) } answers { coinText() }
        Robolectric.setupContentProvider(LibraryInitializer::class.java)
        startKoin {
            modules(
                module {
                    single { numberFormatter }
                    single { testCoinAmountFormatter(numberFormatter) }
                    single<LocalizedResources> { AndroidLocalizedResources() }
                    single { mockk<IClipboardManager>(relaxed = true) }
                }
            )
        }
        // No real image loading: its background threads crash the native graphics runtime.
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(RuntimeEnvironment.getApplication())
                .components { add(Interceptor { chain -> ErrorResult(null, chain.request, IllegalStateException()) }) }
                .build()
        )
    }

    private fun MockKAnswerScope<String, String>.coinText(): String {
        val rounded = firstArg<BigDecimal>().setScale(minOf(thirdArg<Int>(), 8), RoundingMode.HALF_UP)
        return "${rounded.stripTrailingZeros().toPlainString()} ${secondArg<String?>().orEmpty()}".trim()
    }

    @After
    fun tearDown() {
        stopKoin()
        unmockkAll()
    }

    protected fun form(
        name: String,
        state: SwapUiState,
        timeRemainingProgress: Float? = null,
        scrollToEnd: Boolean = false,
    ) = capture(name, scrollToEnd) {
        SwapScreenSnapshot(state, HSNavigation(NavBackStack<HSPage>()), timeRemainingProgress)
    }

    protected class ReviewCase(
        val tokenIn: Token,
        val tokenOut: Token,
        val amountIn: String,
        val amountOut: String,
        val fiatIn: String,
        val fiatOut: String,
        val displayBalance: String,
        val feeCoinBalance: String?,
        val fee: SendModule.AmountData,
    )

    protected fun ethFee(amount: String, fiat: String) = SendModule.AmountData(
        SendModule.AmountInfo.CoinValueInfo(CoinValue(eth, BigDecimal(amount))),
        SendModule.AmountInfo.CurrencyValueInfo(CurrencyValue(usd, BigDecimal(fiat))),
    )

    protected fun review(
        name: String,
        case: ReviewCase,
        swapProvider: IMultiSwapProvider = provider,
        customize: (SwapConfirmUiState) -> SwapConfirmUiState = { it },
    ) {
        val state = customize(confirmState(case))
        val balance = SwapConfirmBalanceParams(
            provider = swapProvider,
            displayBalance = BigDecimal(case.displayBalance),
            balanceHidden = false,
            feeToken = eth,
            feeCoinBalance = case.feeCoinBalance?.let(::BigDecimal),
        )
        capture(name) {
            SwapConfirmScreenSnapshot(
                state,
                SwapConfirmNavigation(HSNavigation(NavBackStack<HSPage>()), HSPage::class),
                balance,
            )
        }
    }

    protected fun capture(
        name: String,
        scrollToEnd: Boolean = false,
        prepare: () -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        // Spinners animate forever: the clock is advanced by hand, otherwise waiting for idle never ends.
        composeRule.mainClock.autoAdvance = false
        var dark by mutableStateOf(false)
        composeRule.setContent { ComposeAppTheme(darkTheme = dark) { content() } }
        composeRule.mainClock.advanceTimeBy(FRAME_SETTLE_MS)
        prepare()
        listOf(false to "light", true to "dark").forEach { (isDark, theme) ->
            dark = isDark
            Snapshot.sendApplyNotifications()
            composeRule.mainClock.advanceTimeBy(FRAME_SETTLE_MS)
            record(name, theme)
            if (scrollToEnd) {
                scrollForm(down = true)
                record("${name}Scrolled", theme)
                scrollForm(down = false)
            }
        }
    }

    private fun record(name: String, theme: String) =
        composeRule.onAllNodes(isRoot()).onLast()
            .captureRoboImage("build/outputs/roborazzi/SwapRedesign_${name}${fileSuffix}_$theme.png")

    private fun scrollForm(down: Boolean) {
        composeRule.onAllNodes(hasScrollAction())[0].performTouchInput {
            if (down) swipeUp(durationMillis = 100) else swipeDown(durationMillis = 100)
        }
        composeRule.mainClock.advanceTimeBy(FRAME_SETTLE_MS)
    }

    protected fun side(
        text: String = "",
        mode: SwapInputMode = SwapInputMode.Token,
        coin: String = "",
        fiat: String = "",
        price: String? = null,
        formatError: Boolean = false,
        highlight: Boolean = false,
        pending: Boolean = false,
        fiatEditable: Boolean = true,
        unavailable: Boolean = false,
    ) = SwapInputSideState(
        coinText = if (mode == SwapInputMode.Token) text else coin,
        fiatText = if (mode == SwapInputMode.Fiat) text else fiat,
        source = mode.takeIf { it == SwapInputMode.Fiat },
        fiatEditable = fiatEditable,
        price = price?.let(::BigDecimal),
        formatError = formatError,
        highlight = highlight,
        pending = pending,
        unavailable = unavailable,
    )

    private val usd = Currency("USD", "$", 2)
    protected val eth = token("ethereum", "ETH", BlockchainType.Ethereum, 18, "Ethereum")
    protected val usdt = token(
        "tether", "USDT", BlockchainType.Ethereum, 6, "Ethereum",
        TokenType.Eip20("0xdac17f958d2ee523a2206206994597c13d831ec7"),
    )
    protected val btc = token(
        "bitcoin", "BTC", BlockchainType.Bitcoin, 8, "Bitcoin",
        TokenType.Derived(TokenType.Derivation.Bip84),
    )

    protected val provider = mockk<IMultiSwapProvider>(relaxed = true).also {
        every { it.title } returns "Uniswap"
        every { it.icon } returns Res.drawable.uniswap
        every { it.iconUrl } returns null
        every { it.riskType } returns ProviderRiskType.Auto
    }

    protected val base = SwapUiState(
        amountIn = BigDecimal.ONE,
        displayAmountOut = null,
        tokenIn = eth,
        tokenOut = usdt,
        quoting = false,
        quotes = emptyList(),
        preferredProvider = null,
        quote = null,
        error = null,
        availableBalance = BigDecimal("2.5"),
        displayBalance = BigDecimal("2.5"),
        networkFee = null,
        networkFeeLoading = false,
        networkFeeFiatAmount = null,
        feeToken = eth,
        feeCoinBalance = null,
        insufficientFeeBalance = false,
        feeBalanceRequired = null,
        balanceHidden = false,
        refundNotice = null,
        refundAddressError = false,
        priceImpact = null,
        priceImpactLevel = null,
        priceImpactCaution = null,
        fiatAmountIn = BigDecimal("3120"),
        fiatAmountOut = null,
        currency = usd,
        fiatAmountInInputEnabled = true,
        fiatAmountOutInputEnabled = true,
        timeout = false,
        multiSwapRoute = null,
        direction = SwapAmountDirection.In,
        requestedAmountOut = null,
        amountInMax = null,
        amountOutAccuracy = SwapAmountAccuracy.Exact,
        quoteCautions = emptyList(),
        maxSpendAmount = BigDecimal("2.4979"),
        topInput = side(),
        bottomInput = side(),
    )

    protected fun quoted(action: ISwapProviderAction? = null): SwapUiState {
        val quote = swapQuote(eth, usdt, BigDecimal.ONE, BigDecimal("3120.5"), action)
        return base.copy(
            quote = quote,
            quotes = listOf(quote),
            quoteMatchesInput = true,
            displayAmountOut = BigDecimal("3120.5"),
            fiatAmountOut = BigDecimal("3118"),
            networkFee = BigDecimal("0.0021"),
            networkFeeFiatAmount = BigDecimal("6.55"),
            priceImpact = BigDecimal("-0.12"),
            priceImpactLevel = PriceImpactLevel.Normal,
            topInput = side(text = "1", fiat = "3120", price = "3120"),
            bottomInput = side(text = "3 120.5", fiat = "3118", price = "1"),
        )
    }

    protected val usdtBase = base.copy(
        tokenIn = usdt,
        tokenOut = btc,
        amountIn = BigDecimal("120"),
        availableBalance = BigDecimal("242"),
        displayBalance = BigDecimal("242"),
        maxSpendAmount = BigDecimal("242"),
        feeCoinBalance = BigDecimal("1.52"),
        fiatAmountIn = BigDecimal("119.93"),
        topInput = side(text = "120", fiat = "119.93", price = "0.9994"),
    )

    protected fun quotedUsdt(action: ISwapProviderAction? = null): SwapUiState {
        val quote = swapQuote(usdt, btc, BigDecimal("120"), BigDecimal("0.00250217"), action)
        return usdtBase.copy(
            quote = quote,
            quotes = listOf(quote),
            quoteMatchesInput = true,
            displayAmountOut = BigDecimal("0.00250217"),
            fiatAmountOut = BigDecimal("119.45"),
            networkFee = BigDecimal("0.0004"),
            networkFeeFiatAmount = BigDecimal("0.59"),
            priceImpact = BigDecimal("-0.4"),
            priceImpactLevel = PriceImpactLevel.Normal,
            bottomInput = side(text = "0.00250217", fiat = "119.45", price = "47738"),
        )
    }

    protected fun route(): MultiSwapRoute {
        val leg1 = swapQuote(eth, usdt, BigDecimal.ONE, BigDecimal("3120.5"))
        val leg2 = swapQuote(usdt, btc, BigDecimal("3120.5"), BigDecimal("0.045"))
        return MultiSwapRoute(usdt, listOf(leg1), listOf(leg2), BigDecimal("0.01"), leg1, leg2)
    }

    private fun swapQuote(
        tokenIn: Token,
        tokenOut: Token,
        amountIn: BigDecimal,
        amountOut: BigDecimal,
        action: ISwapProviderAction? = null,
    ) = SwapProviderQuote(
        provider = provider,
        swapQuote = FakeQuote(tokenIn, tokenOut, amountIn, amountOut, action),
    )

    private fun confirmState(case: ReviewCase): SwapConfirmUiState {
        val amountIn = BigDecimal(case.amountIn)
        val amountOut = BigDecimal(case.amountOut)
        val fiatOut = BigDecimal(case.fiatOut)
        return SwapConfirmUiState(
            expiresIn = 25,
            expired = false,
            loading = false,
            tokenIn = case.tokenIn,
            tokenOut = case.tokenOut,
            amountIn = amountIn,
            amountInMax = null,
            amountOut = amountOut,
            amountOutMin = amountOut * BigDecimal("0.995"),
            fiatAmountIn = BigDecimal(case.fiatIn),
            fiatAmountOut = fiatOut,
            fiatAmountOutMin = fiatOut * BigDecimal("0.995"),
            currency = usd,
            networkFee = case.fee,
            cautions = emptyList(),
            feeCaution = null,
            validQuote = true,
            reapprovalRequired = false,
            priceImpact = BigDecimal("-0.12"),
            priceImpactLevel = PriceImpactLevel.Normal,
            quoteFields = emptyList(),
            transactionFields = emptyList(),
            criticalError = null,
            isAdvancedSettingsAvailable = false,
            mevProtectionAvailable = false,
            mevProtectionEnabled = false,
            totalDebit = swapTotalDebit(
                tokenIn = case.tokenIn,
                amountIn = amountIn,
                amountInMax = null,
                tokenInRate = BigDecimal(case.fiatIn).divide(amountIn, 8, RoundingMode.HALF_UP),
                networkFee = case.fee,
                totalNativeDebit = null,
            ),
        )
    }

    private fun token(
        uid: String,
        code: String,
        type: BlockchainType,
        decimals: Int,
        blockchainName: String,
        tokenType: TokenType = TokenType.Native,
    ) = Token(
        coin = Coin(uid = uid, name = code, code = code),
        blockchain = Blockchain(type, blockchainName, null),
        type = tokenType,
        decimals = decimals,
    )

    protected class FakeQuote(
        override val tokenIn: Token,
        override val tokenOut: Token,
        override val amountIn: BigDecimal,
        override val amountOut: BigDecimal,
        override val actionRequired: ISwapProviderAction?,
        override val fixedRate: Boolean = false,
    ) : ISwapQuote {
        override val priceImpact: BigDecimal? = BigDecimal("-0.12")
        override val fields: List<DataField> = emptyList()
        override val settings: List<ISwapSetting> = listOf(mockk(relaxed = true))
        override val cautions: List<HSCaution> = emptyList()
        override val estimationTime: Long? = 30
    }
}

abstract class BaseSwapRedesignScreenshotTest(fileSuffix: String) : SwapScreenshotFixture(fileSuffix) {
    @Test fun main_withQuote() = form("Main", quotedUsdt(), timeRemainingProgress = 0.6f)

    @Test fun main_fiatTyped() = form(
        "Main_FiatTyped",
        quotedUsdt().copy(
            topInput = side(text = "120", mode = SwapInputMode.Fiat, coin = "120.04", price = "0.9994"),
            bottomInput = side(text = "0.00250217", fiat = "119.45", price = "47738"),
        ),
        timeRemainingProgress = 0.6f,
    )

    @Test fun main_longAmounts() = form(
        "LongAmounts",
        quotedUsdt().copy(
            topInput = side(text = "1234567.123456", fiat = "1234567.12", price = "0.9994"),
            bottomInput = side(text = "0.00250217123456789", fiat = "123456789.12", price = "47738"),
        ),
    )

    @Test fun main_twoStepRoute() = form(
        "TwoStepRoute",
        quoted().copy(
            multiSwapRoute = route(),
            tokenOut = btc,
            displayAmountOut = BigDecimal("0.045"),
            fiatAmountOut = BigDecimal("3118"),
            bottomInput = side(text = "0.045"),
        ),
    )

    @Test fun state_noCoinSelected() = form(
        "StateNoCoinSelected",
        base.copy(
            tokenIn = null,
            tokenOut = null,
            amountIn = null,
            fiatAmountIn = null,
            availableBalance = null,
            displayBalance = null,
            feeToken = null,
        ),
    )

    @Test fun state_empty() = form("StateEmpty", base.copy(amountIn = null, fiatAmountIn = null))

    @Test fun state_calculating() = form(
        "StateCalculating",
        base.copy(
            quoting = true,
            calculatingVisible = true,
            topInput = side(text = "1"),
            bottomInput = side(pending = true),
        ),
    )

    @Test fun state_backgroundRefresh() = form(
        "StateBackgroundRefresh",
        quoted().copy(
            quoting = true,
            quoteMatchesInput = true,
            bottomInput = side(text = "3 120.5"),
        ),
    )

    @Test fun state_searchingAnotherRoute() = form(
        "StateSearchingAnotherRoute",
        base.copy(
            quoting = true,
            searchingOtherOptions = true,
            topInput = side(text = "1"),
            bottomInput = side(pending = true),
        ),
    )

    @Test fun state_formatError() = form(
        "StateFormatError",
        usdtBase.copy(
            amountIn = null,
            fiatAmountIn = null,
            formatError = SwapAmountFormatError(SwapAmountDirection.In, 6),
            topInput = side(text = "1.1234567", formatError = true, price = "1"),
            bottomInput = side(),
        ),
    )

    @Test fun state_zero() = form(
        "StateZero",
        base.copy(
            amountIn = BigDecimal.ZERO,
            fiatAmountIn = BigDecimal.ZERO,
            topInput = side(text = "0", highlight = true),
        ),
    )

    @Test fun state_insufficient() = form(
        "StateInsufficient",
        base.copy(
            error = SwapError.InsufficientBalanceFrom,
            availableBalance = BigDecimal("0.8"),
            displayBalance = BigDecimal("0.8"),
            maxSpendAmount = BigDecimal("0.7979"),
            networkFee = BigDecimal("0.0021"),
            networkFeeFiatAmount = BigDecimal("6.55"),
            topInput = side(text = "1", highlight = true),
            bottomInput = side(unavailable = true),
        ),
    )

    @Test fun state_insufficientHidden() = form(
        "StateInsufficientHidden",
        base.copy(
            error = SwapError.InsufficientBalanceFrom,
            availableBalance = BigDecimal("0.8"),
            displayBalance = BigDecimal("0.8"),
            balanceHidden = true,
            topInput = side(text = "1", highlight = true),
            bottomInput = side(unavailable = true),
        ),
    )

    @Test fun state_noCoinOnBalance() = form(
        "StateNoCoinOnBalance",
        base.copy(
            error = SwapError.InsufficientBalanceFrom,
            availableBalance = BigDecimal.ZERO,
            displayBalance = BigDecimal.ZERO,
            maxSpendAmount = BigDecimal.ZERO,
            topInput = side(text = "1", highlight = true),
            bottomInput = side(unavailable = true),
        ),
    )

    @Test fun state_belowMinimum() = form(
        "StateBelowMinimum",
        base.copy(
            error = SwapDepositTooSmall(BigDecimal("0.05")),
            amountIn = BigDecimal("0.01"),
            fiatAmountIn = BigDecimal("31.2"),
            topInput = side(text = "0.01", highlight = true),
            bottomInput = side(unavailable = true),
        ),
    )

    @Test fun state_aboveMaximum() = form(
        "StateAboveMaximum",
        base.copy(
            error = SwapAmountOutOfRange(BigDecimal("5")),
            amountIn = BigDecimal("10"),
            fiatAmountIn = BigDecimal("31200"),
            availableBalance = BigDecimal("20"),
            displayBalance = BigDecimal("20"),
            maxSpendAmount = BigDecimal("19.9979"),
            topInput = side(text = "10", highlight = true),
            bottomInput = side(unavailable = true),
        ),
    )

    @Test fun state_feeShort() = form(
        "StateFeeShort",
        quotedUsdt().copy(
            insufficientFeeBalance = true,
            feeBalanceRequired = BigDecimal("0.0004"),
            feeCoinBalance = BigDecimal.ZERO,
        ),
    )

    @Test fun state_providersDisabled() = form(
        "StateProvidersDisabled",
        base.copy(error = NoEnabledSwapProvider(), topInput = side(text = "1"), bottomInput = side(unavailable = true)),
    )

    @Test fun state_noNetwork() = form(
        "StateNoNetwork",
        base.copy(
            error = UnknownHostException(),
            networkAvailable = false,
            topInput = side(text = "1"),
            bottomInput = side(unavailable = true),
        ),
    )

    @Test fun state_walletSyncing() = form(
        "StateWalletSyncing",
        base.copy(error = WalletSyncing(), topInput = side(text = "1"), bottomInput = side(unavailable = true)),
    )

    @Test fun state_extraStepRequired() = form(
        "StateExtraStepRequired",
        quotedUsdt(action = ActionApprove(BigDecimal("120"), APPROVE_SPENDER, usdt, inProgress = false)),
    )

    @Test fun state_fiatInput() = form(
        "StateFiatInput",
        quoted().copy(
            topInput = side(text = "3 120", mode = SwapInputMode.Fiat, coin = "1", price = "3120"),
            bottomInput = side(text = "3 120.5", fiat = "3118", price = "1"),
        ),
    )

    @Test fun state_fiatInputReceive() = form(
        "StateFiatInputReceive",
        quoted().copy(
            direction = SwapAmountDirection.Out,
            requestedAmountOut = BigDecimal("3120.5"),
            topInput = side(text = "1", fiat = "3120", price = "3120"),
            bottomInput = side(text = "3 118", mode = SwapInputMode.Fiat, coin = "3120.5", price = "1"),
        ),
    )

    @Test fun state_premiumReserve() = form(
        "StatePremiumReserve",
        quoted().copy(
            premiumHint = PremiumAmountHintState(
                free = BigDecimal("0.9"),
                reserve = BigDecimal("0.1"),
                amountExceedsFree = true,
            ),
            topInput = side(text = "1", highlight = true),
        ),
    )

    @Test fun state_warnings() = form(
        "StateWarnings",
        quoted().copy(
            direction = SwapAmountDirection.Out,
            requestedAmountOut = BigDecimal("3120.5"),
            topInput = side(text = "1"),
            bottomInput = side(text = "3 120.5"),
            amountOutAccuracy = SwapAmountAccuracy.Estimated,
            tronAccountControlledByOthers = true,
            refundNotice = ZcashRefundNotice("t1Xq9m8Zk2VnN3pQ7yHcA4dE5fG6hJ7kL8M", "ChangeNOW", false),
            quoteCautions = listOf(
                HSCaution(
                    TranslatableString.PlainString("Price impact is high"),
                    HSCaution.Type.Warning,
                    TranslatableString.PlainString("You may lose part of the funds."),
                )
            ),
            priceImpact = BigDecimal("-6.5"),
            priceImpactLevel = PriceImpactLevel.Warning,
        ),
        scrollToEnd = true,
    )

    @Test fun state_pairNotSupported() = form(
        "StatePairNotSupported",
        base.copy(
            error = NoSupportedSwapProvider(),
            topInput = side(text = "1"),
            bottomInput = side(unavailable = true),
        ),
    )

    @Test fun state_noOffersRetryConfigure() = form(
        "StateNoOffersRetryConfigure",
        base.copy(
            error = SwapRouteNotFound(),
            hasDisabledProviders = true,
            topInput = side(text = "1"),
            bottomInput = side(unavailable = true),
        ),
    )

    private fun usdtReviewCase() = ReviewCase(
        usdt, btc, "120", "0.00250217", "119.93", "119.45", "242", "1.52", ethFee("0.0004", "0.59"),
    )

    @Test fun review_step1() = review(
        "ReviewStep1",
        ReviewCase(eth, usdt, "1", "3120.5", "3120", "3118", "2.5", null, ethFee("0.0021", "6.55")),
    )

    @Test fun review_step2() = review(
        "ReviewStep2",
        usdtReviewCase(),
    )

    @Test fun review_full() = review(
        "ReviewFull",
        usdtReviewCase(),
    ) {
        it.copy(
            mevProtectionAvailable = true,
            mevProtectionEnabled = true,
            isAdvancedSettingsAvailable = true,
            quoteFields = listOf(DataFieldSlippage(BigDecimal.ONE)),
            transactionFields = listOf(DataFieldRecipient(Address(RECIPIENT))),
        )
    }

    @Test fun help_sheet() = capture("HelpSheet") {
        InfoBottomSheet(
            title = stringResource(Res.string.swap_help_title),
            text = stringResource(Res.string.swap_help_text),
            onDismiss = {},
        )
    }
}

private const val FRAME_SETTLE_MS = 500L
private const val APPROVE_SPENDER = "0x7a250d5630B4cF539739dF2C5dAcb4c659F2488D"
private const val RECIPIENT = "bc1q9f7k2m4x8d5v3n6t0c8w2z4h7j9p5r3s6y8u2e"

@Config(qualifiers = "ru-w393dp-h1000dp-xxhdpi")
class SwapRedesignScreenshotTest : BaseSwapRedesignScreenshotTest("")

@Config(qualifiers = "ru-w320dp-h1000dp-xxhdpi")
class NarrowSwapRedesignScreenshotTest : BaseSwapRedesignScreenshotTest("_w320")

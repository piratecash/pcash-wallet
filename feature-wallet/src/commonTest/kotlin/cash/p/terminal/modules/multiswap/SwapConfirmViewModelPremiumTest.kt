package cash.p.terminal.modules.multiswap

import cash.p.terminal.entities.Address
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.OffChainSwapProvider
import cash.p.terminal.modules.multiswap.sendtransaction.ISendTransactionService
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.settings.SwapSettingRecipient
import cash.p.terminal.modules.premium.AcceptedPremiumLoss
import cash.p.terminal.modules.premium.PremiumLossOperation
import cash.p.terminal.modules.premium.PremiumLossSheetState
import cash.p.terminal.modules.premium.PremiumSpendGuard
import cash.p.terminal.modules.send.SendModule
import cash.p.terminal.premium.domain.PremiumReserveSettings
import cash.p.terminal.premium.domain.reserve.PremiumLossKind
import cash.p.terminal.premium.domain.reserve.PremiumReserveService
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module
import org.koin.mp.KoinPlatform.getKoin
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SwapConfirmViewModelPremiumTest : SwapConfirmViewModelTestBase() {

    private val pirate = Token(
        coin = Coin(uid = "piratecash", name = "PirateCash", code = "PIRATE"),
        blockchain = Blockchain(BlockchainType.BinanceSmartChain, "BSC", null),
        type = TokenType.Eip20(PremiumCoin.PIRATE.contract),
        decimals = 8,
    )
    private val cosa = Token(
        coin = Coin(uid = "cosanta", name = "Cosanta", code = "COSA"),
        blockchain = Blockchain(BlockchainType.BinanceSmartChain, "BSC", null),
        type = TokenType.Eip20(PremiumCoin.COSA.contract),
        decimals = 8,
    )
    private val recipientHex = "0x00000000000000000000000000000000000000bb"
    private val pirateQuote = mockk<ISwapQuote>(relaxed = true) {
        every { tokenIn } returns pirate
        every { tokenOut } returns token
        every { amountIn } returns BigDecimal(3_000)
        every { settings } returns emptyList()
    }
    private val quotedAmounts = ArrayDeque(listOf(BigDecimal(3_000), BigDecimal(2_500)))
    private val provider = mockk<IMultiSwapProvider>(relaxed = true) {
        every { id } returns "uniswap"
        every { mevProtectionAvailable } returns false
        coEvery { fetchFinalQuote(any(), any(), any(), any(), any(), any()) } answers {
            finalQuote(amountIn = quotedAmounts.removeFirst())
        }
    }
    private val guard = mockk<PremiumSpendGuard> {
        coEvery { swapLossSheet(any(), pirate, any(), any(), any(), any()) } answers {
            lossSheet(amount = thirdArg())
        }
    }
    private val service = sendTransactionServiceMock()

    @Before
    fun registerGuard() {
        loadKoinModules(module { single { guard } })
    }

    @Test
    fun premiumLossSheet_quoteRefreshed_checksRefreshedAmount() = runTest(dispatcher) {
        val viewModel = createConfirm()
        assertEquals(BigDecimal(3_000), viewModel.premiumLossSheet()?.amount)

        viewModel.refresh()
        runCurrent()

        assertEquals(BigDecimal(2_500), viewModel.premiumLossSheet()?.amount)
    }

    @Test
    fun premiumLossSheet_lossAcceptedOnForm_askedAgainOnlyAboveTheAcceptedAmount() = runTest(dispatcher) {
        // Final quotes come from quotedAmounts: 3 000, then 2 500.
        val above = createConfirm(acceptedPremiumLoss = accepted(BigDecimal(2_999))).premiumLossSheet()
        val within = createConfirm(acceptedPremiumLoss = accepted(BigDecimal(2_500))).premiumLossSheet()

        assertEquals(BigDecimal(3_000), above?.amount)
        assertNull(within)
    }

    @Test
    fun premiumLossSheet_acceptedKindCoinTokenOutOrRecipientMismatch_asksAgain() = runTest(dispatcher) {
        val quoteWithRecipient = mockk<ISwapQuote>(relaxed = true) {
            every { tokenIn } returns pirate
            every { tokenOut } returns cosa
            every { amountIn } returns BigDecimal(3_000)
            every { settings } returns listOf(SwapSettingRecipient(mapOf("recipient" to Address(recipientHex)), cosa))
        }
        val wrongKind = accepted(
            amount = BigDecimal(5_000),
            kind = PremiumLossKind.UNVERIFIED,
            tokenOutId = cosa.tokenQuery.id,
            recipient = recipientHex,
        )
        val wrongCoin = accepted(
            amount = BigDecimal(5_000),
            coin = PremiumCoin.COSA,
            tokenOutId = cosa.tokenQuery.id,
            recipient = recipientHex,
        )
        val wrongOut = accepted(
            amount = BigDecimal(5_000),
            tokenOutId = "other-token",
            recipient = recipientHex,
        )
        val wrongRecipient = accepted(
            amount = BigDecimal(5_000),
            tokenOutId = cosa.tokenQuery.id,
            recipient = "0x00000000000000000000000000000000000000cc",
        )
        val matchingIgnoreCase = accepted(
            amount = BigDecimal(5_000),
            tokenOutId = cosa.tokenQuery.id,
            recipient = recipientHex.uppercase(),
        )

        assertEquals(BigDecimal(3_000), createConfirm(wrongKind, quoteWithRecipient).premiumLossSheet()?.amount)
        quotedAmounts.addFirst(BigDecimal(3_000))
        assertEquals(BigDecimal(3_000), createConfirm(wrongCoin, quoteWithRecipient).premiumLossSheet()?.amount)
        quotedAmounts.addFirst(BigDecimal(3_000))
        assertEquals(BigDecimal(3_000), createConfirm(wrongOut, quoteWithRecipient).premiumLossSheet()?.amount)
        quotedAmounts.addFirst(BigDecimal(3_000))
        assertEquals(BigDecimal(3_000), createConfirm(wrongRecipient, quoteWithRecipient).premiumLossSheet()?.amount)
        quotedAmounts.addFirst(BigDecimal(3_000))
        assertNull(createConfirm(matchingIgnoreCase, quoteWithRecipient).premiumLossSheet())
    }

    @Test
    fun premiumLossSheet_completedUnverifiedOrUnknownPrice_retriesOnTap() = runTest(dispatcher) {
        coEvery { guard.swapLossSheet(any(), pirate, any(), any(), any(), any()) } returnsMany listOf(
            lossSheet(BigDecimal(3_000), kind = PremiumLossKind.UNVERIFIED),
            lossSheet(BigDecimal(3_000), kind = PremiumLossKind.LEGACY_GONE),
            lossSheet(BigDecimal(2_500), kind = PremiumLossKind.UNKNOWN_PRICE),
            null,
        )
        val viewModel = createConfirm()

        val afterUnverifiedRetry = viewModel.premiumLossSheet()
        assertEquals(PremiumLossKind.LEGACY_GONE, afterUnverifiedRetry?.kind)

        viewModel.refresh()
        runCurrent()
        assertNull(viewModel.premiumLossSheet())
        coVerify(exactly = 4) { guard.swapLossSheet(any(), pirate, any(), any(), any(), any()) }
    }

    @Test
    fun premiumLossSheet_completedValidOnChainCheck_doesNotRetryWithinLifetime() = runTest(dispatcher) {
        val viewModel = createConfirm()
        assertEquals(PremiumLossKind.PREMIUM_OFF, viewModel.premiumLossSheet()?.kind)
        advanceTimeBy(65_000)

        assertEquals(PremiumLossKind.PREMIUM_OFF, viewModel.premiumLossSheet()?.kind)
        coVerify(exactly = 1) { guard.swapLossSheet(any(), pirate, any(), any(), any(), any()) }
    }

    @Test
    fun premiumLossSheet_offChainCheckStaleOver60Seconds_retriesOnTap() = runTest(dispatcher) {
        val offChainProvider = mockk<OffChainSwapProvider>(relaxed = true) {
            every { id } returns "changenow"
            every { mevProtectionAvailable } returns false
            coEvery { fetchFinalQuote(any(), any(), any(), any(), any(), any()) } returns SwapFinalQuoteEvm(
                tokenIn = pirate,
                tokenOut = cosa,
                amountIn = BigDecimal(3_000),
                amountOut = BigDecimal(10),
                amountOutMin = BigDecimal(9),
                sendTransactionData = SendTransactionData.Unsupported,
                priceImpact = null,
                fields = emptyList(),
            )
        }
        val viewModel = createViewModel(
            provider = offChainProvider,
            transactionState = sendableState,
            serviceOverride = service as ISendTransactionService<*>,
            quote = pirateQuote,
        ).also { runCurrent() }

        advanceTimeBy(61_000)
        viewModel.premiumLossSheet()

        coVerify(exactly = 2) { guard.swapLossSheet(any(), pirate, BigDecimal(3_000), token, null, null) }
    }

    @Test
    fun premiumLossSheet_onChainFinalQuote_forwardsAmountInMaxAmountOutMinAndQuoteRecipient() = runTest(dispatcher) {
        val quoteWithRecipient = mockk<ISwapQuote>(relaxed = true) {
            every { tokenIn } returns pirate
            every { tokenOut } returns cosa
            every { amountIn } returns BigDecimal(3_000)
            every { settings } returns listOf(SwapSettingRecipient(mapOf("recipient" to Address(recipientHex)), cosa))
        }
        val onChainProvider = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "uniswap_v3"
            every { mevProtectionAvailable } returns true
            coEvery { fetchFinalQuote(any(), any(), any(), any(), any(), any()) } returns SwapFinalQuoteEvm(
                tokenIn = pirate,
                tokenOut = cosa,
                amountIn = BigDecimal(3_000),
                amountInMax = BigDecimal(3_150),
                amountOut = BigDecimal(12),
                amountOutMin = BigDecimal("11.4"),
                sendTransactionData = SendTransactionData.Unsupported,
                priceImpact = null,
                fields = emptyList(),
            )
        }
        val viewModel = createViewModel(
            provider = onChainProvider,
            transactionState = sendableState,
            serviceOverride = service as ISendTransactionService<*>,
            quote = quoteWithRecipient,
        ).also { runCurrent() }

        viewModel.premiumLossSheet()

        coVerify(exactly = 1) {
            guard.swapLossSheet(
                any(),
                pirate,
                BigDecimal(3_150),
                cosa,
                BigDecimal("11.4"),
                recipientHex,
            )
        }
    }

    @Test
    fun sendIfQuoteFresh_quoteExpiredDuringCheckOrSheet_doesNotSend() = runTest(dispatcher) {
        val viewModel = createConfirm()
        viewModel.premiumLossSheet()

        advanceTimeBy(11_000)
        runCurrent()
        viewModel.sendIfQuoteFresh()
        runCurrent()

        assertEquals(true, viewModel.uiState.expired)
        coVerify(exactly = 0) { service.send(any()) }
    }

    @Test
    fun sendIfQuoteFresh_quoteExpiredDuringInFlightRetry_doesNotSend() = runTest(dispatcher) {
        var calls = 0
        coEvery { guard.swapLossSheet(any(), pirate, any(), any(), any(), any()) } coAnswers {
            calls++
            if (calls == 1) {
                lossSheet(BigDecimal(3_000), kind = PremiumLossKind.UNVERIFIED)
            } else {
                delay(11_000)
                lossSheet(BigDecimal(3_000), kind = PremiumLossKind.LEGACY_GONE)
            }
        }
        val viewModel = createConfirm()

        val retried = viewModel.premiumLossSheet()
        runCurrent()
        viewModel.sendIfQuoteFresh()
        runCurrent()

        assertEquals(PremiumLossKind.LEGACY_GONE, retried?.kind)
        assertEquals(2, calls)
        assertTrue(viewModel.uiState.expired)
        coVerify(exactly = 0) { service.send(any()) }
    }

    @Test
    fun sendIfQuoteFresh_quoteFresh_sends() = runTest(dispatcher) {
        val viewModel = createConfirm()
        viewModel.premiumLossSheet()

        viewModel.sendIfQuoteFresh()
        runCurrent()

        coVerify(exactly = 1) { service.send(any()) }
    }

    @Test
    fun sendIfQuoteFresh_quoteReplacedWhileSheetOpen_doesNotSend() = runTest(dispatcher) {
        val viewModel = createConfirm()
        viewModel.premiumLossSheet()

        viewModel.refresh()
        runCurrent()
        transactionStates.emit(sendableState)
        runCurrent()
        viewModel.sendIfQuoteFresh()
        runCurrent()

        assertEquals(BigDecimal(2_500), viewModel.uiState.amountIn)
        assertTrue(viewModel.uiState.readyToSwap)
        coVerify(exactly = 0) { service.send(any()) }
    }

    @Test
    fun premiumLossSheet_checkOutlastsBudget_unverifiedSheetAndSendAnywaySends() = runTest(dispatcher) {
        val slowReserve = mockk<PremiumReserveService> {
            coEvery { check(any(), any(), any()) } coAnswers {
                delay(60_000)
                null
            }
        }
        val warningsOn = object : PremiumReserveSettings {
            override var reserveEnabled = true
            override var warnEnabled = true
        }
        loadKoinModules(module { single { PremiumSpendGuard(slowReserve, warningsOn) } })
        val viewModel = createConfirm()

        val sheet = viewModel.premiumLossSheet()
        viewModel.sendIfQuoteFresh()
        runCurrent()

        assertEquals(PremiumLossKind.UNVERIFIED, sheet?.kind)
        coVerify(exactly = 1) { service.send(any()) }
    }

    @Test
    fun otherPremiumBalanceHidden_readsOppositeCoinVisibility() = runTest(dispatcher) {
        val hiddenManager = getKoin().get<IBalanceHiddenManager>()
        every { hiddenManager.isWalletBalanceHidden(TokenQuery.CosantaBnb.id) } returns true
        every { hiddenManager.isWalletBalanceHidden(TokenQuery.PirateCashBnb.id) } returns false
        val viewModel = createConfirm()

        assertTrue(viewModel.otherPremiumBalanceHidden)
        assertFalse(viewModel.balanceHidden)
    }

    private val sendableState = sendTransactionServiceState.copy(
        networkFee = SendModule.AmountData(
            primary = SendModule.AmountInfo.CoinValueInfo(CoinValue(token, BigDecimal.ONE)),
            secondary = null,
        ),
    )

    private fun createConfirm(
        acceptedPremiumLoss: AcceptedPremiumLoss? = null,
        quote: ISwapQuote = pirateQuote,
    ) = createViewModel(
        provider = provider,
        acceptedPremiumLoss = acceptedPremiumLoss,
        transactionState = sendableState,
        serviceOverride = service as ISendTransactionService<*>,
        quote = quote,
    ).also { dispatcher.scheduler.runCurrent() }

    private fun accepted(
        amount: BigDecimal,
        kind: PremiumLossKind = PremiumLossKind.PREMIUM_OFF,
        coin: PremiumCoin = PremiumCoin.PIRATE,
        tokenOutId: String = token.tokenQuery.id,
        recipient: String? = null,
    ) = AcceptedPremiumLoss(kind = kind, coin = coin, amount = amount, tokenOutId = tokenOutId, recipient = recipient)

    private fun lossSheet(
        amount: BigDecimal,
        kind: PremiumLossKind = PremiumLossKind.PREMIUM_OFF,
    ) = PremiumLossSheetState(
        kind = kind,
        operation = PremiumLossOperation.SWAP,
        coin = PremiumCoin.PIRATE,
        amount = amount,
        free = BigDecimal.ZERO,
    )
}

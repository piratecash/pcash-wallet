package cash.p.terminal.modules.multiswap

import cash.p.terminal.entities.CoinValue
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.sendtransaction.ISendTransactionService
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
import cash.p.terminal.wallet.entities.TokenType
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
import java.math.BigDecimal
import kotlin.test.assertEquals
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
    private val pirateQuote = mockk<ISwapQuote>(relaxed = true) {
        every { tokenIn } returns pirate
        every { tokenOut } returns token
        every { amountIn } returns BigDecimal(3_000)
    }
    private val quotedAmounts = ArrayDeque(listOf(BigDecimal(3_000), BigDecimal(2_500)))
    private val provider = mockk<IMultiSwapProvider>(relaxed = true) {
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
        val above = createConfirm(acceptedPremiumLoss = BigDecimal(2_999)).premiumLossSheet()
        val within = createConfirm(acceptedPremiumLoss = BigDecimal(2_500)).premiumLossSheet()

        assertEquals(BigDecimal(3_000), above?.amount)
        assertNull(within)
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
            coEvery { check(any(), any()) } coAnswers {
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

    private val sendableState = sendTransactionServiceState.copy(
        networkFee = SendModule.AmountData(
            primary = SendModule.AmountInfo.CoinValueInfo(CoinValue(token, BigDecimal.ONE)),
            secondary = null,
        ),
    )

    private fun createConfirm(acceptedPremiumLoss: BigDecimal? = null) = createViewModel(
        provider = provider,
        acceptedPremiumLoss = acceptedPremiumLoss,
        transactionState = sendableState,
        serviceOverride = service as ISendTransactionService<*>,
        quote = pirateQuote,
    ).also { dispatcher.scheduler.runCurrent() }

    private fun lossSheet(amount: BigDecimal) = PremiumLossSheetState(
        kind = PremiumLossKind.PREMIUM_OFF,
        operation = PremiumLossOperation.SWAP,
        coin = PremiumCoin.PIRATE,
        amount = amount,
        free = BigDecimal.ZERO,
    )
}

package cash.p.terminal.modules.transactionInfo.resendbitcoin

import androidx.lifecycle.ViewModelStore
import cash.p.terminal.core.IFeeRateProvider
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.adapters.BitcoinBaseAdapter
import cash.p.terminal.core.providers.FeeRates
import cash.p.terminal.core.providers.FeeSpeed
import cash.p.terminal.core.providers.FeeSpeedRates
import cash.p.terminal.core.usecase.IsSwapPaymentUseCase
import cash.p.terminal.core.usecase.RecordBitcoinReplacementUseCase
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.ledger.bitcoin.LedgerTaprootSafety
import cash.p.terminal.ledger.domain.LedgerIdentityMismatchException
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.send.SendErrorFetchFeeRateFailed
import cash.p.terminal.modules.send.SendErrorLowFee
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.SendWarningRiskOfGettingStuck
import cash.p.terminal.modules.send.bitcoin.bitcoinWallet
import cash.p.terminal.modules.send.bitcoin.ledger
import cash.p.terminal.modules.send.register
import cash.p.terminal.modules.transactionInfo.options.SpeedUpCancelType
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.TransactionInfoOptions_Rbf_UnableToReplace
import cash.p.terminal.resources.ledger_identity_mismatch
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.testCoinAmountFormatter
import io.horizontalsystems.bitcoincore.models.FeeRate
import io.horizontalsystems.bitcoincore.rbf.ReplacementTransaction
import io.horizontalsystems.bitcoincore.rbf.ReplacementTransactionBuilder.BuildError
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.io.IOException
import java.math.BigDecimal
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ResendBitcoinViewModelTest {

    private val mainDispatcher = UnconfinedTestDispatcher()
    // Queues builds and sends so the state published before they finish can be observed.
    private val ioDispatcher = StandardTestDispatcher(mainDispatcher.scheduler)
    private val dispatcherProvider =
        TestDispatcherProvider(mainDispatcher, CoroutineScope(mainDispatcher), io = ioDispatcher)
    private val viewModelStore = ViewModelStore()
    private val wallet = WalletFactory.previewWallet()

    private val original = record(AMOUNT, CURRENT_FEE)

    /** What the wallet can add to the fee without touching the transfer. */
    private var payableFee = Long.MAX_VALUE
    private var reducible = false
    /** The first one built at each rate: the one on screen. */
    private val replacements = mutableMapOf<FeeRate, ReplacementTransaction>()

    private val adapter = mockk<BitcoinBaseAdapter>(relaxed = true) {
        every { wallet } returns this@ResendBitcoinViewModelTest.wallet
        every { minSpeedUpFeeRate(TX_HASH) } returns perVByte(5)
        every { speedUpTransaction(TX_HASH, any(), any()) } answers { buildReplacement(secondArg(), thirdArg()) }
        coEvery { send(any<ReplacementTransaction>()) } returns mockk(relaxed = true)
    }
    private val feeRateProvider = mockk<IFeeRateProvider> {
        every { feeRateChangeable } returns true
        coEvery { getFeeRates() } returns networkRates(slow = 4, standard = 12, fast = 24)
    }
    private val contactsRepository = mockk<ContactsRepository>(relaxed = true) {
        every { contactsFlow } returns MutableStateFlow(emptyList())
        every { getContactsFiltered(any(), any(), any()) } returns emptyList()
    }
    private val isSwapPayment = mockk<IsSwapPaymentUseCase> {
        coEvery { this@mockk.invoke(any()) } returns false
    }
    private val recordBitcoinReplacement = mockk<RecordBitcoinReplacementUseCase>(relaxed = true)
    private val numberFormatter = mockk<IAppNumberFormatter> {
        every { format(any(), any(), any()) } answers { firstArg<BigDecimal>().toPlainString() }
        every { formatCoinNotRounded(any(), any(), any()) } answers { firstArg<BigDecimal>().toPlainString() }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        startKoin {
            modules(module {
                single<DispatcherProvider> { dispatcherProvider }
                single<LedgerTaprootSafety> {
                    mockk {
                        every { requiredVersion(any(), any()) } returns flowOf("2.2.10")
                        every { minFixedVersion(any()) } returns "2.2.10"
                    }
                }
            })
        }
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        Dispatchers.resetMain()
        stopKoin()
        unmockkAll()
    }

    @Test
    fun init_slowBelowMinimum_offersItAtMinimumAndSelectsStandard() = runTest(mainDispatcher) {
        val state = loadedViewModel().uiState

        assertEquals(
            listOf(FeeSpeed.Slow to "5", FeeSpeed.Standard to "12", FeeSpeed.Fast to "24"),
            state.feeSpeed.options.map { it.speed to it.feeRate }
        )
        assertEquals(FeeSpeed.Standard, state.feeSpeed.selectedSpeed)
        assertEquals("0.00001692", state.feeSpeed.fee)
        assertEquals("+0.00001128", state.surcharge)
        assertTrue(state.canResend)
        assertNull(state.feeCaution)
    }

    @Test
    fun init_twoSpeedsLiftedToMinimum_offersTheFasterOfThem() = runTest(mainDispatcher) {
        every { adapter.minSpeedUpFeeRate(TX_HASH) } returns perVByte(15)

        val feeSpeed = loadedViewModel().uiState.feeSpeed

        assertEquals(
            listOf(FeeSpeed.Standard to "15", FeeSpeed.Fast to "24"),
            feeSpeed.options.map { it.speed to it.feeRate }
        )
        assertEquals(FeeSpeed.Standard, feeSpeed.selectedSpeed)
    }

    @Test
    fun init_everySpeedLiftedToMinimum_selectsFast() = runTest(mainDispatcher) {
        every { adapter.minSpeedUpFeeRate(TX_HASH) } returns perVByte(30)

        val feeSpeed = loadedViewModel().uiState.feeSpeed

        assertEquals(listOf(FeeSpeed.Fast to "30"), feeSpeed.options.map { it.speed to it.feeRate })
        assertEquals(FeeSpeed.Fast, feeSpeed.selectedSpeed)
    }

    @Test
    fun init_onlySlowPayable_selectsSlow() = runTest(mainDispatcher) {
        payableFee = feeAt(5)

        val state = loadedViewModel().uiState

        assertEquals(listOf(FeeSpeed.Slow), state.feeSpeed.options.map { it.speed })
        assertEquals(FeeSpeed.Slow, state.feeSpeed.selectedSpeed)
        assertTrue(state.canResend)
    }

    @Test
    fun init_onlyMinimumPayable_selectsItWithStuckWarning() = runTest(mainDispatcher) {
        coEvery { feeRateProvider.getFeeRates() } returns networkRates(slow = 10, standard = 12, fast = 24)
        payableFee = feeAt(5)

        val state = loadedViewModel().uiState

        assertNull(state.feeSpeed.selectedSpeed)
        assertEquals("5", state.feeSpeed.feeRate)
        assertEquals(SendWarningRiskOfGettingStuck, state.feeCaution)
        assertTrue(state.canResend)
    }

    @Test
    fun init_networkMinimumAboveReplacementMinimum_offersNothingBelowIt() = runTest(mainDispatcher) {
        coEvery { feeRateProvider.getFeeRates() } returns
            networkRates(slow = 10, standard = 12, fast = 24).copy(minimum = perVByte(9))
        payableFee = feeAt(9)

        val viewModel = loadedViewModel()

        assertEquals(perVByte(9), viewModel.uiState.feeRate)
        assertEquals(SendErrorLowFee, viewModel.feeRateCaution(perVByte(8)))
    }

    @Test
    fun init_singleRateNetwork_showsItWithoutChoice() = runTest(mainDispatcher) {
        useSingleRate(perVByte(8))

        val state = loadedViewModel().uiState

        assertEquals("8", state.feeSpeed.feeRate)
        assertFalse(state.feeSpeed.choiceEnabled)
        assertTrue(state.canResend)
    }

    @Test
    fun init_singleRateNotPayable_fallsBackToMinimum() = runTest(mainDispatcher) {
        useSingleRate(perVByte(8))
        payableFee = feeAt(5)

        val state = loadedViewModel().uiState

        assertEquals("5", state.feeSpeed.feeRate)
        assertEquals(SendWarningRiskOfGettingStuck, state.feeCaution)
        assertTrue(state.canResend)
    }

    @Test
    fun init_networkRatesFailOnce_loadsSpeedsOnRetry() = runTest(mainDispatcher) {
        coEvery { feeRateProvider.getFeeRates() } throws IOException() andThen
            networkRates(slow = 4, standard = 12, fast = 24)
        val viewModel = createViewModel()
        runCurrent()

        assertTrue(viewModel.uiState.feeSpeed.loading)
        assertFalse(viewModel.uiState.canResend)
        assertEquals(SendErrorFetchFeeRateFailed, viewModel.uiState.feeCaution)

        advanceTimeBy(10.seconds)

        assertFalse(viewModel.uiState.feeSpeed.loading)
        assertEquals(FeeSpeed.Standard, viewModel.uiState.feeSpeed.selectedSpeed)
        assertTrue(viewModel.uiState.canResend)
        assertNull(viewModel.uiState.feeCaution)
    }

    @Test
    fun setFeeRate_beforeNetworkRatesArrive_isKeptAndJudgedByLoadedMinimum() = runTest(mainDispatcher) {
        coEvery { feeRateProvider.getFeeRates() } throws IOException() andThen
            networkRates(slow = 10, standard = 12, fast = 24).copy(minimum = perVByte(9))
        val viewModel = createViewModel()
        runCurrent()

        viewModel.setFeeRate(perVByte(7))
        runCurrent()

        assertFalse(viewModel.uiState.feeSpeed.loading)
        assertTrue(viewModel.uiState.canResend)
        assertNull(viewModel.uiState.feeCaution)

        advanceTimeBy(10.seconds)

        assertEquals(perVByte(7), viewModel.uiState.feeRate)
        assertNull(viewModel.uiState.feeSpeed.selectedSpeed)
        assertEquals(FeeSpeed.entries.toSet(), viewModel.uiState.feeSpeed.options.map { it.speed }.toSet())
        assertEquals(SendErrorLowFee, viewModel.uiState.feeCaution)
        assertFalse(viewModel.uiState.canResend)

        viewModel.setFeeRate(perVByte(9))
        runCurrent()

        assertTrue(viewModel.uiState.canResend)
    }

    @Test
    fun onClickSend_minimumRoseWhileSpeedsAreBuilt_sendsNothing() = runTest(mainDispatcher) {
        coEvery { feeRateProvider.getFeeRates() } throws IOException() andThen
            networkRates(slow = 10, standard = 12, fast = 24).copy(minimum = perVByte(9))
        val viewModel = createViewModel()
        runCurrent()
        viewModel.setFeeRate(perVByte(7))
        runCurrent()
        val canResendMeanwhile = mutableListOf<Boolean>()
        every { adapter.speedUpTransaction(TX_HASH, perVByte(10), any()) } answers {
            canResendMeanwhile += viewModel.uiState.canResend
            viewModel.onClickSend()
            buildReplacement(secondArg(), thirdArg())
        }

        advanceTimeBy(10.seconds)
        advanceUntilIdle()

        assertEquals(listOf(false), canResendMeanwhile)
        coVerify(exactly = 0) { adapter.send(any<ReplacementTransaction>()) }
    }

    @Test
    fun init_recipientWithoutAddress_hidesIt() = runTest(mainDispatcher) {
        every { original.to } returns null

        assertNull(loadedViewModel().uiState.address)
    }

    @Test
    fun selectFeeSpeed_balanceShort_showsReductionOnlyForThatSpeed() = runTest(mainDispatcher) {
        payableFee = feeAt(12)
        reducible = true
        val viewModel = loadedViewModel()
        assertNull(viewModel.uiState.reducedAmount)

        viewModel.selectFeeSpeed(FeeSpeed.Fast)
        assertEquals(ReducedAmount("0.04998308", "0.05000000"), viewModel.uiState.reducedAmount)

        viewModel.selectFeeSpeed(FeeSpeed.Standard)
        assertNull(viewModel.uiState.reducedAmount)
    }

    @Test
    fun init_swapPaymentWithShortBalance_refusesInsteadOfReducing() = runTest(mainDispatcher) {
        coEvery { isSwapPayment(original) } returns true
        payableFee = CURRENT_FEE
        reducible = true

        val viewModel = loadedViewModel()
        viewModel.onClickSend()
        advanceUntilIdle()

        val state = viewModel.uiState
        assertEquals(
            Res.string.TransactionInfoOptions_Rbf_UnableToReplace,
            (state.feeCaution?.s as TranslatableString.ResString).id
        )
        assertNull(state.sendResult)
        coVerify(exactly = 0) { adapter.send(any<ReplacementTransaction>()) }
    }

    @Test
    fun setFeeRate_belowMinimum_isRefused() = runTest(mainDispatcher) {
        val viewModel = loadedViewModel()
        val tooLow = FeeRate(4_999)

        viewModel.setFeeRate(tooLow)
        advanceUntilIdle()

        assertEquals(SendErrorLowFee, viewModel.feeRateCaution(tooLow))
        assertEquals(FeeSpeed.Standard, viewModel.uiState.feeSpeed.selectedSpeed)
    }

    @Test
    fun setFeeRate_validRate_sendsReplacementAtIt() = runTest(mainDispatcher) {
        val viewModel = loadedViewModel()

        viewModel.setFeeRate(FeeRate(7_500))
        assertFalse(viewModel.uiState.canResend)
        assertEquals(FeeRate(7_500), viewModel.uiState.feeRate)
        advanceUntilIdle()
        assertNull(viewModel.uiState.feeSpeed.selectedSpeed)
        assertEquals("7.5", viewModel.uiState.feeSpeed.feeRate)
        viewModel.onClickSend()
        advanceUntilIdle()

        verifySentOnly(FeeRate(7_500))
    }

    @Test
    fun selectFeeSpeed_duringManualBuild_sendsSelectedSpeed() = runTest(mainDispatcher) {
        val viewModel = loadedViewModel()

        viewModel.setFeeRate(perVByte(7))
        viewModel.selectFeeSpeed(FeeSpeed.Fast)
        advanceUntilIdle()
        assertEquals("24", viewModel.uiState.feeSpeed.feeRate)
        viewModel.onClickSend()
        advanceUntilIdle()

        verifySentOnly(perVByte(24))
    }

    @Test
    fun selectFeeSpeed_duringFailingManualBuild_showsNoError() = runTest(mainDispatcher) {
        // Queued as on a device: an unconfined main thread drops the late error by itself.
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = loadedViewModel()
        every { adapter.speedUpTransaction(TX_HASH, perVByte(7), any()) } answers {
            viewModel.selectFeeSpeed(FeeSpeed.Fast)
            throw BuildError.UnableToReplace
        }

        viewModel.setFeeRate(perVByte(7))
        advanceUntilIdle()

        assertEquals("24", viewModel.uiState.feeSpeed.feeRate)
        assertNull(viewModel.uiState.feeCaution)
    }

    @Test
    fun toggleFeeSpeed_whileSending_keepsTheListClosed() = runTest(mainDispatcher) {
        val viewModel = loadedViewModel()
        viewModel.toggleFeeSpeed()

        viewModel.onClickSend()
        assertFalse(viewModel.uiState.feeSpeed.expanded)
        viewModel.toggleFeeSpeed()

        assertFalse(viewModel.uiState.feeSpeed.expanded)
    }

    @Test
    fun selectFeeSpeed_whileSending_keepsShownReplacement() = runTest(mainDispatcher) {
        val viewModel = loadedViewModel()

        viewModel.onClickSend()
        viewModel.selectFeeSpeed(FeeSpeed.Fast)
        advanceUntilIdle()

        assertEquals(FeeSpeed.Standard, viewModel.uiState.feeSpeed.selectedSpeed)
        verifySentOnly(perVByte(12))
    }

    @Test
    fun onClickSend_tappedTwiceWhileSending_sendsOnce() = runTest(mainDispatcher) {
        val viewModel = loadedViewModel()

        viewModel.onClickSend()
        assertEquals(SendResult.Sending, viewModel.uiState.sendResult)
        viewModel.onClickSend()
        advanceUntilIdle()

        verifySentOnly(perVByte(12))
        coVerify(exactly = 1) { recordBitcoinReplacement(wallet.account.id, any(), original, any()) }
    }

    @Test
    fun onClickSend_beforeQuotesAreReady_doesNothing() = runTest(mainDispatcher) {
        val viewModel = createViewModel()

        viewModel.onClickSend()

        assertNull(viewModel.uiState.sendResult)
        assertFalse(viewModel.uiState.canResend)
    }

    @Test
    fun onClickSend_ledgerTaprootWarningShown_sends() = runTest(mainDispatcher) {
        every { adapter.wallet } returns bitcoinWallet(ledger("NanoS"), TokenType.Derivation.Bip86)
        val viewModel = loadedViewModel()

        assertNotNull(viewModel.uiState.ledgerTaprootCaution)
        viewModel.onClickSend()
        advanceUntilIdle()

        verifySentOnly(perVByte(12))
    }

    @Test
    fun onClickSend_anotherLedgerConnected_showsLocalizedReason() = runTest(mainDispatcher) {
        mockkObject(Translator)
        every { Translator.getString(Res.string.ledger_identity_mismatch) } returns "localized"
        coEvery { adapter.send(any<ReplacementTransaction>()) } throws LedgerIdentityMismatchException()
        val viewModel = loadedViewModel()

        viewModel.onClickSend()
        advanceUntilIdle()

        val failed = viewModel.uiState.sendResult as SendResult.Failed
        assertEquals("localized", (failed.caution.s as TranslatableString.PlainString).text)
    }

    @Test
    fun setFeeRate_afterFailedSend_forgetsTheFailure() = runTest(mainDispatcher) {
        coEvery { adapter.send(any<ReplacementTransaction>()) } throws IOException()
        val viewModel = loadedViewModel()
        viewModel.onClickSend()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.sendResult is SendResult.Failed)

        viewModel.setFeeRate(perVByte(7))
        advanceUntilIdle()

        assertNull(viewModel.uiState.sendResult)
        assertTrue(viewModel.uiState.canResend)
    }

    private fun TestScope.loadedViewModel() = createViewModel().also { advanceUntilIdle() }

    private fun createViewModel(): ResendBitcoinViewModel = viewModelStore.register(
        ResendBitcoinViewModel(
            type = SpeedUpCancelType.SpeedUp,
            transactionRecord = original,
            service = ResendBitcoinService(
                transactionRecord = original,
                adapter = adapter,
                feeRateProvider = feeRateProvider,
                isSwapPayment = isSwapPayment,
                offlineOperationGate = mockk<OfflineOperationGate>(relaxed = true),
                recordBitcoinReplacement = recordBitcoinReplacement,
                dispatcherProvider = dispatcherProvider,
            ),
            contactsRepo = contactsRepository,
            amountFormatter = testCoinAmountFormatter(numberFormatter),
            numberFormatter = numberFormatter,
            xRateService = mockk<XRateService>(relaxed = true) {
                every { getRate(any()) } returns null
            },
        )
    )

    private fun useSingleRate(rate: FeeRate) {
        every { feeRateProvider.feeRateChangeable } returns false
        coEvery { feeRateProvider.getFeeRates() } returns FeeRates(rate)
    }

    private fun verifySentOnly(feeRate: FeeRate) {
        coVerify(exactly = 1) { adapter.send(any<ReplacementTransaction>()) }
        coVerify(exactly = 1) { adapter.send(replacements.getValue(feeRate)) }
    }

    private fun buildReplacement(
        feeRate: FeeRate,
        reduceRecipient: Boolean
    ): Pair<ReplacementTransaction, BitcoinTransactionRecord> {
        val fee = feeRate.fee(VSIZE)
        val shortfall = (fee - payableFee).coerceAtLeast(0)
        if (shortfall > 0 && !(reducible && reduceRecipient)) throw BuildError.UnableToReplace
        val replacement = mockk<ReplacementTransaction>(relaxed = true)
        replacements.putIfAbsent(feeRate, replacement)
        return replacement to record(AMOUNT - shortfall, fee)
    }

    private fun record(amount: Long, fee: Long) = mockk<BitcoinTransactionRecord>(relaxed = true) {
        every { transactionHash } returns TX_HASH
        every { to } returns listOf(RECIPIENT)
        every { mainValue } returns coinValue(-amount)
        every { this@mockk.fee } returns coinValue(fee)
        every { feeRate } returns null
        every { lockInfo } returns null
    }

    private fun coinValue(sats: Long) = TransactionValue.CoinValue(wallet.token, BigDecimal.valueOf(sats, 8))

    private companion object {
        const val TX_HASH = "tx-hash"
        const val RECIPIENT = "bc1qrecipient"
        const val VSIZE = 141L
        const val AMOUNT = 5_000_000L
        const val CURRENT_FEE = 564L

        fun perVByte(sat: Int) = FeeRate.perVByte(sat)

        fun feeAt(satPerVByte: Int) = perVByte(satPerVByte).fee(VSIZE)

        fun networkRates(slow: Int, standard: Int, fast: Int) = FeeRates(
            recommended = perVByte(standard),
            speeds = FeeSpeedRates(fast = perVByte(fast), standard = perVByte(standard), slow = perVByte(slow)),
        )
    }
}

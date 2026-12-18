package cash.p.terminal.modules.transactionInfo.resendbitcoin

import androidx.lifecycle.ViewModelStore
import cash.p.terminal.core.IFeeRateProvider
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.adapters.BitcoinBaseAdapter
import cash.p.terminal.core.providers.FeeRates
import cash.p.terminal.core.usecase.RecordBitcoinReplacementUseCase
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.ledger.bitcoin.LedgerTaprootSafety
import cash.p.terminal.ledger.domain.LedgerIdentityMismatchException
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.bitcoin.bitcoinWallet
import cash.p.terminal.modules.send.bitcoin.ledger
import cash.p.terminal.modules.send.register
import cash.p.terminal.modules.transactionInfo.options.SpeedUpCancelType
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ledger_identity_mismatch
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.bitcoincore.rbf.ReplacementTransaction
import io.horizontalsystems.bitcoincore.rbf.ReplacementTransactionInfo
import io.horizontalsystems.core.DispatcherProvider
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
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
class ResendBitcoinViewModelTest {

    private val mainDispatcher = UnconfinedTestDispatcher()
    // Queues the send so the state published before it starts can be observed.
    private val ioDispatcher = StandardTestDispatcher(mainDispatcher.scheduler)
    private val viewModelStore = ViewModelStore()
    private val wallet = WalletFactory.previewWallet()
    private val replacementTransaction = mockk<ReplacementTransaction>(relaxed = true)
    private val transactionRecord = mockk<BitcoinTransactionRecord>(relaxed = true) {
        every { transactionHash } returns TX_HASH
        every { to } returns listOf(RECIPIENT)
        every { mainValue } returns TransactionValue.CoinValue(wallet.token, BigDecimal.ONE)
        every { fee } returns TransactionValue.CoinValue(wallet.token, BigDecimal("0.0001"))
        every { lockInfo } returns null
    }
    private val adapter = mockk<BitcoinBaseAdapter>(relaxed = true) {
        every { wallet } returns this@ResendBitcoinViewModelTest.wallet
        every { speedUpTransaction(TX_HASH, any()) } returns (replacementTransaction to transactionRecord)
        coEvery { send(replacementTransaction) } returns mockk(relaxed = true)
    }
    private val feeRateProvider = mockk<IFeeRateProvider> {
        coEvery { getFeeRates() } returns FeeRates(recommended = 10)
    }
    private val contactsRepository = mockk<ContactsRepository>(relaxed = true) {
        every { contactsFlow } returns MutableStateFlow(emptyList())
        every { getContactsFiltered(any(), any(), any()) } returns emptyList()
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        startKoin {
            modules(module {
                single<DispatcherProvider> {
                    TestDispatcherProvider(mainDispatcher, CoroutineScope(mainDispatcher), io = ioDispatcher)
                }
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
    fun onClickSend_tappedTwiceWhileSending_sendsOnce() = runTest(mainDispatcher) {
        val viewModel = createViewModel(ReplacementTransactionInfo(replacementTxMinSize = 100, feeRange = 1L..10_000L))
        advanceUntilIdle()

        viewModel.onClickSend()
        assertEquals(SendResult.Sending, viewModel.uiState.sendResult)
        viewModel.onClickSend()
        advanceUntilIdle()

        coVerify(exactly = 1) { adapter.send(replacementTransaction) }
    }

    @Test
    fun onClickSend_afterQueuedFeeEdit_sendsRebuiltReplacement() = runTest(mainDispatcher) {
        val viewModel = createViewModel(ReplacementTransactionInfo(replacementTxMinSize = 100, feeRange = 1L..10_000L))
        advanceUntilIdle()
        val rebuilt = mockk<ReplacementTransaction>(relaxed = true)
        every { adapter.speedUpTransaction(TX_HASH, 2_000L) } returns (rebuilt to transactionRecord)
        coEvery { adapter.send(rebuilt) } returns mockk(relaxed = true)

        viewModel.setMinFee(2_000L)
        viewModel.onClickSend()
        advanceUntilIdle()

        coVerify(exactly = 1) { adapter.send(rebuilt) }
        coVerify(exactly = 0) { adapter.send(replacementTransaction) }
    }

    @Test
    fun onClickSend_noReplacement_leavesSendResultEmpty() = runTest(mainDispatcher) {
        val viewModel = createViewModel(replacementInfo = null)
        advanceUntilIdle()

        viewModel.onClickSend()
        advanceUntilIdle()

        assertNull(viewModel.uiState.sendResult)
        coVerify(exactly = 0) { adapter.send(any()) }
    }

    @Test
    fun onClickSend_ledgerTaprootWarningShown_sends() = runTest(mainDispatcher) {
        every { adapter.wallet } returns bitcoinWallet(ledger("NanoS"), TokenType.Derivation.Bip86)
        val viewModel = createViewModel(ReplacementTransactionInfo(replacementTxMinSize = 100, feeRange = 1L..10_000L))
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.ledgerTaprootCaution)
        viewModel.onClickSend()
        advanceUntilIdle()

        coVerify(exactly = 1) { adapter.send(replacementTransaction) }
    }

    @Test
    fun onClickSend_anotherLedgerConnected_showsLocalizedReason() = runTest(mainDispatcher) {
        mockkObject(Translator)
        every { Translator.getString(Res.string.ledger_identity_mismatch) } returns "localized"
        coEvery { adapter.send(replacementTransaction) } throws LedgerIdentityMismatchException()
        val viewModel = createViewModel(ReplacementTransactionInfo(replacementTxMinSize = 100, feeRange = 1L..10_000L))
        advanceUntilIdle()

        viewModel.onClickSend()
        advanceUntilIdle()

        val failed = viewModel.uiState.sendResult as SendResult.Failed
        assertEquals("localized", (failed.caution.s as TranslatableString.PlainString).text)
    }

    private fun createViewModel(replacementInfo: ReplacementTransactionInfo?): ResendBitcoinViewModel =
        viewModelStore.register(
            ResendBitcoinViewModel(
                type = SpeedUpCancelType.SpeedUp,
                transactionRecord = transactionRecord,
                replacementInfo = replacementInfo,
                adapter = adapter,
                feeRateProvider = feeRateProvider,
                xRateService = mockk<XRateService>(relaxed = true) {
                    every { getRate(any()) } returns null
                },
                contactsRepo = contactsRepository,
                offlineOperationGate = mockk<OfflineOperationGate>(relaxed = true),
                recordBitcoinReplacement = mockk<RecordBitcoinReplacementUseCase>(relaxed = true),
            )
        )

    private companion object {
        const val TX_HASH = "tx-hash"
        const val RECIPIENT = "bc1qrecipient"
    }
}

package cash.p.terminal.modules.multiswap.sendtransaction.services

import cash.p.terminal.core.ISendTonAdapter
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.TonFeeEstimate
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionServiceState
import cash.p.terminal.modules.multiswap.sendtransaction.getDepositLinkUid
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.send.ton.FeeStatus
import cash.p.terminal.modules.send.ton.SendTonFeeService
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.insufficient_balance_required_available
import cash.p.terminal.resources.not_enough_ton_for_fee
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.tonkit.models.SignedTonMessage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkAll
import io.mockk.verify
import io.tonapi.infrastructure.ClientException
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.KoinTestRule
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SendTransactionServiceTonTest : KoinTest {

    private val adapter = mockk<ISendTonAdapter>(relaxed = true)
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private val pendingRegistrar = mockk<PendingTransactionRegistrar>(relaxed = true)
    private val locallyCreatedTransactionRepository = mockk<LocallyCreatedTransactionRepository>(relaxed = true)
    private val walletUseCase = mockk<WalletUseCase>(relaxed = true)
    private val marketKit = mockk<MarketKitWrapper>(relaxed = true)
    private val currencyManager = mockk<CurrencyManager>(relaxed = true)

    private val blockchain = Blockchain(BlockchainType.Ton, "TON", null)
    private val tonToken = Token(
        coin = Coin(uid = "toncoin", name = "Toncoin", code = "TON"),
        blockchain = blockchain,
        type = TokenType.Native,
        decimals = 9,
    )
    private val jettonToken = Token(
        coin = Coin(uid = "jetton", name = "Jetton", code = "JET"),
        blockchain = blockchain,
        type = TokenType.Jetton("EQJetton"),
        decimals = 6,
    )
    private val estimate = TonFeeEstimate(fee = BigDecimal("0.01"), requiredTon = BigDecimal("0.075"))
    private val dispatcher = StandardTestDispatcher()

    @get:Rule
    val koinRule = KoinTestRule.create {
        modules(
            module {
                single<PendingTransactionRegistrar> { pendingRegistrar }
                single { locallyCreatedTransactionRepository }
                single<WalletUseCase> { walletUseCase }
                single<IAdapterManager> { adapterManager }
                single<MarketKitWrapper> { marketKit }
                single<IAppNumberFormatter> { mockk(relaxed = true) }
                single<CurrencyManager> { currencyManager }
                single<IAccountManager> { mockk(relaxed = true) }
                single<OfflineOperationGate> { mockk(relaxed = true) }
                single<DispatcherProvider> { TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)) }
            }
        )
    }

    @Before
    fun setUp() {
        val wallet = mockk<Wallet>(relaxed = true) {
            every { token } returns jettonToken
            every { coin } returns jettonToken.coin
        }
        every { adapter.maxSpendableBalance } returns BigDecimal("100")
        coEvery { adapter.sign(any(), any(), any(), any()) } returns SIGNED
        every { currencyManager.baseCurrency } returns Currency("USD", "$", 2)
        every { marketKit.token(any()) } returns tonToken
        every { marketKit.coinPrice(any(), any()) } returns null
        coEvery { walletUseCase.createWalletIfNotExists(any()) } returns wallet
        coEvery { adapterManager.awaitAdapterForWallet<ISendTonAdapter>(any(), any()) } returns adapter
        every { adapterManager.getAdjustedBalanceData(any()) } returns BalanceData(BigDecimal("100"))
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } returns "translated"
    }

    @After
    fun tearDown() {
        unmockkAll()
        stopKoin()
    }

    @Test
    fun feeState_jettonTonBalanceBelowRequiredTon_notSendableWithError() = runTest(dispatcher) {
        setTonBalance(BigDecimal("0.05"))
        coEvery { adapter.estimateFee(any(), any(), any()) } returns estimate
        val service = startService()

        service.setSendTransactionData(tonData(BigDecimal.ONE))
        val state = stateAfterEstimate(service)

        assertNotNull(state.networkFee)
        assertFalse(state.sendable)
        assertEquals(CautionViewItem.Type.Error, state.feeCaution?.type)
        verify {
            Translator.getString(
                Res.string.insufficient_balance_required_available,
                "TON",
                "0.075 TON",
                "0.05 TON",
            )
        }
    }

    @Test
    fun feeState_successThenNoEnoughBalance_staysNotSendable() = runTest(dispatcher) {
        setTonBalance(BigDecimal.ONE)
        coEvery { adapter.estimateFee(any(), any(), any()) } returns estimate
        val service = startService()
        service.setSendTransactionData(tonData(BigDecimal.ONE))
        assertTrue(stateAfterEstimate(service).sendable)

        coEvery { adapter.estimateFee(any(), any(), any()) } throws ClientException("Too Many Requests", 429)
        service.setSendTransactionData(tonData(BigDecimal.TEN))
        val state = stateAfterEstimate(service)
        // End the retry loop before asserting: runTest drains it even after a failed assertion, forever.
        coEvery { adapter.estimateFee(any(), any(), any()) } returns estimate

        assertNotNull(state.feeCaution)
        assertFalse(state.sendable)
        verify { Translator.getString(Res.string.not_enough_ton_for_fee, *anyVararg()) }
    }

    @Test
    fun feeState_jettonEstimated_totalNativeDebitIsRequiredTon() = runTest(dispatcher) {
        setTonBalance(BigDecimal.ONE)
        coEvery { adapter.estimateFee(any(), any(), any()) } returns estimate
        val service = startService()

        service.setSendTransactionData(tonData(BigDecimal.ONE))
        val state = stateAfterEstimate(service)

        assertNotNull(state.networkFee)
        val debit = assertNotNull(state.totalNativeDebit).primary.coinValue
        assertEquals("toncoin", debit.coin.uid)
        assertEquals(0, BigDecimal("0.075").compareTo(debit.value))
    }

    // The native estimate leaves the sent amount out, so the fee is not the whole native debit
    @Test
    fun feeState_nativeTonEstimated_noTotalNativeDebit() = runTest(dispatcher) {
        setTonBalance(BigDecimal.ONE)
        coEvery { adapter.estimateFee(any(), any(), any()) } returns
            TonFeeEstimate(fee = BigDecimal("0.01"), requiredTon = BigDecimal("0.01"))
        val service = startService(tonToken)

        service.setSendTransactionData(tonData(BigDecimal.ONE))
        val state = stateAfterEstimate(service)

        assertNotNull(state.networkFee)
        assertNull(state.totalNativeDebit)
    }

    @Test
    fun send_swapMemo_sendsExactPlainMemo() = runTest(dispatcher) {
        setTonBalance(BigDecimal.ONE)
        coEvery { adapter.estimateFee(any(), any(), any(), any()) } returns estimate
        val service = startService()
        service.setSendTransactionData(tonData(BigDecimal.ONE, SWAP_MEMO))
        assertTrue(stateAfterEstimate(service).sendable)

        service.send()

        coVerifyOrder {
            adapter.sign(BigDecimal.ONE, any(), SWAP_MEMO, null)
            pendingRegistrar.register(match { it.txHash == SIGNED.messageHash })
            adapter.send(SIGNED)
        }
        coVerify(exactly = 0) { adapter.recipientCommentKey(any()) }
    }

    @Test
    fun send_signed_resultCarriesMessageHashAsDepositLinkOnly() = runTest(dispatcher) {
        setTonBalance(BigDecimal.ONE)
        val service = SendTransactionServiceTon(jettonToken)
        service.setSendTransactionData(tonData(BigDecimal.ONE))

        val result = service.send()

        assertEquals(SIGNED.messageHash, result.getDepositLinkUid())
        assertNull(result.getCanonicalTxHash())
    }

    @Test
    fun send_signingFails_registersNothing() = runTest(dispatcher) {
        setTonBalance(BigDecimal.ONE)
        coEvery { adapter.sign(any(), any(), any(), any()) } throws IOException("cancelled on device")
        val service = SendTransactionServiceTon(jettonToken)
        service.setSendTransactionData(tonData(BigDecimal.ONE))

        assertFails { service.send() }

        coVerify(exactly = 0) { pendingRegistrar.register(any()) }
        coVerify(exactly = 0) { adapter.send(any()) }
    }

    @Test
    fun send_sendFails_dropsTheRow() = runTest(dispatcher) {
        setTonBalance(BigDecimal.ONE)
        coEvery { pendingRegistrar.register(any()) } returns "row"
        coEvery { adapter.send(any()) } throws IOException("rejected")
        val service = SendTransactionServiceTon(jettonToken)
        service.setSendTransactionData(tonData(BigDecimal.ONE))

        assertFails { service.send() }

        coVerify { pendingRegistrar.deleteFailed("row") }
    }

    @Test
    fun setSendTransactionData_collectorsNotRunYet_sendsToTheNewAddress() = runTest(dispatcher) {
        setTonBalance(BigDecimal.ONE)
        val service = SendTransactionServiceTon(jettonToken)

        service.setSendTransactionData(tonData(BigDecimal.ONE, SWAP_MEMO))
        service.send()

        coVerify { adapter.sign(BigDecimal.ONE, any(), SWAP_MEMO, null) }
    }

    @Test
    fun setSendTransactionData_nextOrder_isLoadingUntilItsOwnFeeArrives() = runTest(dispatcher) {
        setTonBalance(BigDecimal.ONE)
        val success = FeeStatus.Success(estimate.fee, estimate.requiredTon)
        val fee = MutableStateFlow(SendTonFeeService.State(success, inProgress = false))
        mockkConstructor(SendTonFeeService::class)
        every { anyConstructed<SendTonFeeService>().stateFlow } returns fee
        every { anyConstructed<SendTonFeeService>().setAmount(any()) } just runs
        every { anyConstructed<SendTonFeeService>().setMemo(any()) } just runs
        every { anyConstructed<SendTonFeeService>().setTonAddress(any()) } just runs
        val service = startService()
        service.setSendTransactionData(tonData(BigDecimal.ONE))
        runCurrent()
        assertTrue(service.stateFlow.value.sendable)
        assertFalse(service.stateFlow.value.loading)

        fee.value = SendTonFeeService.State(success, inProgress = true)
        runCurrent()
        assertTrue(service.stateFlow.value.loading)

        fee.value = SendTonFeeService.State(success, inProgress = false)
        runCurrent()
        assertFalse(service.stateFlow.value.loading)
        assertTrue(service.stateFlow.value.sendable)
    }

    @Test
    fun send_unknownFailure_newDataDropsTheOldError() = runTest(dispatcher) {
        setTonBalance(BigDecimal.ONE)
        coEvery { adapter.send(any()) } throws IOException("timeout")
        val service = SendTransactionServiceTon(jettonToken)
        service.setSendTransactionData(tonData(BigDecimal.ONE))
        assertFails { service.send() }
        assertEquals(CautionViewItem.Type.Error, service.stateFlow.value.cautions.single().type)

        service.setSendTransactionData(tonData(BigDecimal.ONE))

        assertTrue(service.stateFlow.value.cautions.isEmpty())
    }

    @Test
    fun send_unknownOutcome_keepsTheRowWithItsHashWithoutAnError() = runTest(dispatcher) {
        setTonBalance(BigDecimal.ONE)
        coEvery { pendingRegistrar.register(any()) } returns "pending-tx-id"
        coEvery { adapter.send(any()) } throws
            TransactionMaybeSentException(SIGNED.messageHash, nodeAnswer = null, cause = null)
        val service = SendTransactionServiceTon(jettonToken)
        service.setSendTransactionData(tonData(BigDecimal.ONE))

        assertFailsWith<TransactionMaybeSentException> { service.send() }

        coVerify { pendingRegistrar.updateTxId("pending-tx-id", SIGNED.messageHash) }
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
        coVerify { locallyCreatedTransactionRepository.markCreated(any<Wallet>(), SIGNED.messageHash) }
        assertTrue(service.stateFlow.value.cautions.isEmpty())
    }

    private fun setTonBalance(balance: BigDecimal) {
        every { adapterManager.getAdjustedBalanceDataForToken(tonToken) } returns BalanceData(balance)
    }

    private fun TestScope.startService(token: Token = jettonToken) =
        SendTransactionServiceTon(token).also { it.start(backgroundScope) }

    private fun tonData(amount: BigDecimal, memo: String? = null) = SendTransactionData.Ton(
        address = VALID_TON_ADDRESS,
        amount = amount,
        memo = memo,
    )

    private fun TestScope.stateAfterEstimate(service: SendTransactionServiceTon): SendTransactionServiceState {
        advanceTimeBy(ESTIMATE_PUBLISHED_MS + 1)
        return service.stateFlow.value
    }

    private companion object {
        const val VALID_TON_ADDRESS = "UQCYTBH7n8OnQ6BgOfdkNRWF7socLJb9U-JMRcoz3UpL_0V6"
        // The 1 s debounce plus the 0.5 s pause after which a failed estimate is published.
        const val ESTIMATE_PUBLISHED_MS = 1_500L
        const val SWAP_MEMO = "deposit-memo-42"
        val SIGNED = SignedTonMessage(boc = "boc", messageHash = "message-hash")
    }
}

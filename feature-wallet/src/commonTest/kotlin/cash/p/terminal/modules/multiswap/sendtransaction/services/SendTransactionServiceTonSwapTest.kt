package cash.p.terminal.modules.multiswap.sendtransaction.services

import cash.p.terminal.core.ISendTonAdapter
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.TonFeeEstimate
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.entities.PendingTransactionDraft
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.insufficient_balance_required_available
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IBalanceAdapter
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.models.CoinPrice
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.tonkit.Address
import io.horizontalsystems.tonkit.models.SignedTonMessage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import io.reactivex.subjects.BehaviorSubject
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.KoinTestRule
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SendTransactionServiceTonSwapTest : KoinTest {

    private lateinit var pendingRegistrar: PendingTransactionRegistrar
    private val locallyCreatedTransactionRepository = mockk<LocallyCreatedTransactionRepository>(relaxed = true)
    private lateinit var adapter: ISendTonAdapter
    private lateinit var walletUseCase: WalletUseCase
    private lateinit var adapterManager: IAdapterManager
    private lateinit var marketKit: MarketKitWrapper
    private lateinit var numberFormatter: IAppNumberFormatter
    private lateinit var currencyManager: CurrencyManager
    private lateinit var accountManager: IAccountManager

    private lateinit var testToken: Token
    private lateinit var testWallet: Wallet

    private val testBalance = BigDecimal("100")
    private var tonBalance: BigDecimal? = testBalance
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
                single<IAppNumberFormatter> { numberFormatter }
                single<CurrencyManager> { currencyManager }
                single<IAccountManager> { accountManager }
                single<OfflineOperationGate> { mockk(relaxed = true) }
                single<DispatcherProvider> { TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)) }
            }
        )
    }

    @Before
    fun setUp() {
        pendingRegistrar = mockk(relaxed = true)
        adapter = mockk(relaxed = true)
        walletUseCase = mockk(relaxed = true)
        adapterManager = mockk(relaxed = true)
        marketKit = mockk(relaxed = true)
        numberFormatter = mockk(relaxed = true)
        currencyManager = mockk(relaxed = true)
        accountManager = mockk(relaxed = true)

        setupTestData()
        setupMocks()
        setupAppMocks()
    }

    @After
    fun tearDown() {
        unmockkAll()
        stopKoin()
    }

    @Test
    fun sendTransaction_tonSwap_registersPendingDraftWithRouterAddress() = runTest {
        val draftSlot = slot<PendingTransactionDraft>()
        coEvery { pendingRegistrar.register(capture(draftSlot)) } returns "pending-tx-id"

        val service = SendTransactionServiceTonSwap(testToken)
        val data = tonSwapData()
        service.setSendTransactionData(data)

        service.send()

        val capturedDraft = draftSlot.captured
        assertEquals(data.routerAddress, capturedDraft.toAddress)
        assertEquals(BigDecimal("0.574700000"), capturedDraft.amount)
        assertEquals(testBalance, capturedDraft.sdkBalanceAtCreation)
        assertEquals("", capturedDraft.fromAddress)
        assertEquals(testWallet, capturedDraft.wallet)
        assertEquals(testToken, capturedDraft.token)
        assertNull(capturedDraft.fee)
        assertEquals(SIGNED.messageHash, capturedDraft.txHash)
        coVerifyOrder {
            adapter.signWithPayload(any(), data.destinationAddress.orEmpty(), data.payload)
            pendingRegistrar.register(any())
            adapter.send(SIGNED)
        }
        coVerify(exactly = 0) { pendingRegistrar.updateTxId(any(), any()) }
    }

    @Test
    fun sendTransaction_newQuoteWhileSigning_registersTheSignedSwap() = runTest {
        val draftSlot = slot<PendingTransactionDraft>()
        coEvery { pendingRegistrar.register(capture(draftSlot)) } returns "pending-tx-id"
        val service = SendTransactionServiceTonSwap(testToken)
        service.setSendTransactionData(tonSwapData())
        coEvery { adapter.signWithPayload(any(), any(), any()) } coAnswers {
            service.setSendTransactionData(tonSwapData().copy(offerUnits = BigInteger("900000000")))
            SIGNED
        }

        service.send()

        assertEquals(BigDecimal("0.574700000"), draftSlot.captured.amount)
    }

    @Test
    fun sendTransaction_signingFails_registersNothing() = runTest {
        coEvery { adapter.signWithPayload(any(), any(), any()) } throws IllegalStateException("cancelled on device")
        val service = SendTransactionServiceTonSwap(testToken)
        service.setSendTransactionData(tonSwapData())

        assertFails { service.send() }

        coVerify(exactly = 0) { pendingRegistrar.register(any()) }
        coVerify(exactly = 0) { adapter.send(any()) }
    }

    @Test
    fun sendTransaction_signingFailsAfterSentSwap_keepsTheEarlierRow() = runTest {
        coEvery { pendingRegistrar.register(any()) } returns "pending-tx-id"
        val service = SendTransactionServiceTonSwap(testToken)
        service.setSendTransactionData(tonSwapData())
        service.send()
        coEvery { adapter.signWithPayload(any(), any(), any()) } throws IllegalStateException("cancelled on device")

        assertFails { service.send() }

        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
    }

    @Test
    fun sendTransaction_sendFails_dropsTheRow() = runTest {
        coEvery { pendingRegistrar.register(any()) } returns "pending-tx-id"
        coEvery { adapter.send(any()) } throws IllegalStateException("rejected")
        val service = SendTransactionServiceTonSwap(testToken)
        service.setSendTransactionData(tonSwapData())

        assertFails { service.send() }

        coVerify { pendingRegistrar.deleteFailed("pending-tx-id") }
    }

    @Test
    fun setSendTransactionData_tonBalanceBelowRequiredTon_notSendableWithError() = runTest(dispatcher) {
        val service = createFundedService()
        tonBalance = BigDecimal("0.2787")

        service.setSendTransactionData(tonSwapData())

        val state = service.stateFlow.value
        assertFalse(state.sendable)
        assertEquals(CautionViewItem.Type.Error, state.feeCaution?.type)
        verify {
            Translator.getString(
                Res.string.insufficient_balance_required_available,
                "TON",
                "0.301 TON",
                "0.2787 TON",
            )
        }
    }

    @Test
    fun setSendTransactionData_estimateFails_notSendableWithError() = runTest(dispatcher) {
        val service = createFundedService()
        coEvery { adapter.estimateFeeWithPayload(any(), any(), any()) } throws IllegalStateException("emulation failed")

        service.setSendTransactionData(tonSwapData())

        val state = service.stateFlow.value
        assertFalse(state.sendable)
        assertEquals(CautionViewItem.Type.Error, state.feeCaution?.type)
    }

    @Test
    fun setSendTransactionData_tonBalanceUnknown_sendableWithWarning() = runTest(dispatcher) {
        val service = createFundedService()
        tonBalance = null
        every { adapterManager.getAdapterForToken<IBalanceAdapter>(any()) } returns null

        service.setSendTransactionData(tonSwapData())

        val state = service.stateFlow.value
        assertTrue(state.sendable)
        assertEquals(CautionViewItem.Type.Warning, state.feeCaution?.type)
    }

    @Test
    fun setSendTransactionData_estimatesWithSentAmountAndPayload() = runTest(dispatcher) {
        val service = createFundedService()
        val data = tonSwapData()

        coVerify {
            adapter.estimateFeeWithPayload(
                data.offerUnits + data.forwardGas + BigInteger("10000000"),
                data.destinationAddress.orEmpty(),
                data.payload,
            )
        }
        assertNull(service.stateFlow.value.feeCaution)
    }

    @Test
    fun createState_nativeTonEstimated_availableBalanceExcludesAttachedGasAndFee() = runTest {
        tonBalance = BigDecimal("2")
        // Offer 0.5747 + forward gas 0.24 + pTON transfer 0.01 + network fee 0.01.
        coEvery { adapter.estimateFeeWithPayload(any(), any(), any()) } returns
            TonFeeEstimate(fee = BigDecimal("0.01"), requiredTon = BigDecimal("0.8347"))
        val service = SendTransactionServiceTonSwap(testToken)

        service.setSendTransactionData(tonSwapData())

        assertEquals(0, BigDecimal("1.74").compareTo(service.stateFlow.value.availableBalance))
    }

    @Test
    fun createState_estimated_totalNativeDebitIsRequiredTon() = runTest {
        coEvery { adapter.estimateFeeWithPayload(any(), any(), any()) } returns
            TonFeeEstimate(fee = BigDecimal("0.01"), requiredTon = BigDecimal("0.8347"))
        val service = SendTransactionServiceTonSwap(testToken)

        service.setSendTransactionData(tonSwapData())

        val debit = assertNotNull(service.stateFlow.value.totalNativeDebit).primary.coinValue
        assertEquals("toncoin", debit.coin.uid)
        assertEquals(0, BigDecimal("0.8347").compareTo(debit.value))
    }

    @Test
    fun start_tonPriceChanges_republishesTotalNativeDebitFiat() = runTest(dispatcher) {
        var price = BigDecimal("2")
        val prices = BehaviorSubject.createDefault(coinPrice(price))
        every { marketKit.coinPrice("toncoin", "USD") } answers { coinPrice(price) }
        every { marketKit.coinPriceObservable(any(), "toncoin", "USD") } returns prices
        coEvery { adapter.estimateFeeWithPayload(any(), any(), any()) } returns
            TonFeeEstimate(fee = BigDecimal("0.01"), requiredTon = BigDecimal("0.8347"))
        // The amount and address collectors re-read the price when they run; let them finish first
        val service = createSendableService()

        price = BigDecimal("3")
        prices.onNext(coinPrice(price))
        runCurrent()

        val debitFiat = service.stateFlow.value.totalNativeDebit?.secondary?.value
        assertEquals(0, BigDecimal("2.5041").compareTo(assertNotNull(debitFiat)))
    }

    private fun coinPrice(value: BigDecimal) =
        CoinPrice("toncoin", "USD", value, null, null, null, null, null, null, timestamp = 0)

    @Test
    fun createState_reEstimateFails_dropsPreviousTotalNativeDebit() = runTest {
        val service = SendTransactionServiceTonSwap(testToken)
        service.setSendTransactionData(tonSwapData())
        coEvery { adapter.estimateFeeWithPayload(any(), any(), any()) } throws IllegalStateException("emulation failed")

        service.setSendTransactionData(tonSwapData())

        assertNull(service.stateFlow.value.totalNativeDebit)
    }

    @Test
    fun createState_beforeEstimate_keepsAdjustedAvailableBalance() = runTest {
        val service = SendTransactionServiceTonSwap(testToken)

        assertEquals(testBalance, service.stateFlow.value.availableBalance)
    }

    @Test
    fun createState_jettonInput_keepsAdjustedAvailableBalance() = runTest {
        tonBalance = BigDecimal("2")
        val jettonToken = testToken.copy(type = TokenType.Jetton(TON_ROUTER_RAW))
        every { testWallet.token } returns jettonToken
        val service = SendTransactionServiceTonSwap(jettonToken)

        service.setSendTransactionData(tonSwapData())

        assertEquals(testBalance, service.stateFlow.value.availableBalance)
    }

    @Test
    fun send_unknownOutcome_keepsTheRowWithItsHashWithoutAnError() = runTest {
        coEvery { pendingRegistrar.register(any()) } returns "pending-tx-id"
        coEvery { adapter.send(any()) } throws
            TransactionMaybeSentException(SIGNED.messageHash, nodeAnswer = null, cause = null)
        val service = SendTransactionServiceTonSwap(testToken)
        service.setSendTransactionData(tonSwapData())

        assertFailsWith<TransactionMaybeSentException> { service.send() }

        coVerify { pendingRegistrar.updateTxId("pending-tx-id", SIGNED.messageHash) }
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
        coVerify { locallyCreatedTransactionRepository.markCreated(testWallet, SIGNED.messageHash) }
        assertTrue(service.stateFlow.value.cautions.isEmpty())
    }

    // A sendable state first proves the amount and address collectors have run,
    // so a later "not sendable" can only come from the TON balance check.
    private suspend fun TestScope.createFundedService(): SendTransactionServiceTonSwap {
        tonBalance = BigDecimal("0.31")
        return createSendableService()
    }

    private suspend fun TestScope.createSendableService(): SendTransactionServiceTonSwap {
        val service = SendTransactionServiceTonSwap(testToken)
        service.start(backgroundScope)
        service.setSendTransactionData(tonSwapData())
        runCurrent()
        assertTrue(service.stateFlow.value.sendable)
        return service
    }

    private fun setupTestData() {
        val testCoin = Coin(uid = "toncoin", name = "The Open Network", code = "TON")
        testToken = Token(
            coin = testCoin,
            blockchain = Blockchain(
                type = BlockchainType.Ton,
                name = "The Open Network",
                eip3091url = null
            ),
            type = TokenType.Native,
            decimals = 9
        )

        testWallet = mockk(relaxed = true) {
            every { token } returns testToken
            every { coin } returns testCoin
        }
    }

    private fun setupMocks() {
        every { adapter.balanceData } returns BalanceData(testBalance)
        every { adapter.maxSpendableBalance } returns testBalance
        every { currencyManager.baseCurrency } returns Currency("USD", "$", 2)
        every { marketKit.token(any()) } returns testToken
        every { marketKit.coinPrice(any(), any()) } returns null

        coEvery { walletUseCase.createWalletIfNotExists(any()) } returns testWallet
        coEvery { adapterManager.awaitAdapterForWallet<ISendTonAdapter>(any(), any()) } returns adapter
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns adapter
        every { adapterManager.getAdjustedBalanceData(any()) } returns BalanceData(testBalance)
        every { adapterManager.getAdjustedBalanceDataForToken(any()) } answers { tonBalance?.let(::BalanceData) }
        coEvery { adapter.estimateFeeWithPayload(any(), any(), any()) } returns
            TonFeeEstimate(fee = BigDecimal("0.01"), requiredTon = BigDecimal("0.301"))
        coEvery { adapter.signWithPayload(any(), any(), any()) } returns SIGNED
    }

    private fun setupAppMocks() {
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } returns "translated"
    }

    private fun tonSwapData(): SendTransactionData.TonSwap {
        return SendTransactionData.TonSwap(
            forwardGas = BigInteger("240000000"),
            offerUnits = BigInteger("574700000"),
            routerAddress = TON_ROUTER_RAW,
            routerMasterAddress = TON_ROUTER_RAW,
            destinationAddress = Address.parse(TON_DESTINATION_RAW).toUserFriendly(bounceable = true),
            queryId = 123L,
            slippage = BigDecimal("0.005"),
            payload = "te6ccgEBAQEAAgAAAA==",
            gasBudget = null,
        )
    }

    private companion object {
        val SIGNED = SignedTonMessage(boc = "boc", messageHash = "message-hash")
        const val TON_ROUTER_RAW =
            "0:1111111111111111111111111111111111111111111111111111111111111111"
        const val TON_DESTINATION_RAW =
            "0:2222222222222222222222222222222222222222222222222222222222222222"
    }
}

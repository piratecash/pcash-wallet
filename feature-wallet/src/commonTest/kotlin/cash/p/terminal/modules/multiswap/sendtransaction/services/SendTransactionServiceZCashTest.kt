package cash.p.terminal.modules.multiswap.sendtransaction.services

import cash.p.terminal.core.ZcashMaxSendable
import cash.p.terminal.core.ISendZcashAdapter
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.ZcashFeeEstimate
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.hardware.HardwareSigningException
import cash.p.terminal.wallet.useCases.WalletUseCase
import cash.p.zcash.BroadcastResult
import cash.p.zcash.BroadcastStatus
import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Swap_ErrorInsufficientBalance
import cash.p.terminal.resources.zcash_sapling_paused_queued
import cash.p.terminal.strings.helpers.TranslatableString
import io.horizontalsystems.bitcoincore.storage.UtxoFilters
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlin.test.assertFails
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import org.jetbrains.compose.resources.StringResource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.KoinTestRule
import java.math.BigDecimal

class SendTransactionServiceZCashTest : KoinTest {

    private lateinit var pendingRegistrar: PendingTransactionRegistrar
    private lateinit var adapter: ISendZcashAdapter
    private lateinit var walletUseCase: WalletUseCase
    private lateinit var adapterManager: IAdapterManager
    private lateinit var marketKit: MarketKitWrapper
    private lateinit var numberFormatter: IAppNumberFormatter
    private lateinit var currencyManager: CurrencyManager

    private val dispatcher = UnconfinedTestDispatcher()

    private lateinit var testToken: Token
    private lateinit var testWallet: Wallet

    @get:Rule
    val koinRule = KoinTestRule.create {
        modules(
            module {
                single<PendingTransactionRegistrar> { pendingRegistrar }
                single<WalletUseCase> { walletUseCase }
                single<IAdapterManager> { adapterManager }
                single<MarketKitWrapper> { marketKit }
                single<IAppNumberFormatter> { numberFormatter }
                single<CurrencyManager> { currencyManager }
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

        val testCoin = Coin(uid = "zcash", name = "Zcash", code = "ZEC")
        testToken = Token(
            coin = testCoin,
            blockchain = Blockchain(type = BlockchainType.Zcash, name = "Zcash", eip3091url = null),
            type = TokenType.Native,
            decimals = 8
        )
        testWallet = mockk(relaxed = true) {
            every { token } returns testToken
            every { coin } returns testCoin
        }

        every { adapter.maxSpendableBalance } returns BigDecimal("100")
        every { adapter.fee } returns MutableStateFlow(BigDecimal.ZERO)
        every { adapter.balanceUpdatedFlow } returns emptyFlow()
        every { adapter.saplingPoolClosedFlow } returns MutableStateFlow(false)
        coEvery { adapter.estimateFee(any(), any(), any()) } returns ZcashFeeEstimate.Unavailable
        coEvery { adapter.maxSendable(any(), any(), any(), any()) } returns null

        coEvery { walletUseCase.createWalletIfNotExists(any()) } returns testWallet
        coEvery { adapterManager.awaitAdapterForWallet<ISendZcashAdapter>(any(), any()) } returns adapter

        every { currencyManager.baseCurrency } returns Currency("USD", "$", 2)
        every { marketKit.coinPrice(any(), any()) } returns null

    }

    @After
    fun tearDown() {
        unmockkAll()
        stopKoin()
    }

    @Test
    fun sendable_addressInvalidAndAmountValid_isFalse() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } throws IllegalArgumentException("bad address")

        val service = startedService(address = "invalid")

        assertFalse(service.stateFlow.value.sendable)
    }

    @Test
    fun sendable_addressAndAmountBothValid_isTrue() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent

        val service = startedService(address = "t1valid")

        assertTrue(service.stateFlow.value.sendable)
    }

    @Test
    fun cautions_addressInvalid_surfacesTheAddressError() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } throws IllegalArgumentException("bad address")

        val service = startedService(address = "invalid")

        assertEquals("bad address", service.stateFlow.value.cautions.single().title)
    }

    @Test
    fun sendable_recipientPayableOnlyInPublic_isFalseWithTheSaplingClosedError() = runTest(dispatcher) {
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } answers { firstArg<StringResource>().key }
        every { adapter.paysPublicly(any()) } returns true
        coEvery { adapter.validate(any(), allowPublicOutput = true) } returns ZcashAdapter.ZCashAddressType.Unified
        coEvery { adapter.validate(any(), allowPublicOutput = false) } throws
            ZcashAdapter.ZcashError.SaplingPoolClosed

        val service = startedService(address = "u1saplingAndTransparent")

        assertFalse(service.stateFlow.value.sendable)
        assertEquals("send_zcash_sapling_pool_closed", service.stateFlow.value.cautions.single().title)
    }

    @Test
    fun cautions_addressValid_areEmpty() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent

        val service = startedService(address = "t1valid")

        assertTrue(service.stateFlow.value.cautions.isEmpty())
    }

    @Test
    fun networkFee_amountAndAddressKnown_isTheEstimateForThem() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent
        coEvery { adapter.estimateFee(BigDecimal("1"), "t1valid", "") } returns ZcashFeeEstimate.Planned(ESTIMATED_FEE)

        val service = startedService(address = "t1valid")

        assertEquals(ESTIMATED_FEE, service.stateFlow.value.networkFee?.primary?.coinValue?.value)
    }

    @Test
    fun availableBalance_addressKnown_isTheMaximumForIt() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent
        coEvery { adapter.maxSendable("t1valid", "") } returns
            ZcashMaxSendable(BigDecimal("150"), limitedBySize = false)

        val service = startedService(address = "t1valid")

        assertEquals(BigDecimal("150"), service.stateFlow.value.availableBalance)
    }

    @Test
    fun sendable_estimateInFlight_isFalseUntilItArrives() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent
        val estimate = CompletableDeferred<ZcashFeeEstimate>()
        coEvery { adapter.estimateFee(any(), any(), any()) } coAnswers { estimate.await() }

        val service = startedService(address = "t1valid")
        assertFalse(service.stateFlow.value.sendable)

        estimate.complete(ZcashFeeEstimate.Planned(ESTIMATED_FEE))
        settle()

        assertTrue(service.stateFlow.value.sendable)
    }

    @Test
    fun sendable_noFeasiblePlanForTheAmount_isFalseWithTheInsufficientBalanceError() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent
        coEvery { adapter.estimateFee(any(), any(), any()) } returns ZcashFeeEstimate.InsufficientBalance

        val service = startedService(address = "t1valid")

        assertFalse(service.stateFlow.value.sendable)
        val caution = service.stateFlow.value.cautions.single()
        assertEquals(CautionViewItem.Type.Error, caution.type)
        assertEquals(TranslatableString.ResString(Res.string.Swap_ErrorInsufficientBalance).toString(), caution.title)
    }

    @Test
    fun sendable_paymentRefused_isFalseWithTheRefusalReason() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent
        coEvery { adapter.estimateFee(any(), any(), any()) } returns
            ZcashFeeEstimate.Refused(IllegalStateException("too large for the device"))

        val service = startedService(address = "t1valid")

        assertFalse(service.stateFlow.value.sendable)
        val caution = service.stateFlow.value.cautions.single()
        assertEquals(CautionViewItem.Type.Error, caution.type)
        assertEquals("too large for the device", caution.title)
    }

    @Test
    fun sendable_otherPlanningFailure_staysOpenWithoutACaution() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent

        val service = startedService(address = "t1valid")

        assertTrue(service.stateFlow.value.sendable)
        assertTrue(service.stateFlow.value.cautions.isEmpty())
    }

    @Test
    fun send_unknownFailure_newDataDropsTheOldError() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent
        coEvery { adapter.send(any(), any(), any()) } throws IOException("timeout")
        val service = startedService(address = "t1valid")
        assertFails { service.send() }
        assertEquals(CautionViewItem.Type.Error, service.stateFlow.value.cautions.single().type)

        service.setSendTransactionData(sendData(amount = BigDecimal("1"), address = "t1valid"))
        settle()

        assertTrue(service.stateFlow.value.cautions.isEmpty())
        assertTrue(service.stateFlow.value.sendable)
    }

    @Test
    fun setSendTransactionData_nextOrderAfterFailure_isBlockedUntilItsAddressIsInstalled() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent
        coEvery { adapter.send(any(), any(), any()) } throws IOException("timeout")
        val service = startedService(address = "t1valid")
        assertFails { service.send() }
        val nextAddressType = CompletableDeferred<ZcashAdapter.ZCashAddressType>()
        coEvery { adapter.validate("t1next") } coAnswers { nextAddressType.await() }

        backgroundScope.launch {
            service.setSendTransactionData(sendData(amount = BigDecimal("1"), address = "t1next"))
        }
        settle()
        assertEquals(CautionViewItem.Type.Error, service.stateFlow.value.cautions.single().type)

        nextAddressType.complete(ZcashAdapter.ZCashAddressType.Transparent)
        settle()
        assertTrue(service.stateFlow.value.cautions.isEmpty())
        assertFails { service.send() }
        coVerify(exactly = 1) { adapter.send(any(), "t1next", any()) }
    }

    @Test
    fun setSendTransactionData_addressBeingChecked_isNotSendableWithThePreviousOne() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent
        val service = startedService(address = "t1valid")
        assertTrue(service.stateFlow.value.sendable)
        val nextAddressType = CompletableDeferred<ZcashAdapter.ZCashAddressType>()
        coEvery { adapter.validate("t1next") } coAnswers { nextAddressType.await() }

        val installing = backgroundScope.launch {
            service.setSendTransactionData(sendData(amount = BigDecimal("2"), address = "t1next"))
        }
        settle()
        assertTrue(installing.isActive)
        assertFalse(service.stateFlow.value.sendable)

        nextAddressType.complete(ZcashAdapter.ZCashAddressType.Transparent)
        settle()
        assertTrue(installing.isCompleted)
        assertTrue(service.stateFlow.value.sendable)
    }

    @Test
    fun setSendTransactionData_previousDataStillBeingInstalled_isNotSendableUntilItsOwnAddressIsChecked() =
        runTest(dispatcher) {
            val checks = listOf("t1first", "t1next").associateWith {
                CompletableDeferred<ZcashAdapter.ZCashAddressType>()
            }
            coEvery { adapter.validate(any()) } coAnswers { checks.getValue(firstArg()).await() }
            val service = createService().apply { start(backgroundScope) }
            val abandoned = backgroundScope.launch {
                service.setSendTransactionData(sendData(amount = BigDecimal("1"), address = "t1first"))
            }
            settle()
            abandoned.cancel()
            backgroundScope.launch {
                service.setSendTransactionData(sendData(amount = BigDecimal("2"), address = "t1next"))
            }

            checks.getValue("t1first").complete(ZcashAdapter.ZCashAddressType.Transparent)
            settle()
            assertFalse(service.stateFlow.value.sendable)

            checks.getValue("t1next").complete(ZcashAdapter.ZCashAddressType.Transparent)
            settle()
            assertTrue(service.stateFlow.value.sendable)
        }

    @Test
    fun send_vaultDeposit_carriesTheTextOutsideTheMemo() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent
        coEvery { adapter.estimateFee(any(), any(), any(), any(), any()) } returns
            ZcashFeeEstimate.Planned(ESTIMATED_FEE)
        val service = startedService(SendTransactionData.ZcashVault("t1vault", BigDecimal("1"), SWAP_TEXT))

        service.send()

        coVerify(exactly = 1) { adapter.estimateFee(BigDecimal("1"), "t1vault", "", opReturn = SWAP_TEXT) }
        coVerify(exactly = 1) { adapter.maxSendable("t1vault", "", opReturn = SWAP_TEXT) }
        coVerify(exactly = 1) { adapter.send(BigDecimal("1"), "t1vault", "", opReturn = SWAP_TEXT) }
    }

    @Test
    fun send_ordinaryDepositAfterAVaultOne_keepsItsMemoAndHasNoText() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent
        coEvery { adapter.estimateFee(any(), any(), any(), any(), any()) } returns
            ZcashFeeEstimate.Planned(ESTIMATED_FEE)
        val service = startedService(SendTransactionData.ZcashVault("t1vault", BigDecimal("1"), SWAP_TEXT))

        service.setSendTransactionData(sendData(BigDecimal("1"), "u1deposit").copy(memo = "order"))
        settle()
        service.send()

        coVerify(exactly = 1) { adapter.send(BigDecimal("1"), "u1deposit", "order", opReturn = null) }
    }

    @Test
    fun send_newQuoteInstalledWhileTheDraftIsSaved_paysTheConfirmedOne() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent
        coEvery { adapter.estimateFee(any(), any(), any(), any(), any()) } returns
            ZcashFeeEstimate.Planned(ESTIMATED_FEE)
        val draftSaved = CompletableDeferred<String>()
        coEvery { pendingRegistrar.register(any()) } coAnswers { draftSaved.await() }
        val service = startedService(SendTransactionData.ZcashVault("t1vault", BigDecimal("1"), SWAP_TEXT))

        val sending = launch { service.send() }
        service.setSendTransactionData(SendTransactionData.ZcashVault("t1next", BigDecimal("2"), "=:r:other"))
        draftSaved.complete("draft")
        sending.join()

        coVerify(exactly = 1) { adapter.send(any(), any(), any(), any(), any()) }
        coVerify(exactly = 1) { adapter.send(BigDecimal("1"), "t1vault", "", opReturn = SWAP_TEXT) }
    }

    @Test
    fun send_nodePausesSapling_isQueuedWithTheReason() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent
        coEvery { adapter.send(any(), any(), any()) } returns BroadcastResult(
            errorCode = 0,
            message = "txid",
            status = BroadcastStatus.QUEUED,
            saplingFrozen = true,
        )

        val result = startedService(address = "t1valid").send()

        val queued = SendResult.SentButQueued("txid", Res.string.zcash_sapling_paused_queued)
        assertEquals(SendTransactionResult.ZCash(queued), result)
    }

    @Test
    fun send_failsBeforeTheBroadcast_staysSendable() = runTest(dispatcher) {
        coEvery { adapter.validate(any()) } returns ZcashAdapter.ZCashAddressType.Transparent
        coEvery { adapter.send(any(), any(), any()) } throws HardwareSigningException("card is lost")
        val service = startedService(address = "t1valid")

        assertFails { service.send() }

        assertTrue(service.stateFlow.value.cautions.isEmpty())
        assertTrue(service.stateFlow.value.sendable)
    }

    private fun createService() = SendTransactionServiceZCash(testToken)

    private fun sendData(amount: BigDecimal, address: String) = SendTransactionData.Btc(
        address = address,
        memo = "",
        amount = amount,
        recommendedGasRate = null,
        minimumSendAmount = null,
        changeToFirstInput = false,
        utxoFilters = UtxoFilters(),
        feesMap = emptyMap()
    )

    private suspend fun TestScope.startedService(address: String) =
        startedService(sendData(amount = BigDecimal("1"), address = address))

    private suspend fun TestScope.startedService(data: SendTransactionData) = createService().apply {
        start(backgroundScope)
        setSendTransactionData(data)
        settle()
    }

    /** The quote runs in backgroundScope, which advanceUntilIdle does not wait for. */
    private fun TestScope.settle() {
        advanceTimeBy(5_000)
        runCurrent()
    }

    private companion object {
        const val SWAP_TEXT = "=:r:thor1recipient:0/1/0"
        val ESTIMATED_FEE: BigDecimal = BigDecimal("0.00015")
    }
}

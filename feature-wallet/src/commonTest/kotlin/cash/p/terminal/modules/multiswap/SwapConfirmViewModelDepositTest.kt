package cash.p.terminal.modules.multiswap

import cash.p.terminal.core.EvmError
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.entities.PendingMultiSwap
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.OffChainSwapProvider
import cash.p.terminal.modules.multiswap.providers.buildSwapProviderTransaction
import cash.p.terminal.modules.multiswap.providers.nativeTestToken
import cash.p.terminal.modules.multiswap.sendtransaction.ISendTransactionService
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionSettings
import cash.p.terminal.modules.offline.OfflineOperationBlockedException
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.network.swaprepository.SwapProvider
import com.piratecash.monero.signer.HardwareWalletErrorCode
import com.piratecash.monero.signer.HardwareWalletOperationException
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SwapConfirmViewModelDepositTest : SwapConfirmViewModelTestBase() {

    private val sent = SendTransactionResult.Btc("uid", "hash")
    private val maybeSent = TransactionMaybeSentException("hash", nodeAnswer = null, cause = null)
    private val unknownFailure = IOException("timeout")
    private val deviceCancel = HardwareWalletOperationException(HardwareWalletErrorCode.Cancelled, "cancelled")
    private val savedOrders = mutableListOf<SwapProviderTransaction>()
    private val savedMultiSwaps = mutableListOf<PendingMultiSwap>()
    private var orders = 0
    private var quoteDeadline: Long? = null

    /** Each request creates the next order: "order-1", "order-2"... */
    private val provider = mockk<OffChainSwapProvider>(relaxed = true) {
        every { mevProtectionAvailable } returns false
        coEvery { fetchFinalQuote(any(), any(), any(), any(), any(), any()) } answers {
            quoteWith(buildSwapProviderTransaction(SwapProvider.CHANGENOW, "order-${++orders}"))
        }
    }

    @Before
    fun setUpStorages() {
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } returns "text"
        coEvery { swapProviderTransactionsStorage.saveAsync(capture(savedOrders)) } returns Unit
        coEvery { pendingMultiSwapStorage.insert(capture(savedMultiSwaps)) } returns Unit
    }

    @Test
    fun executeSwap_order_isRecordedAndWithdrawnBeforeTheSend() = runTest(dispatcher) {
        val service = sendServiceReturning { sent }

        pay(service)

        coVerifyOrder {
            provider.onDepositStarted(match { it.transactionId == "order-1" })
            swapProviderTransactionsStorage.saveAsync(match { it.transactionId == "order-1" })
            service.send(any())
            provider.onTransactionCompleted(match { it == savedOrders.single() }, sent)
        }
    }

    @Test
    fun executeSwap_unknownFailure_keepsTheRecordAndNeverPaysTheOrderAgain() = runTest(dispatcher) {
        val service = sendServiceReturning { throw unknownFailure }
        val viewModel = pay(service)

        assertTrue(viewModel.sendResult is SendResult.Failed)
        assertEquals(SwapQuoteStatus.Failed, viewModel.uiState.quoteStatus)
        viewModel.tapSwap()

        coVerify(exactly = 1) { service.send(any()) }
        coVerify(exactly = 0) { swapProviderTransactionsStorage.delete(any()) }
        assertEquals(1, orders)

        viewModel.refresh()
        transactionStates.emit(sendTransactionServiceState)
        runCurrent()

        assertEquals(2, orders)
        assertEquals(SwapQuoteStatus.Ready, viewModel.uiState.quoteStatus)
    }

    @Test
    fun executeSwap_failureBeforeBroadcast_deletesTheRecordAndPaysTheSameOrder() = runTest(dispatcher) {
        listOf(
            deviceCancel,
            OfflineOperationBlockedException("Bitcoin"),
            EvmError.InsufficientBalanceWithFee,
        ).forEach { error ->
            var attempts = 0
            val viewModel = pay(sendServiceReturning { if (++attempts == 1) throw error else sent })
            val record = savedOrders.last()

            coVerify(exactly = 1) { swapProviderTransactionsStorage.delete(record) }
            assertEquals(SwapQuoteStatus.Ready, viewModel.uiState.quoteStatus)
            viewModel.tapSwap()

            assertEquals(record.transactionId, savedOrders.last().transactionId)
            verify(exactly = 1) {
                provider.onTransactionCompleted(match { it.transactionId == record.transactionId }, sent)
            }
            viewModelStore.clear()
        }
        assertEquals(3, orders)
    }

    @Test
    fun executeSwap_maybeSent_recordsTheHashAndBlocksTheRepeat() = runTest(dispatcher) {
        val service = sendServiceReturning { throw maybeSent }
        val viewModel = pay(service)
        viewModel.tapSwap()

        assertEquals(SendResult.MaybeSent("hash"), viewModel.sendResult)
        coVerify(exactly = 1) { service.send(any()) }
        verify(exactly = 1) {
            provider.onTransactionCompleted(
                match { it.transactionId == "order-1" },
                SendTransactionResult.Unconfirmed(uid = "hash", depositLinkUid = "hash"),
            )
        }
        verify(exactly = 0) { poisonAddressManager.saveKnownAddress(any(), any(), any()) }
    }

    @Test
    fun executeSwap_maybeSentFromTon_messageHashIsOnlyTheDepositLink() = runTest(dispatcher) {
        every { swapQuote.tokenIn } returns nativeTestToken(BlockchainType.Ton, "TON")

        pay(sendServiceReturning { throw maybeSent })

        verify(exactly = 1) {
            provider.onTransactionCompleted(
                match { it.transactionId == "order-1" },
                SendTransactionResult.Unconfirmed(uid = null, depositLinkUid = "hash"),
            )
        }
    }

    @Test
    fun executeSwap_maybeSentAndNewData_keepsTheWarningAndBlocksTheRepeat() = runTest(dispatcher) {
        quoteDeadline = System.currentTimeMillis() + 1.minutes.inWholeMilliseconds
        val service = sendServiceReturning { throw maybeSent }
        val viewModel = pay(service)

        mapOf<String, suspend () -> Unit>(
            "nothing new" to {},
            "re-quote" to { viewModel.refresh() },
            "new service state" to {
                transactionStates.emit(sendTransactionServiceState.copy(availableBalance = BigDecimal.TEN))
            },
            "new settings" to { sendTransactionSettings.value = SendTransactionSettings.Ton("receive-address") },
            "expired quote" to { dispatcher.scheduler.advanceTimeBy(5.minutes) },
        ).forEach { (change, apply) ->
            apply()
            runCurrent()
            viewModel.tapSwap()

            val warnings = viewModel.uiState.cautions.map { it.type }
            assertEquals(change, listOf(CautionViewItem.Type.Warning), warnings)
            assertEquals(change, SwapQuoteStatus.Sending, viewModel.uiState.quoteStatus)
            coVerify(exactly = 1) { service.send(any()) }
        }
        assertEquals(1, orders)
    }

    @Test
    fun executeSwap_maybeSentAndRecordingFails_stillBlocksTheRepeat() = runTest(dispatcher) {
        val onChain = onChainProvider()
        every { swapProviderTransactionsStorage.save(any()) } throws IllegalStateException("disk")
        val service = sendServiceReturning { throw maybeSent }
        val viewModel = pay(service, onChain)
        viewModel.tapSwap()

        assertEquals(SendResult.MaybeSent("hash"), viewModel.sendResult)
        coVerify(exactly = 1) { service.send(any()) }
    }

    @Test
    fun executeSwap_recordNotSaved_doesNotSend() = runTest(dispatcher) {
        coEvery { swapProviderTransactionsStorage.saveAsync(any()) } throws IllegalStateException("disk")
        val service = sendServiceReturning { sent }

        val viewModel = pay(service)

        coVerify(exactly = 0) { service.send(any()) }
        assertTrue(viewModel.sendResult is SendResult.Failed)
        assertEquals(SwapQuoteStatus.Failed, viewModel.uiState.quoteStatus)
    }

    @Test
    fun executeSwap_completionFailsAfterTheSend_keepsTheRecordAndDoesNotPayAgain() = runTest(dispatcher) {
        every { provider.onTransactionCompleted(any(), any()) } throws IllegalStateException("disk")
        val service = sendServiceReturning { sent }
        val viewModel = pay(service)
        viewModel.tapSwap()

        assertEquals(SendResult.Sent(), viewModel.sendResult)
        coVerify(exactly = 1) { service.send(any()) }
        coVerify(exactly = 0) { swapProviderTransactionsStorage.delete(any()) }
    }

    @Test
    fun executeSwap_firstLegOnDexNotRecorded_staysSent() = runTest(dispatcher) {
        coEvery { pendingMultiSwapStorage.insert(any()) } throws IllegalStateException("disk")
        val service = sendServiceReturning { sent }
        val viewModel = pay(service, onChainProvider(transaction = null), leg1)
        viewModel.tapSwap()

        assertEquals(SendResult.Sent(), viewModel.sendResult)
        coVerify(exactly = 1) { service.send(any()) }
    }

    @Test
    fun executeSwap_screenClosedDuringTheSend_recordsTheDeposit() = runTest(dispatcher) {
        val sending = CompletableDeferred<SendTransactionResult>()
        pay(sendServiceReturning { sending.await() })

        viewModelStore.clear()
        sending.complete(sent)
        runCurrent()

        verify(exactly = 1) { provider.onTransactionCompleted(savedOrders.single(), sent) }
        coVerify(exactly = 0) { swapProviderTransactionsStorage.delete(any()) }
    }

    @Test
    fun shrinkAmountIn_afterUnknownFailure_waitsForRefresh() = runTest(dispatcher) {
        val viewModel = pay(sendServiceReturning { throw unknownFailure })

        transactionStates.emit(sendTransactionServiceState.copy(availableBalance = BigDecimal("0.4")))
        runCurrent()

        assertEquals(1, orders)
        assertEquals(BigDecimal.ONE, viewModel.uiState.amountIn)
    }

    @Test
    fun sendTransactionSettingsChanged_afterFailedSend_createsNoOrder() = runTest(dispatcher) {
        mapOf(
            deviceCancel to SwapQuoteStatus.Ready,
            unknownFailure to SwapQuoteStatus.Failed,
        ).forEach { (error, status) ->
            val ordersBefore = orders
            val viewModel = pay(sendServiceReturning { throw error })

            sendTransactionSettings.value = SendTransactionSettings.Ton("receive-address")
            runCurrent()

            assertEquals(ordersBefore + 1, orders)
            assertEquals(status, viewModel.uiState.quoteStatus)
            viewModelStore.clear()
        }
    }

    @Test
    fun executeSwap_onChainProvider_recordsOnlyAfterTheSend() = runTest(dispatcher) {
        val service = sendServiceReturning { sent }

        pay(service, onChainProvider())

        coVerifyOrder {
            service.send(any())
            swapProviderTransactionsStorage.save(match { it.outgoingRecordUid == "uid" && it.transactionId == "hash" })
        }
        assertTrue(savedOrders.isEmpty())
    }

    @Test
    fun executeSwap_firstLegWithOrder_isTrackedFromBeforeTheSend() = runTest(dispatcher) {
        val sending = CompletableDeferred<SendTransactionResult>()
        val viewModel = pay(sendServiceReturning { sending.await() }, legInfo = leg1)

        val started = savedMultiSwaps.single()
        assertEquals("order-1", started.leg1ProviderTransactionId)
        assertNull(started.leg1TransactionId)

        sending.complete(sent)
        runCurrent()

        val finished = savedMultiSwaps.last()
        assertEquals(started.copy(leg1TransactionId = "uid", createdAt = finished.createdAt), finished)
        assertEquals(started.id, viewModel.completedMultiSwapId)
    }

    @Test
    fun executeSwap_firstLegCancelledOnTheDevice_isDeleted() = runTest(dispatcher) {
        pay(sendServiceReturning { throw deviceCancel }, legInfo = leg1)

        coVerify(exactly = 1) { pendingMultiSwapStorage.delete(savedMultiSwaps.single().id) }
    }

    @Test
    fun executeSwap_firstLegUnknownFailure_isKept() = runTest(dispatcher) {
        val viewModel = pay(sendServiceReturning { throw unknownFailure }, legInfo = leg1)

        assertEquals(1, savedMultiSwaps.size)
        coVerify(exactly = 0) { pendingMultiSwapStorage.delete(any()) }
        assertNull(viewModel.completedMultiSwapId)
    }

    @Test
    fun executeSwap_firstLegOnDex_isTrackedFromTheEndOfTheSend() = runTest(dispatcher) {
        mockkObject(Clock.System)
        every { Clock.System.now() } returns Instant.fromEpochMilliseconds(1_000)
        val sending = CompletableDeferred<SendTransactionResult>()
        pay(sendServiceReturning { sending.await() }, onChainProvider(transaction = null), leg1)
        assertTrue(savedMultiSwaps.isEmpty())

        every { Clock.System.now() } returns Instant.fromEpochMilliseconds(31_000)
        sending.complete(sent)
        runCurrent()

        assertEquals("uid", savedMultiSwaps.single().leg1TransactionId)
        assertNull(savedMultiSwaps.single().leg1ProviderTransactionId)
        assertEquals(31_000L, savedMultiSwaps.single().createdAt)
    }

    @Test
    fun executeSwap_firstLegMaybeSent_isTrackedFromBeforeTheSend() = runTest(dispatcher) {
        mockkObject(Clock.System)
        every { Clock.System.now() } returns Instant.fromEpochMilliseconds(1_000)
        val lookup = CompletableDeferred<Unit>()
        val service = sendServiceReturning {
            lookup.await()
            throw maybeSent
        }
        pay(service, onChainProvider(transaction = null), leg1)

        every { Clock.System.now() } returns Instant.fromEpochMilliseconds(31_000)
        lookup.complete(Unit)
        runCurrent()

        assertEquals("hash", savedMultiSwaps.single().leg1TransactionId)
        assertEquals(1_000L, savedMultiSwaps.single().createdAt)
    }

    @Test
    fun executeSwap_secondLegMaybeSent_finishesTheMultiSwap() = runTest(dispatcher) {
        val viewModel = pay(sendServiceReturning { throw maybeSent }, legInfo = MultiSwapLegInfo.Leg2("multi-swap"))

        coVerify(exactly = 1) { pendingMultiSwapStorage.delete("multi-swap") }
        assertEquals(SendResult.MaybeSent("hash"), viewModel.sendResult)
    }

    @Test
    fun executeSwap_secondLegRecipientNotSaved_finishesTheMultiSwap() = runTest(dispatcher) {
        every { poisonAddressManager.saveKnownAddress(any(), any(), any()) } throws IllegalStateException("disk")

        pay(sendServiceReturning { sent }, legInfo = MultiSwapLegInfo.Leg2("multi-swap"))

        verify(exactly = 1) { poisonAddressManager.saveKnownAddress(any(), any(), any()) }
        coVerify(exactly = 1) { pendingMultiSwapStorage.delete("multi-swap") }
    }

    @Test
    fun executeSwap_secondLegUnknownFailure_keepsTheMultiSwap() = runTest(dispatcher) {
        pay(sendServiceReturning { throw unknownFailure }, legInfo = MultiSwapLegInfo.Leg2("multi-swap"))

        coVerify(exactly = 0) { pendingMultiSwapStorage.delete(any()) }
    }

    private fun pay(
        service: ISendTransactionService<*>,
        provider: IMultiSwapProvider = this.provider,
        legInfo: MultiSwapLegInfo? = null,
    ): SwapConfirmViewModel {
        val viewModel = createViewModel(provider, serviceOverride = service, multiSwapLegInfo = legInfo)
        dispatcher.scheduler.runCurrent()
        viewModel.tapSwap()
        return viewModel
    }

    private fun SwapConfirmViewModel.tapSwap() {
        onClickSendWithWarningCheck()
        dispatcher.scheduler.runCurrent()
    }

    /** THORChain and Maya have no order, their id is blank until the deposit is sent; a DEX has no transaction. */
    private fun onChainProvider(
        transaction: SwapProviderTransaction? = buildSwapProviderTransaction(SwapProvider.THORCHAIN, ""),
    ) = mockk<IMultiSwapProvider>(relaxed = true) {
        every { mevProtectionAvailable } returns false
        coEvery { fetchFinalQuote(any(), any(), any(), any(), any(), any()) } returns
            quoteWith(transaction)
    }

    private fun quoteWith(transaction: SwapProviderTransaction?) = finalQuote(
        sendTransactionData = SendTransactionData.Ton(address = "deposit", amount = BigDecimal.ONE, memo = null),
        swapProviderTransaction = transaction,
        validUntilMillis = quoteDeadline,
    )

    private val leg1 = MultiSwapLegInfo.Leg1(
        coinUidIn = "coin-in",
        blockchainTypeIn = "ethereum",
        tokenQueryIdIn = null,
        amountIn = BigDecimal.ONE,
        coinUidIntermediate = "tether",
        blockchainTypeIntermediate = "tron",
        tokenQueryIdIntermediate = null,
        coinUidOut = "coin-out",
        blockchainTypeOut = "bitcoin",
        tokenQueryIdOut = null,
        leg1ProviderId = "leg-1-provider",
        leg2ProviderId = "leg-2-provider",
        leg2IsOffChain = true,
        expectedAmountOut = BigDecimal.TEN,
    )
}

package cash.p.terminal.modules.multiswap

import cash.p.terminal.core.MoneroSpendReadiness
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.ServiceStateFlow
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.modules.multiswap.providers.IExactOutSwapProvider
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.InsufficientAllowanceCaution
import cash.p.terminal.modules.multiswap.providers.OffChainSwapProvider
import cash.p.terminal.modules.multiswap.sendtransaction.ISendTransactionService
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionServiceState
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionSettings
import cash.p.terminal.modules.multiswap.sendtransaction.services.SendTransactionServiceMonero
import cash.p.terminal.network.backendswap.data.entity.BackendSwapError
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.unexpected_error
import cash.p.terminal.resources.zcash_sapling_paused_queued
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.Translator
import io.horizontalsystems.ethereumkit.api.core.RpcResponse
import io.horizontalsystems.ethereumkit.api.jsonrpc.JsonRpc
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.FullTransaction
import io.horizontalsystems.ethereumkit.models.Transaction
import io.horizontalsystems.ethereumkit.models.TransactionData
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.coroutines.cancellation.CancellationException
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.wallet.MnemonicScheme

/**
 * Covers the on-chain (Thorchain/Maya) completion path in [SwapConfirmViewModel.onTransactionCompleted]:
 * the record must be saved once with `outgoingRecordUid = getRecordUid()` and
 * `transactionId = canonical hash`, and the off-chain path must not go through that generic save.
 *
 * `fetchFinalQuote()` dispatches via the injected [TestDispatcherProvider], which is tied to the
 * test scheduler, so the mocked provider is stubbed to return a real quote carrying the desired
 * `swapProviderTransaction`. Awaiting `advanceUntilIdle()` after VM construction lets the init-time
 * `fetchFinalQuote()` call complete and populate `swapProviderTransaction` before driving the public
 * `onTransactionCompleted` entry point.
 */
// TimerService runs on the test scheduler's virtual clock, so quote expiry is observable.
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
@OptIn(ExperimentalCoroutinesApi::class)
class SwapConfirmViewModelSaveTest : SwapConfirmViewModelTestBase() {

    private val testTransaction = SwapProviderTransaction(
        outgoingRecordUid = null,
        transactionId = "",
        status = "new",
        provider = SwapProvider.THORCHAIN,
        coinUidIn = "bitcoin",
        blockchainTypeIn = "bitcoin",
        amountIn = BigDecimal.ONE,
        addressIn = "address-in",
        coinUidOut = "ethereum",
        blockchainTypeOut = "ethereum",
        amountOut = BigDecimal.ONE,
        addressOut = "address-out",
    )

    /** Stubs `fetchFinalQuote` to return a real quote carrying [transaction]. */
    private fun <T : IMultiSwapProvider> T.stubFetchFinalQuote(
        transaction: SwapProviderTransaction,
        sendTransactionData: SendTransactionData = SendTransactionData.Unsupported,
    ): T {
        every { mevProtectionAvailable } returns false
        coEvery { fetchFinalQuote(any(), any(), any(), any(), any(), any()) } returns SwapFinalQuoteThorChain(
            tokenIn = token,
            tokenOut = token,
            amountIn = BigDecimal.ONE,
            amountOut = BigDecimal.ONE,
            amountOutMin = BigDecimal.ONE,
            sendTransactionData = sendTransactionData,
            priceImpact = null,
            fields = emptyList(),
            cautions = mutableListOf(),
            swapProviderTransaction = transaction,
        )
        return this
    }

    private fun createSuccessfulSendService(): ISendTransactionService<Nothing> =
        mockk(relaxed = true) {
            every { hasSettings() } returns false
            every { mevProtectionAvailable } returns false
            every { stateFlow } returns ServiceStateFlow(MutableStateFlow(sendTransactionServiceState))
            every { sendTransactionSettingsFlow } returns MutableStateFlow(SendTransactionSettings.Common)
            coEvery { send(any()) } returns SendTransactionResult.Btc("uid", "hash")
        }

    private fun evmTransactionData(
        to: String,
        recipientAddress: String? = null,
    ) = SendTransactionData.Evm(
        transactionData = TransactionData(Address(to), BigInteger.ZERO, byteArrayOf()),
        gasLimit = null,
        recipientAddress = recipientAddress,
    )

    private fun executeSwap(
        provider: IMultiSwapProvider,
        sendTransactionService: ISendTransactionService<*> = createSuccessfulSendService(),
    ): SwapConfirmViewModel {
        val viewModel = createViewModel(provider, serviceOverride = sendTransactionService)
        dispatcher.scheduler.advanceUntilIdle()
        viewModel.onClickSendWithWarningCheck()
        dispatcher.scheduler.advanceUntilIdle()
        return viewModel
    }

    private fun failedSendText(error: Throwable, serviceCaution: CautionViewItem? = null): String {
        val provider = mockk<IMultiSwapProvider>(relaxed = true).stubFetchFinalQuote(testTransaction)
        val sendService = createSuccessfulSendService().also {
            coEvery { it.send(any()) } throws error
            serviceCaution?.let { caution -> every { it.sendFailureCaution(any()) } returns caution }
        }
        val result = executeSwap(provider, sendService).sendResult
        return (result as SendResult.Failed).caution.s.toString()
    }

    private fun verifyNoKnownAddressSaved() {
        verify(exactly = 0) {
            poisonAddressManager.saveKnownAddress(any(), any(), any())
        }
    }

    @Test
    fun nativeBeamSource_fetchesFinalQuoteAndSends() = runTest(dispatcher) {
        val nativeBeam = Token(
            coin = Coin(uid = "beam", name = "Beam", code = "BEAM"),
            blockchain = Blockchain(BlockchainType.Beam, "Beam", null),
            type = TokenType.Native,
            decimals = 8,
        )
        val provider = mockk<IMultiSwapProvider>(relaxed = true).stubFetchFinalQuote(testTransaction)
        val quote = mockk<ISwapQuote>(relaxed = true) {
            every { tokenIn } returns nativeBeam
            every { tokenOut } returns token
            every { amountIn } returns BigDecimal.ONE
        }
        val sendTransactionService = createSuccessfulSendService()
        val mnemonicAccount = previewWallet.account.copy(
            type = AccountType.Mnemonic(List(12) { "synthetic-word-$it" }, "", MnemonicScheme.Standard),
        )

        val viewModel = createViewModel(
            provider = provider,
            serviceOverride = sendTransactionService,
            quote = quote,
            wallet = checkNotNull(WalletFactory(mockk()).create(nativeBeam, mnemonicAccount, null)),
        )
        advanceUntilIdle()
        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()

        coVerify(exactly = 1) {
            provider.fetchFinalQuote(nativeBeam, any(), any(), any(), any(), any())
            sendTransactionService.send(any())
        }
        assertTrue(viewModel.sendResult is SendResult.Sent)
    }

    @Test
    fun beamQueuedResult_surfacesAsSentButQueued() = runTest(dispatcher) {
        val provider = mockk<IMultiSwapProvider>(relaxed = true).stubFetchFinalQuote(testTransaction)
        val service = createSuccessfulSendService().also {
            coEvery { it.send(any()) } returns SendTransactionResult.Beam(SendResult.SentButQueued("uid"), "tx")
        }

        val viewModel = createViewModel(provider, serviceOverride = service)
        advanceUntilIdle()
        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()

        assertTrue(viewModel.sendResult is SendResult.SentButQueued)
    }

    @Test
    fun zcashQueuedResult_surfacesWithItsReasonAndKeepsTheRecord() = runTest(dispatcher) {
        val provider = mockk<IMultiSwapProvider>(relaxed = true).stubFetchFinalQuote(testTransaction)
        val queued = SendResult.SentButQueued("txid", Res.string.zcash_sapling_paused_queued)
        val service = createSuccessfulSendService().also {
            coEvery { it.send(any()) } returns SendTransactionResult.ZCash(queued)
        }

        val viewModel = createViewModel(provider, serviceOverride = service)
        advanceUntilIdle()
        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()

        assertEquals(queued, viewModel.sendResult)
        verify(exactly = 1) { swapProviderTransactionsStorage.save(match { it.outgoingRecordUid == "txid" }) }
        coVerify(exactly = 0) { swapProviderTransactionsStorage.delete(any()) }
    }

    @Test
    fun onClickSendWithWarningCheck_tappedTwiceWhileSending_submitsOnce() = runTest(dispatcher) {
        val provider = mockk<IMultiSwapProvider>(relaxed = true).stubFetchFinalQuote(testTransaction)
        val sendResult = CompletableDeferred<SendTransactionResult>()
        val service = createSuccessfulSendService().also {
            coEvery { it.send(any()) } coAnswers { sendResult.await() }
        }
        val viewModel = createViewModel(provider, serviceOverride = service)
        advanceUntilIdle()

        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()
        viewModel.onClickSendWithWarningCheck()
        sendResult.complete(SendTransactionResult.Btc("uid", "hash"))
        advanceUntilIdle()

        coVerify(exactly = 1) { service.send(any()) }
    }

    @Test
    fun onClickSendWithWarningCheck_depositMaybeSent_recordsItAndBlocksRepeat() = runTest(dispatcher) {
        val provider = mockk<IMultiSwapProvider>(relaxed = true).stubFetchFinalQuote(testTransaction)
        val service = createSuccessfulSendService().also {
            coEvery { it.send(any()) } throws TransactionMaybeSentException("hash", nodeAnswer = null, cause = null)
        }
        val viewModel = createViewModel(provider, serviceOverride = service)
        advanceUntilIdle()

        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()
        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()

        assertEquals(SendResult.MaybeSent("hash"), viewModel.sendResult)
        coVerify(exactly = 1) { service.send(any()) }
        verifyNoKnownAddressSaved()
        verify(exactly = 1) { swapProviderTransactionsStorage.save(match { it.outgoingRecordUid == "hash" }) }
    }

    @Test
    fun moneroPreparation_failure_isTerminalAndRetryable() = runTest(dispatcher) {
        val state = MutableSharedFlow<SendTransactionServiceState>(replay = 1)
        state.tryEmit(
            sendTransactionServiceState.copy(
                moneroSpendReadiness = MoneroSpendReadiness.NeedsKeyImageSync,
            ),
        )
        val service = mockk<SendTransactionServiceMonero>(relaxed = true) {
            every { hasSettings() } returns false
            every { mevProtectionAvailable } returns false
            every { stateFlow } returns ServiceStateFlow(state.asSharedFlow())
            every { sendTransactionSettingsFlow } returns MutableStateFlow(SendTransactionSettings.Common)
            coEvery { updateWithTrezor() } throws IllegalStateException("Trezor unavailable")
        }
        val provider = mockk<IMultiSwapProvider>(relaxed = true).stubFetchFinalQuote(testTransaction)

        val viewModel = createViewModel(provider, serviceOverride = service)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.moneroPreparationInProgress)
        assertTrue(viewModel.uiState.moneroPreparationRetryAvailable)
        assertTrue(viewModel.uiState.moneroPreparationError != null)
        viewModel.retryMoneroPreparation()
        advanceUntilIdle()
        coVerify(exactly = 2) { service.updateWithTrezor() }
    }

    @Test
    fun moneroPreparation_reconciliationFailure_isAutomaticallyRetriedAndRemainsActionable() =
        runTest(dispatcher) {
            val state = MutableSharedFlow<SendTransactionServiceState>(replay = 1)
            state.tryEmit(
                sendTransactionServiceState.copy(
                    moneroSpendReadiness = MoneroSpendReadiness.ReconciliationFailed,
                ),
            )
            val service = mockk<SendTransactionServiceMonero>(relaxed = true) {
                every { hasSettings() } returns false
                every { mevProtectionAvailable } returns false
                every { stateFlow } returns ServiceStateFlow(state.asSharedFlow())
                every { sendTransactionSettingsFlow } returns
                    MutableStateFlow(SendTransactionSettings.Common)
                coEvery { updateWithTrezor() } throws
                    IllegalStateException("Trezor unavailable")
            }
            val provider = mockk<IMultiSwapProvider>(relaxed = true)
                .stubFetchFinalQuote(testTransaction)

            val viewModel = createViewModel(provider, serviceOverride = service)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.moneroPreparationInProgress)
            assertTrue(viewModel.uiState.moneroPreparationRetryAvailable)
            assertTrue(viewModel.uiState.moneroPreparationError != null)
            coVerify(exactly = 1) { service.updateWithTrezor() }

            state.emit(
                sendTransactionServiceState.copy(
                    moneroSpendReadiness = MoneroSpendReadiness.ReconciliationFailed,
                ),
            )
            advanceUntilIdle()
            coVerify(exactly = 1) { service.updateWithTrezor() }

            viewModel.retryMoneroPreparation()
            advanceUntilIdle()
            coVerify(exactly = 2) { service.updateWithTrezor() }
        }

    @Test
    fun moneroPreparation_cancellation_isTerminalWithoutErrorAndCanRetry() = runTest(dispatcher) {
        val state = MutableSharedFlow<SendTransactionServiceState>(replay = 1)
        state.tryEmit(
            sendTransactionServiceState.copy(
                moneroSpendReadiness = MoneroSpendReadiness.NeedsKeyImageSync,
            ),
        )
        val service = mockk<SendTransactionServiceMonero>(relaxed = true) {
            every { hasSettings() } returns false
            every { mevProtectionAvailable } returns false
            every { stateFlow } returns ServiceStateFlow(state.asSharedFlow())
            every { sendTransactionSettingsFlow } returns MutableStateFlow(SendTransactionSettings.Common)
            coEvery { updateWithTrezor() } throws CancellationException("cancelled by user")
        }
        val provider = mockk<IMultiSwapProvider>(relaxed = true).stubFetchFinalQuote(testTransaction)

        val viewModel = createViewModel(provider, serviceOverride = service)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.moneroPreparationInProgress)
        assertTrue(viewModel.uiState.moneroPreparationRetryAvailable)
        assertEquals(null, viewModel.uiState.moneroPreparationError)
    }

    @Test
    fun fetchFinalQuote_nativeExactOut_dispatchesRequestedAmountAndSourceQuote() = runTest(dispatcher) {
        val requestedAmountOut = BigDecimal("5")
        val finalQuote = finalQuote(amountIn = BigDecimal("2"), amountOut = requestedAmountOut)
        val provider = mockk<ExactOutProvider>(relaxed = true) {
            every { mevProtectionAvailable } returns false
            coEvery {
                fetchFinalQuoteExactOut(
                    token,
                    token,
                    requestedAmountOut,
                    any(),
                    any(),
                    swapQuote,
                )
            } returns finalQuote
        }

        createViewModel(
            provider = provider,
            executionMode = SwapExecutionMode.NativeExactOut,
            direction = SwapAmountDirection.Out,
            requestedAmountOut = requestedAmountOut,
        )
        advanceUntilIdle()

        coVerify(atLeast = 1) {
            provider.fetchFinalQuoteExactOut(
                token,
                token,
                requestedAmountOut,
                any(),
                any(),
                swapQuote,
            )
        }
        coVerify(exactly = 0) {
            provider.fetchFinalQuote(any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun createState_exactOutRequiredInputExceedsBalance_blocksQuote() = runTest(dispatcher) {
        val amountInMax = BigDecimal("2")
        val provider = mockk<ExactOutProvider>(relaxed = true) {
            every { mevProtectionAvailable } returns false
            coEvery {
                fetchFinalQuoteExactOut(any(), any(), any(), any(), any(), any())
            } returns finalQuote(
                amountIn = BigDecimal.ONE,
                amountOut = BigDecimal.ONE,
                amountInMax = amountInMax,
            )
        }
        val transactionState = sendTransactionServiceState.copy(
            availableBalance = BigDecimal.ONE,
        )

        val viewModel = createViewModel(
            provider = provider,
            transactionState = transactionState,
            executionMode = SwapExecutionMode.NativeExactOut,
            direction = SwapAmountDirection.Out,
            requestedAmountOut = BigDecimal.ONE,
        )
        advanceUntilIdle()

        assertEquals(amountInMax, viewModel.uiState.amountInMax)
        assertFalse(viewModel.uiState.validQuote)
        assertTrue(viewModel.uiState.cautions.any { it.type == CautionViewItem.Type.Error })
    }

    @Test
    fun createState_insufficientAllowance_marksReapprovalAndBlocksQuote() = runTest(dispatcher) {
        val caution = InsufficientAllowanceCaution()
        val provider = mockk<ExactOutProvider>(relaxed = true) {
            every { mevProtectionAvailable } returns false
            coEvery {
                fetchFinalQuoteExactOut(any(), any(), any(), any(), any(), any())
            } returns finalQuote(cautions = listOf(caution))
        }

        val viewModel = createViewModel(
            provider = provider,
            executionMode = SwapExecutionMode.NativeExactOut,
            direction = SwapAmountDirection.Out,
            requestedAmountOut = BigDecimal.ONE,
        )
        advanceUntilIdle()

        assertTrue(viewModel.uiState.reapprovalRequired)
        assertFalse(viewModel.uiState.validQuote)
    }

    @Test
    fun fetchFinalQuote_offChainQuotePastDeadline_expiresWithoutCountdownCaption() = runTest(dispatcher) {
        val viewModel = createViewModel(offChainProviderWithDeadline(System.currentTimeMillis() - 1_000))
        advanceUntilIdle()

        assertTrue(viewModel.uiState.expired)
        assertNull(viewModel.uiState.expiresIn)
    }

    @Test
    fun fetchFinalQuote_offChainQuoteBeforeDeadline_notExpiredAndNoCountdownCaption() = runTest(dispatcher) {
        val viewModel = createViewModel(offChainProviderWithDeadline(System.currentTimeMillis() + 3_600_000))
        // advanceUntilIdle would let the coroutine countdown run out the whole hour of virtual time.
        runCurrent()

        assertFalse(viewModel.uiState.expired)
        assertNull(viewModel.uiState.expiresIn)
    }

    @Test
    fun fetchFinalQuote_offChainQuoteWithoutDeadline_neverExpires() = runTest(dispatcher) {
        val viewModel = createViewModel(offChainProviderWithDeadline(validUntilMillis = null))
        advanceUntilIdle()

        assertFalse(viewModel.uiState.expired)
        assertNull(viewModel.uiState.expiresIn)
    }

    @Test
    fun fetchFinalQuote_backendSwapError_showsBackendMessage() = runTest(dispatcher) {
        val provider = mockk<OffChainSwapProvider>(relaxed = true) {
            coEvery { fetchFinalQuote(any(), any(), any(), any(), any(), any()) } throws
                BackendSwapError(statusCode = 409, message = "client request id already used")
        }

        val viewModel = createViewModel(provider)
        advanceUntilIdle()

        assertEquals("client request id already used", viewModel.uiState.criticalError)
    }

    private fun offChainProviderWithDeadline(validUntilMillis: Long?) =
        mockk<OffChainSwapProvider>(relaxed = true) {
            coEvery { fetchFinalQuote(any(), any(), any(), any(), any(), any()) } returns
                finalQuote(validUntilMillis = validUntilMillis)
        }

    private interface ExactOutProvider : IMultiSwapProvider, IExactOutSwapProvider

    @Test
    fun executeSwap_offChainEvmTransfer_savesDepositAddressNotTokenContract() = runTest(dispatcher) {
        val depositAddress = "0x1111111111111111111111111111111111111111"
        val tokenContract = "0x2222222222222222222222222222222222222222"
        val provider = mockk<OffChainSwapProvider>(relaxed = true).stubFetchFinalQuote(
            testTransaction,
            evmTransactionData(tokenContract, depositAddress),
        )
        executeSwap(provider)

        verify(exactly = 1) {
            poisonAddressManager.saveKnownAddress(
                depositAddress,
                token.blockchainType,
                previewWallet.account.id,
            )
        }
        verify(exactly = 0) {
            poisonAddressManager.saveKnownAddress(tokenContract, any(), any())
        }
    }

    @Test
    fun executeSwap_offChainRawEvmTransaction_doesNotSaveContractAddress() = runTest(dispatcher) {
        val contractAddress = "0x3333333333333333333333333333333333333333"
        val provider = mockk<OffChainSwapProvider>(relaxed = true).stubFetchFinalQuote(
            testTransaction,
            evmTransactionData(contractAddress),
        )
        executeSwap(provider)

        verifyNoKnownAddressSaved()
    }

    @Test
    fun executeSwap_onChainProvider_doesNotSaveRecipient() = runTest(dispatcher) {
        val routerAddress = "0x4444444444444444444444444444444444444444"
        val provider = mockk<IMultiSwapProvider>(relaxed = true).stubFetchFinalQuote(
            testTransaction,
            evmTransactionData(routerAddress, routerAddress),
        )
        executeSwap(provider)

        verifyNoKnownAddressSaved()
    }

    @Test
    fun executeSwap_sendFails_showsServiceCautionTitle() = runTest(dispatcher) {
        val caution = CautionViewItem("No Trezor found. Connect it with a cable.", "", CautionViewItem.Type.Error)

        assertEquals(caution.title, failedSendText(IllegalStateException("send failed"), caution))
    }

    @Test
    fun executeSwap_sendFailsWithDetailedCaution_showsCautionText() = runTest(dispatcher) {
        val caution = CautionViewItem("Error", "HTTP 400", CautionViewItem.Type.Error)

        assertEquals(caution.text, failedSendText(IllegalStateException("send failed"), caution))
    }

    @Test
    fun executeSwap_rpcErrorWithoutMessage_showsUnexpectedError() = runTest(dispatcher) {
        mockkObject(Translator)
        every { Translator.getString(Res.string.unexpected_error) } returns "unexpected"

        val text = failedSendText(JsonRpc.ResponseError.RpcError(RpcResponse.Error(-32000, "")))

        assertEquals("unexpected", text)
    }

    @Test
    fun executeSwap_failedOffChainSend_doesNotSaveRecipient() = runTest(dispatcher) {
        val depositAddress = "0x5555555555555555555555555555555555555555"
        val provider = mockk<OffChainSwapProvider>(relaxed = true).stubFetchFinalQuote(
            testTransaction,
            evmTransactionData(depositAddress, depositAddress),
        )
        val sendService = createSuccessfulSendService().also {
            coEvery { it.send(any()) } throws IllegalStateException("send failed")
        }
        executeSwap(provider, sendService)

        verifyNoKnownAddressSaved()
    }

    @Test
    fun executeSwap_scopeCancelledWhileSending_stillPersistsTracking() = runTest(dispatcher) {
        val provider = mockk<IMultiSwapProvider>(relaxed = true).stubFetchFinalQuote(testTransaction)
        val sendResult = CompletableDeferred<SendTransactionResult>()
        val sendService = createSuccessfulSendService().also {
            coEvery { it.send(any()) } coAnswers { sendResult.await() }
        }
        executeSwap(provider, sendService)

        viewModelStore.clear()
        sendResult.complete(SendTransactionResult.Btc(uid = "btc-uid", canonicalHashReversedHex = "btc-hash"))
        advanceUntilIdle()

        coVerify(exactly = 1) {
            swapProviderTransactionsStorage.save(match { it.transactionId == "btc-hash" })
        }
    }

    @Test
    fun onTransactionCompleted_btcResultOnChainProvider_savesUidAndCanonicalHashSeparately() = runTest(dispatcher) {
        val provider = mockk<IMultiSwapProvider>(relaxed = true).stubFetchFinalQuote(testTransaction)
        val vm = createViewModel(provider)
        advanceUntilIdle()

        vm.onTransactionCompleted(
            testTransaction,
            SendTransactionResult.Btc(uid = "btc-uid", canonicalHashReversedHex = "btc-canonical-hash"),
        )

        assertNotEquals("btc-uid", "btc-canonical-hash")
        coVerify(exactly = 1) {
            swapProviderTransactionsStorage.save(
                match {
                    it.outgoingRecordUid == "btc-uid" &&
                            it.transactionId == "btc-canonical-hash" &&
                            it.provider == SwapProvider.THORCHAIN
                }
            )
        }

        viewModelStore.clear()
        advanceUntilIdle()
    }

    @Test
    fun onTransactionCompleted_evmResultOnChainProvider_savesRecordUidAsCanonicalHash() = runTest(dispatcher) {
        val provider = mockk<IMultiSwapProvider>(relaxed = true).stubFetchFinalQuote(testTransaction)
        val vm = createViewModel(provider)
        advanceUntilIdle()

        val evmTransaction = mockk<Transaction>(relaxed = true) {
            every { hashString } returns "evm-hash"
        }
        val fullTransaction = mockk<FullTransaction>(relaxed = true) {
            every { transaction } returns evmTransaction
        }

        vm.onTransactionCompleted(testTransaction, SendTransactionResult.Evm(fullTransaction))

        coVerify(exactly = 1) {
            swapProviderTransactionsStorage.save(
                match { it.outgoingRecordUid == "evm-hash" && it.transactionId == "evm-hash" }
            )
        }

        viewModelStore.clear()
        advanceUntilIdle()
    }

    @Test
    fun onTransactionCompleted_offChainProvider_doesNotDoubleSave() = runTest(dispatcher) {
        val provider = mockk<OffChainSwapProvider>(relaxed = true).stubFetchFinalQuote(testTransaction)
        val vm = createViewModel(provider)
        advanceUntilIdle()

        vm.onTransactionCompleted(
            testTransaction,
            SendTransactionResult.Btc(uid = "btc-uid", canonicalHashReversedHex = "btc-canonical-hash"),
        )

        verify(exactly = 1) { provider.onTransactionCompleted(any(), any()) }
        verify(exactly = 0) { swapProviderTransactionsStorage.save(any()) }

        viewModelStore.clear()
        advanceUntilIdle()
    }

    @Test
    fun stateFlow_sendableReemissionWithSameQuote_doesNotRestartTimer() = runTest(dispatcher) {
        val (state, timerService) = createTimedViewModel(sendTransactionServiceState)

        state.emit(sendTransactionServiceState.copy(availableBalance = BigDecimal.TEN))
        advanceUntilIdle()

        verify(exactly = 1) { timerService.start(any()) }
    }

    @Test
    fun refresh_newQuoteBecomesSendable_restartsTimer() = runTest(dispatcher) {
        val (_, timerService, viewModel) = createTimedViewModel(sendTransactionServiceState)

        viewModel.refresh()
        advanceUntilIdle()

        verify(exactly = 2) { timerService.start(any()) }
    }

    @Test
    fun stateFlow_quoteSendableOnlyAfterDelayedEmission_startsTimerOnce() = runTest(dispatcher) {
        val (state, timerService) = createTimedViewModel(sendTransactionServiceState.copy(sendable = false))
        verify(exactly = 0) { timerService.start(any()) }

        state.emit(sendTransactionServiceState)
        advanceUntilIdle()

        verify(exactly = 1) { timerService.start(any()) }
    }

    @Test
    fun stateFlow_balanceDropsAfterSwapSent_keepsAmountAndDoesNotRefetchQuote() = runTest(dispatcher) {
        val (state, provider, viewModel) = createLowBalanceScenario()
        viewModel.onClickSendWithWarningCheck()
        advanceUntilIdle()

        state.emit(sendTransactionServiceState.copy(availableBalance = BigDecimal("0.1")))
        advanceUntilIdle()

        assertEquals(BigDecimal.ONE, viewModel.uiState.amountIn)
        coVerify(exactly = 1) { provider.fetchFinalQuote(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun stateFlow_balanceBelowAmountBeforeSend_clampsAmountAndRefetchesQuote() = runTest(dispatcher) {
        val (state, provider, _) = createLowBalanceScenario()
        val balance = BigDecimal("0.1")

        state.emit(sendTransactionServiceState.copy(availableBalance = balance))
        advanceUntilIdle()

        coVerify(exactly = 1) { provider.fetchFinalQuote(any(), any(), balance, any(), any(), any()) }
    }

    private data class LowBalanceScenario(
        val state: MutableSharedFlow<SendTransactionServiceState>,
        val provider: IMultiSwapProvider,
        val viewModel: SwapConfirmViewModel,
    )

    private fun createLowBalanceScenario(): LowBalanceScenario {
        val state = MutableSharedFlow<SendTransactionServiceState>(replay = 1)
        state.tryEmit(sendTransactionServiceState)
        val service = createSuccessfulSendService().also {
            every { it.stateFlow } returns ServiceStateFlow(state.asSharedFlow())
        }
        val provider = mockk<IMultiSwapProvider>(relaxed = true).stubFetchFinalQuote(testTransaction)
        val viewModel = createViewModel(provider, serviceOverride = service)
        dispatcher.scheduler.advanceUntilIdle()
        return LowBalanceScenario(state, provider, viewModel)
    }

    private data class TimedViewModel(
        val state: MutableSharedFlow<SendTransactionServiceState>,
        val timerService: TimerService,
        val viewModel: SwapConfirmViewModel,
    )

    /** The service re-emits its state whenever quote data is handed to it, as the real services do. */
    private fun createTimedViewModel(stateAfterQuote: SendTransactionServiceState): TimedViewModel {
        val state = MutableSharedFlow<SendTransactionServiceState>(replay = 1)
        state.tryEmit(sendTransactionServiceState.copy(sendable = false))
        val service = createSuccessfulSendService().also {
            every { it.stateFlow } returns ServiceStateFlow(state.asSharedFlow())
            coEvery { it.setSendTransactionData(any()) } answers { state.tryEmit(stateAfterQuote) }
        }
        val timerService = spyk(TimerService(uptimeProvider))
        val provider = mockk<IMultiSwapProvider>(relaxed = true).stubFetchFinalQuote(testTransaction)
        val viewModel = createViewModel(provider, serviceOverride = service, timerService = timerService)
        dispatcher.scheduler.advanceUntilIdle()
        return TimedViewModel(state, timerService, viewModel)
    }
}

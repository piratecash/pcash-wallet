package cash.p.terminal.modules.walletconnect.request.sendtransaction

import cash.p.terminal.core.OfflineEvmSignRequest
import cash.p.terminal.modules.multiswap.sendtransaction.services.SendTransactionServiceEvm
import cash.p.terminal.modules.offline.OfflineOperationBlockedException
import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError
import cash.p.terminal.modules.walletconnect.request.isExpired
import cash.p.terminal.network.binance.api.RpcTransaction
import com.reown.walletkit.client.Wallet
import io.horizontalsystems.ethereumkit.models.DefaultBlockParameter
import io.horizontalsystems.ethereumkit.models.GasPrice
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockkStatic
import io.mockk.verify
import io.reactivex.Single
import java.io.IOException
import java.math.BigInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WCSentTransactionRecoveryTest : WCSendEthereumTransactionTestBase() {

    @Test
    fun submit_responseLostButNodeKnowsTheHash_answersWithoutBroadcasting() {
        stored = recorded
        nodeAnswers(RpcTransaction(found = true, hash = recorded.txHash.uppercase().replace("0X", "0x")))
        val reopened = createViewModel()
        assertEquals(WCSendStage.StatusUnknown, reopened.uiState.stage)

        reopened.submit()

        assertNothingSigned()
        assertEquals(listOf(recorded.txHash), answers)
        assertEquals(true, stored?.broadcastAccepted)
        assertEquals(WCSendStage.Completed, reopened.uiState.stage)
    }

    @Test
    fun submit_blockchainPutOffline_asksNoNodeAndSaysWhy() {
        stored = recorded
        every { anyConstructed<SendTransactionServiceEvm>().requireOnline() } throws
            OfflineOperationBlockedException("Ethereum")
        val viewModel = createViewModel()

        viewModel.submit()

        assertUnknownWithoutSigning(viewModel)
        coVerify(exactly = 0) { rpcApi.transactionByHash(any(), any(), any()) }
        assertNotNull(viewModel.uiState.errorText)
    }

    @Test
    fun submit_nodeNeverGotTheTransaction_broadcastsTheRecordedOneAgain() {
        stored = recorded
        nodeAnswers(RpcTransaction(found = false))
        val requests = mutableListOf<OfflineEvmSignRequest>()
        coEvery { anyConstructed<SendTransactionServiceEvm>().resend(capture(requests)) } coAnswers {
            signAndBroadcast()
        }

        createViewModel().submit()

        val resent = requests.single()
        assertEquals(recorded.nonce, resent.nonce)
        assertEquals(recorded.gasLimit, resent.gasLimit)
        assertEquals(2L, (resent.gasPrice as GasPrice.Eip1559).maxFeePerGas)
        assertEquals(1L, (resent.gasPrice as GasPrice.Eip1559).maxPriorityFeePerGas)
        assertEquals(address, resent.transactionData.to)
        assertEquals(BigInteger.ONE, resent.transactionData.value)
        assertEquals(listOf<Byte>(10), resent.transactionData.input.toList())
        assertEquals(listOf(recorded.txHash), broadcasts)
        assertEquals(listOf(recorded.txHash), answers)
        coVerify(exactly = 0) { anyConstructed<SendTransactionServiceEvm>().send(any()) }
        verify(exactly = 0) { sentTransactions.insert(any()) }
    }

    @Test
    fun submit_signerIsNotDeterministic_broadcastsNothing() {
        stored = recorded
        signedHash = "0x" + "7a".repeat(32)
        nodeAnswers(RpcTransaction(found = false))
        val viewModel = createViewModel()

        viewModel.submit()

        assertTrue(broadcasts.isEmpty())
        assertTrue(answers.isEmpty())
        assertEquals(recorded, stored)
        assertEquals(WCSendStage.StatusUnknown, viewModel.uiState.stage)
    }

    @Test
    fun submit_nonceAlreadyUsedAndHashNotFound_signsNothing() {
        stored = recorded
        nodeAnswers(RpcTransaction(found = false))
        every { evmKitWrapper.evmKit.getNonce(DefaultBlockParameter.Latest) } returns
            Single.just(recorded.nonce + 1)
        val viewModel = createViewModel()

        viewModel.submit()

        assertUnknownWithoutSigning(viewModel)
    }

    @Test
    fun submit_nonceCannotBeRead_signsNothing() {
        stored = recorded
        nodeAnswers(RpcTransaction(found = false))
        every { evmKitWrapper.evmKit.getNonce(DefaultBlockParameter.Latest) } returns
            Single.error(IOException("timeout"))
        val viewModel = createViewModel()

        viewModel.submit()

        assertUnknownWithoutSigning(viewModel)
    }

    @Test
    fun submit_lookupIsInconclusive_signsNothing() {
        stored = recorded
        listOf(null, RpcTransaction(found = true), RpcTransaction(found = true, hash = "0xother")).forEach {
            nodeAnswers(it)
            val viewModel = createViewModel()

            viewModel.submit()

            assertUnknownWithoutSigning(viewModel)
        }
        coEvery { rpcApi.transactionByHash(any(), any(), any()) } throws IOException("timeout")
        val viewModel = createViewModel()

        viewModel.submit()

        assertUnknownWithoutSigning(viewModel)
    }

    @Test
    fun submit_firstNodeIsInconclusive_asksTheNext() {
        stored = recorded
        coEvery { rpcApi.transactionByHash("https://one", recorded.txHash, any()) } throws IOException("down")
        coEvery { rpcApi.transactionByHash("https://two", recorded.txHash, any()) } returns
            RpcTransaction(found = true, hash = recorded.txHash)

        createViewModel().submit()

        assertEquals(listOf(recorded.txHash), answers)
    }

    @Test
    fun submit_onlyTheFallbackNodeKnowsTheHash_answersWithoutBroadcasting() {
        stored = recorded
        coEvery { rpcApi.transactionByHash("https://one", recorded.txHash, any()) } returns
            RpcTransaction(found = false)
        coEvery { rpcApi.transactionByHash("https://two", recorded.txHash, any()) } returns
            RpcTransaction(found = true, hash = recorded.txHash)

        createViewModel().submit()

        assertNothingSigned()
        assertEquals(listOf(recorded.txHash), answers)
    }

    @Test
    fun submit_recordedByAnotherPage_doesNotSendASecondTransaction() {
        val viewModel = createViewModel()
        assertEquals(WCSendStage.Ready, viewModel.uiState.stage)
        stored = recorded.copy(broadcastAccepted = true)

        viewModel.submit()

        assertNothingSigned()
        assertEquals(listOf(recorded.txHash), answers)
    }

    @Test
    fun submit_retryAfterExpiry_showsTheErrorOnceAndKeepsTheStatus() {
        stored = recorded
        every { sessionManager.startHandling(request) } throws RequestDataError.RequestExpired
        mockExpired()
        val viewModel = createViewModel()

        viewModel.submit()

        assertNotNull(viewModel.uiState.errorText)
        assertTrue(viewModel.uiState.expired)
        assertUnknownWithoutSigning(viewModel)

        viewModel.submit()
        verify(exactly = 1) { sessionManager.startHandling(request) }
    }

    @Test
    fun submit_requestExpiresBeforeTheAnswer_offersNoRetry() {
        stored = recorded.copy(broadcastAccepted = true)
        answerError = IllegalStateException("expired in the SDK")
        val viewModel = createViewModel()

        viewModel.submit()
        assertFalse(viewModel.uiState.expired)

        mockExpired()
        viewModel.submit()

        assertTrue(viewModel.uiState.expired)
        assertEquals(WCSendStage.AnswerNotDelivered, viewModel.uiState.stage)
    }

    private fun mockExpired() {
        mockkStatic(Wallet.Model.SessionRequest::isExpired)
        every { request.sessionRequest.isExpired } returns true
    }

    @Test
    fun init_recordedTransaction_showsItsParamsAndRequestsNoNewOnes() {
        stored = recorded.copy(value = "700")

        createViewModel()

        assertEquals(BigInteger("700"), shownData.last().value)
        verify(exactly = 0) { anyConstructed<SendTransactionServiceEvm>().start(any()) }
        coVerify(exactly = 0) { anyConstructed<SendTransactionServiceEvm>().setSendTransactionData(any()) }
    }
}

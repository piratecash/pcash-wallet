package cash.p.terminal.modules.walletconnect.request.sendtransaction

import androidx.lifecycle.ViewModelStore
import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.ServiceStateFlow
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.core.managers.EvmSyncSourceManager
import cash.p.terminal.core.managers.PreparedEvmTransaction
import cash.p.terminal.entities.EvmSyncSource
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionServiceState
import cash.p.terminal.modules.multiswap.sendtransaction.services.BroadcastGuard
import cash.p.terminal.modules.multiswap.sendtransaction.services.SendTransactionServiceEvm
import cash.p.terminal.modules.send.register
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError
import cash.p.terminal.modules.walletconnect.storage.WCSentTransactionStorage
import cash.p.terminal.modules.walletconnect.storage.WalletConnectSentTransaction
import cash.p.terminal.modules.walletconnect.wcRequest
import cash.p.terminal.modules.walletconnect.wcSentTransaction
import cash.p.terminal.modules.walletconnect.wcSessionRequest
import cash.p.terminal.network.binance.api.EthereumRpcApi
import cash.p.terminal.network.binance.api.RpcTransaction
import cash.p.terminal.wallet.MarketKitWrapper
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.DefaultBlockParameter
import io.horizontalsystems.ethereumkit.models.GasPrice
import io.horizontalsystems.ethereumkit.models.RawTransaction
import io.horizontalsystems.ethereumkit.models.RpcSource
import io.horizontalsystems.ethereumkit.models.SignedRawTransaction
import io.horizontalsystems.ethereumkit.models.TransactionData
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkAll
import io.mockk.verify
import io.reactivex.Single
import java.io.IOException
import java.math.BigInteger
import java.net.URI
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.dsl.module
import org.koin.test.KoinTestRule

abstract class WCSendEthereumTransactionTestBase {

    private val dispatcher = UnconfinedTestDispatcher()
    protected val sessionManager = mockk<WCSessionManager>(relaxed = true)
    private val viewModelStore = ViewModelStore()
    protected val request = wcRequest(wcSessionRequest(id = 5L, method = "eth_sendTransaction"))
    protected val recorded = wcSentTransaction(requestId = 5L)

    protected var stored: WalletConnectSentTransaction? = null
    protected val sentTransactions = mockk<WCSentTransactionStorage> {
        every { find(request) } answers { stored }
        every { insert(any()) } answers { stored = firstArg() }
        every { setBroadcastAccepted(request) } answers { stored = stored?.copy(broadcastAccepted = true) }
        every { isFromPreviousVersion(request) } returns false
    }
    protected val rpcApi = mockk<EthereumRpcApi>()
    private val syncSourceManager = mockk<EvmSyncSourceManager> {
        every { getHttpSyncSource(BlockchainType.Ethereum) } returns mockk<EvmSyncSource> {
            every { rpcSource } returns RpcSource.Http(listOf(URI("https://one"), URI("https://two")), "node password")
        }
    }
    protected val evmKitWrapper = mockk<EvmKitWrapper>(relaxed = true) {
        every { blockchainType } returns BlockchainType.Ethereum
        every { evmKit.getNonce(DefaultBlockParameter.Latest) } returns Single.just(recorded.nonce)
    }

    /** What the node received, by hash. */
    protected val broadcasts = mutableListOf<String>()
    protected var recordedAtBroadcast: WalletConnectSentTransaction? = null
    protected val answers = mutableListOf<String>()
    protected val shownData = mutableListOf<TransactionData>()
    protected var signedHash = recorded.txHash
    protected var broadcastError: Throwable? = null
    protected var answerError: Throwable? = null

    // Constructor mocking still runs the constructor, which resolves its dependencies.
    @get:Rule
    val koinRule = KoinTestRule.create {
        modules(module {
            single { mockk<EvmBlockchainManager>(relaxed = true) }
            single { mockk<MarketKitWrapper>(relaxed = true) }
            single { mockk<CurrencyManager>(relaxed = true) }
            single { mockk<ICoinManager>(relaxed = true) }
        })
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkObject(WCDelegate, Translator)
        every { Translator.getString(any()) } returns "dApp"
        every { WCDelegate.respondPendingRequest(5L, "topic", capture(answers), any(), any()) } answers {
            answerError?.let { arg<(Throwable) -> Unit>(4)(it) } ?: arg<() -> Unit>(3)()
        }
        mockkConstructor(SendTransactionServiceEvm::class)
        every { anyConstructed<SendTransactionServiceEvm>().stateFlow } returns
            ServiceStateFlow(MutableStateFlow(mockk<SendTransactionServiceState>(relaxed = true)))
        every { anyConstructed<SendTransactionServiceEvm>().start(any()) } just runs
        coEvery { anyConstructed<SendTransactionServiceEvm>().setSendTransactionData(any()) } just runs
        every { anyConstructed<SendTransactionServiceEvm>().decorate(any()) } returns null
        every { anyConstructed<SendTransactionServiceEvm>().requireOnline() } just runs
        coEvery { anyConstructed<SendTransactionServiceEvm>().send(any()) } coAnswers {
            signAndBroadcast()
            mockk<SendTransactionResult> { every { getRecordUid() } returns "0xhashOfAnotherTransaction" }
        }
        coEvery { anyConstructed<SendTransactionServiceEvm>().resend(any()) } coAnswers { signAndBroadcast() }
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        Dispatchers.resetMain()
        unmockkAll()
    }

    protected fun nodeAnswers(transaction: RpcTransaction?) {
        coEvery { rpcApi.transactionByHash(any(), recorded.txHash, "node password") } returns transaction
    }

    protected fun assertUnknownWithoutSigning(viewModel: WCSendEthereumTransactionRequestViewModel) {
        assertEquals(WCSendStage.StatusUnknown, viewModel.uiState.stage)
        assertNothingSigned()
        assertTrue(answers.isEmpty())
        assertEquals(recorded, stored)
    }

    protected fun assertNothingSigned() {
        coVerify(exactly = 0) { anyConstructed<SendTransactionServiceEvm>().send(any()) }
        coVerify(exactly = 0) { anyConstructed<SendTransactionServiceEvm>().resend(any()) }
        assertTrue(broadcasts.isEmpty())
    }

    // The service is mocked, so its guard is taken from the instance the ViewModel built.
    private lateinit var viewModel: WCSendEthereumTransactionRequestViewModel

    protected fun signAndBroadcast() {
        val guard = SendTransactionServiceEvm::class.java.getDeclaredField("broadcastGuard")
            .apply { isAccessible = true }.get(viewModel.sendTransactionService) as BroadcastGuard
        val hash = signedHash.removePrefix("0x").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        guard.beforeBroadcast(
            PreparedEvmTransaction(
                rawTransaction = RawTransaction(
                    gasPrice = GasPrice.Eip1559(maxFeePerGas = 2, maxPriorityFeePerGas = 1),
                    gasLimit = recorded.gasLimit,
                    to = address,
                    value = BigInteger.ONE,
                    nonce = recorded.nonce,
                    data = byteArrayOf(10),
                ),
                signature = mockk(),
                signedRaw = SignedRawTransaction(raw = ByteArray(1), hash = hash),
                mevProtected = false,
            )
        )
        broadcasts += signedHash
        recordedAtBroadcast = stored
        broadcastError?.let { throw it }
    }

    protected fun createViewModel() = WCSendEthereumTransactionRequestViewModel(
        sendEvmTransactionViewItemFactory = mockk {
            every { getItems(capture(shownData), any()) } returns emptyList()
        },
        transaction = WalletConnectTransaction(
            from = address,
            to = address,
            nonce = null,
            gasPrice = null,
            gasLimit = null,
            maxPriorityFeePerGas = null,
            maxFeePerGas = null,
            value = BigInteger.ONE,
            data = ByteArray(0),
        ),
        feeToken = mockk(relaxed = true),
        evmKitWrapper = evmKitWrapper,
        request = request,
        sessionManager = sessionManager,
        sentTransactions = sentTransactions,
        statusProvider = WCSentTransactionStatusProvider(rpcApi, syncSourceManager),
        dispatcherProvider = TestDispatcherProvider(dispatcher, TestScope(dispatcher)),
    ).also {
        viewModel = it
        viewModelStore.register(it)
    }

    protected companion object {
        val address = Address("0x9eed45bd6de84ef8117e41cc35b30e7cd9135d63")
    }
}

class WCSendEthereumTransactionRequestViewModelTest : WCSendEthereumTransactionTestBase() {

    @Test
    fun submit_validRequest_recordsSignedParamsAndAnswersWithSignedHash() {
        val viewModel = createViewModel()
        assertEquals(WCSendStage.Ready, viewModel.uiState.stage)
        coVerify(exactly = 1) { anyConstructed<SendTransactionServiceEvm>().setSendTransactionData(any()) }

        viewModel.submit()

        assertEquals(recorded, recordedAtBroadcast)
        assertEquals(recorded.copy(broadcastAccepted = true), stored)
        assertEquals(listOf(recorded.txHash), broadcasts)
        assertEquals(listOf(recorded.txHash), answers)
        assertEquals(WCSendStage.Completed, viewModel.uiState.stage)
        verify(exactly = 1) { sessionManager.finishHandling(request) }
    }

    @Test
    fun submit_recordCannotBeWritten_broadcastsNothing() {
        every { sentTransactions.insert(any()) } throws IllegalStateException("disk full")
        val viewModel = createViewModel()

        viewModel.submit()

        assertTrue(broadcasts.isEmpty())
        assertTrue(answers.isEmpty())
        assertEquals(WCSendStage.Ready, viewModel.uiState.stage)
        assertNotNull(viewModel.uiState.errorText)
    }

    @Test
    fun submit_requestExpiresWhileSigning_recordsAndBroadcastsNothing() {
        every { sessionManager.ensureRequestValid(request) } throws RequestDataError.RequestExpired
        val viewModel = createViewModel()

        viewModel.submit()

        assertNull(stored)
        assertTrue(broadcasts.isEmpty())
        assertEquals(WCSendStage.Ready, viewModel.uiState.stage)
    }

    @Test
    fun submit_requestExpired_signsNothing() {
        every { sessionManager.startHandling(request) } throws RequestDataError.RequestExpired

        createViewModel().submit()

        assertNothingSigned()
        assertTrue(answers.isEmpty())
    }

    @Test
    fun submit_broadcastFails_reportsUnknownStatusInsteadOfAnError() {
        broadcastError = IOException("connection reset")
        val viewModel = createViewModel()

        viewModel.submit()

        assertEquals(WCSendStage.StatusUnknown, viewModel.uiState.stage)
        assertNull(viewModel.uiState.errorText)
        assertFalse(viewModel.uiState.inProgress)
        assertEquals(recorded, stored)
        assertTrue(answers.isEmpty())
    }

    @Test
    fun submit_broadcastUnconfirmed_reportsUnknownStatusInsteadOfAnError() {
        broadcastError = TransactionMaybeSentException(recorded.txHash, nodeAnswer = null, cause = null)
        val viewModel = createViewModel()

        viewModel.submit()

        assertEquals(WCSendStage.StatusUnknown, viewModel.uiState.stage)
        assertNull(viewModel.uiState.errorText)
        assertEquals(recorded, stored)
        assertTrue(answers.isEmpty())
    }

    @Test
    fun submit_answerFails_isRepeatedAloneAfterReopening() {
        answerError = IOException("no connection")
        val viewModel = createViewModel()
        viewModel.submit()
        assertEquals(WCSendStage.AnswerNotDelivered, viewModel.uiState.stage)
        assertNull(viewModel.uiState.errorText)

        answerError = null
        val reopened = createViewModel()
        assertEquals(WCSendStage.AnswerNotDelivered, reopened.uiState.stage)
        reopened.submit()

        assertEquals(WCSendStage.Completed, reopened.uiState.stage)
        assertEquals(listOf(recorded.txHash, recorded.txHash), answers)
        assertEquals(1, broadcasts.size)
        coVerify(exactly = 0) { rpcApi.transactionByHash(any(), any(), any()) }
        coVerify(exactly = 0) { anyConstructed<SendTransactionServiceEvm>().resend(any()) }
    }

    @Test
    fun submit_whileInProgressOrCompleted_isIgnored() {
        val broadcastReached = CompletableDeferred<Unit>()
        coEvery { anyConstructed<SendTransactionServiceEvm>().send(any()) } coAnswers {
            signAndBroadcast()
            broadcastReached.await()
            mockk()
        }
        val viewModel = createViewModel()
        viewModel.submit()
        assertTrue(viewModel.uiState.inProgress)
        viewModel.submit()

        broadcastReached.complete(Unit)
        assertEquals(WCSendStage.Completed, viewModel.uiState.stage)
        viewModel.submit()

        assertEquals(1, broadcasts.size)
        assertEquals(1, answers.size)
        verify(exactly = 1) { sessionManager.startHandling(request) }
    }

    @Test
    fun submit_requestOfThePreviousVersion_isRefused() {
        every { sentTransactions.isFromPreviousVersion(request) } returns true
        val viewModel = createViewModel()
        assertEquals(WCSendStage.Outdated, viewModel.uiState.stage)

        viewModel.submit()

        assertNothingSigned()
    }

    @Test
    fun submit_recordCannotBeRead_isRefused() {
        every { sentTransactions.find(request) } throws IllegalStateException("closed")
        val viewModel = createViewModel()
        assertEquals(WCSendStage.Checking, viewModel.uiState.stage)

        viewModel.submit()

        assertNothingSigned()
    }
}

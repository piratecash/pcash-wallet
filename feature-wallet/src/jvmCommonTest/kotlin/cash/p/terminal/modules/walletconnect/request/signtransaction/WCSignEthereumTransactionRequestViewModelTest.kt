package cash.p.terminal.modules.walletconnect.request.signtransaction

import androidx.lifecycle.ViewModelStore
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.modules.send.register
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError
import cash.p.terminal.modules.walletconnect.request.sendtransaction.WalletConnectTransaction
import cash.p.terminal.modules.walletconnect.wcRequest
import cash.p.terminal.modules.walletconnect.wcSessionRequest
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.RawTransaction
import io.horizontalsystems.ethereumkit.models.Signature
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import java.math.BigInteger
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test

class WCSignEthereumTransactionRequestViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val evmKitWrapper = mockk<EvmKitWrapper>(relaxed = true) {
        every { evmKit.chain.id } returns 56
        coEvery { signReconciled(any()) } answers {
            firstArg<RawTransaction>() to Signature(27, ByteArray(32) { 1 }, ByteArray(32) { 2 })
        }
    }
    private val sessionManager = mockk<WCSessionManager>(relaxed = true)
    private val viewModelStore = ViewModelStore()

    @Before
    fun setUp() {
        mockkObject(WCDelegate)
        every { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) } returns Unit
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        unmockkObject(WCDelegate)
    }

    @Test
    fun reject_ownRequest_isRejectedThroughTheSessionManager() {
        createViewModel().reject()

        verify(exactly = 1) { sessionManager.reject(request) }
    }

    @Test
    fun sign_validRequest_respondsToOwnRequest() = runTest {
        createViewModel().sign()

        verify(exactly = 1) { WCDelegate.respondPendingRequest(OWN_ID, OWN_TOPIC, any(), any(), any()) }
        verify(exactly = 1) { sessionManager.finishHandling(request) }
    }

    @Test
    fun sign_requestExpired_signsNothing() = runTest {
        every { sessionManager.startHandling(request) } throws RequestDataError.RequestExpired

        assertFailsWith<RequestDataError.RequestExpired> { createViewModel().sign() }

        coVerify(exactly = 0) { evmKitWrapper.signReconciled(any()) }
    }

    @Test
    fun sign_requestExpiresDuringSigning_sendsNoSignature() = runTest {
        every { sessionManager.ensureRequestValid(request) } throws RequestDataError.RequestExpired

        assertFailsWith<RequestDataError.RequestExpired> { createViewModel().sign() }

        verify(exactly = 0) { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
    }

    private fun createViewModel() = WCSignEthereumTransactionRequestViewModel(
        evmKit = evmKitWrapper,
        baseCoinService = mockk(relaxed = true),
        sendEvmTransactionViewItemFactory = mockk(relaxed = true),
        dAppName = "dApp",
        transaction = transaction,
        request = request,
        sessionManager = sessionManager,
        dispatcherProvider = TestDispatcherProvider(dispatcher, TestScope(dispatcher)),
    ).also { viewModelStore.register(it) }

    private companion object {
        const val OWN_TOPIC = "topicA"
        const val OWN_ID = 1L

        val transaction = WalletConnectTransaction(
            from = Address("0x9eed45bd6de84ef8117e41cc35b30e7cd9135d63"),
            to = Address("0x9eed45bd6de84ef8117e41cc35b30e7cd9135d63"),
            nonce = 0,
            gasPrice = 1_000_000_000,
            gasLimit = 21_000,
            maxPriorityFeePerGas = null,
            maxFeePerGas = null,
            value = BigInteger.ONE,
            data = ByteArray(0),
        )
        val request = wcRequest(wcSessionRequest(id = OWN_ID, topic = OWN_TOPIC, method = "eth_signTransaction"))
    }
}

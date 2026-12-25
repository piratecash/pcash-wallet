package cash.p.terminal.modules.walletconnect.request

import androidx.lifecycle.ViewModelStore
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.core.managers.EvmKitManager
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.core.managers.EvmMessageSigning
import cash.p.terminal.modules.send.register
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WCVerifyAlert
import cash.p.terminal.modules.walletconnect.wcRequest
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.core.signer.Signer
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

internal const val TEST_TIMEOUT_MS = 10_000L

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
@OptIn(ExperimentalCoroutinesApi::class)
abstract class WCRequestEvmViewModelTestBase {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        evmViewModels.clear()
        Dispatchers.resetMain()
        unmockkObject(WCDelegate)
        unmockkObject(EvmMessageSigning)
    }
}

// Cleared after every test: a live ViewModel would keep collecting on the reset Main dispatcher.
private val evmViewModels = ViewModelStore()

internal fun clearEvmViewModels() = evmViewModels.clear()

/** Builds a VM whose `allow()` can reach the signing step. */
internal fun viewModelReadyToSign(
    signerMock: Signer,
    request: WCRequest = wcRequest(),
    sessionManager: WCSessionManager = mockk(relaxed = true),
): WCRequestEvmViewModel {
    val evmKitWrapper: EvmKitWrapper = mockk(relaxed = true)
    every { evmKitWrapper.signer } returns signerMock

    val evmKitManager: EvmKitManager = mockk(relaxed = true)
    coEvery { evmKitManager.getEvmKitWrapper(any(), any()) } returns evmKitWrapper

    return viewModelWithKitManager(
        accountManagerWithActiveAccount(), evmKitManager, request = request, sessionManager = sessionManager
    )
}

internal fun viewModelWithKitManager(
    accountManager: IAccountManager,
    evmKitManager: EvmKitManager,
    loadAlert: suspend () -> WCVerifyAlert? = { null },
    request: WCRequest = wcRequest(),
    sessionManager: WCSessionManager = mockk(relaxed = true),
): WCRequestEvmViewModel {
    val evmBlockchainManager: EvmBlockchainManager = mockk(relaxed = true)
    every { evmBlockchainManager.getEvmKitManager(any()) } returns evmKitManager

    val wcManager: WCManager = mockk(relaxed = true)
    every { wcManager.getBlockchainType(any()) } returns BlockchainType.Ethereum
    coEvery { wcManager.getRequestVerifyAlert(any()) } coAnswers { loadAlert() }

    return WCRequestEvmViewModel(
        request = request,
        accountManager = accountManager,
        evmBlockchainManager = evmBlockchainManager,
        wcManager = wcManager,
        sessionManager = sessionManager,
        dispatcherProvider = TestDispatcherProvider(Dispatchers.Unconfined, CoroutineScope(Dispatchers.Unconfined)),
    ).also { evmViewModels.register(it) }
}

internal fun failingKitManager(error: Throwable): EvmKitManager = mockk(relaxed = true) {
    coEvery { getEvmKitWrapper(any(), any()) } throws error
}

internal fun readyKitManager(): EvmKitManager = mockk(relaxed = true) {
    coEvery { getEvmKitWrapper(any(), any()) } returns mockk(relaxed = true)
}

internal fun suspendedKitManager(kit: CompletableDeferred<EvmKitWrapper>): EvmKitManager =
    mockk(relaxed = true) {
        coEvery { getEvmKitWrapper(any(), any()) } coAnswers { kit.await() }
    }

internal fun accountManagerWithActiveAccount(id: String = "owner"): IAccountManager = mockk(relaxed = true) {
    every { activeAccount } returns mockk<Account>(relaxed = true) { every { this@mockk.id } returns id }
}

// A hung call never resumes and ignores cancellation, so blocking on it would hang the suite.
internal fun launchUnconfined(block: suspend () -> Unit) =
    CoroutineScope(Dispatchers.Unconfined).launch { block() }

internal fun WCRequestEvmViewModel.rejectCompletesWithoutSuspending(): Boolean =
    launchUnconfined { reject() }.isCompleted

internal val WCRequestEvmViewModel.status: RequestStatus?
    get() = (sessionRequestUi as? SessionRequestUI.Content)?.status

internal fun signingSucceeds() {
    coEvery { EvmMessageSigning.signPersonalMessage(any(), any()) } returns byteArrayOf(0x01, 0x02, 0x03)
}

// Holds each response's success callback so the test decides when the relay answers.
internal fun deferRespondPendingRequest(): MutableList<() -> Unit> {
    val onSuccess = mutableListOf<() -> Unit>()
    every { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) } answers {
        onSuccess += arg<() -> Unit>(3)
    }
    return onSuccess
}

internal fun deferRejectRequest(): MutableList<() -> Unit> {
    val onSuccess = mutableListOf<() -> Unit>()
    every { WCDelegate.rejectRequest(any(), any(), any(), any()) } answers {
        onSuccess += arg<() -> Unit>(2)
    }
    return onSuccess
}

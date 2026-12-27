package cash.p.terminal.modules.walletconnect.session

import androidx.lifecycle.ViewModelStore
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.modules.send.register
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.wcSession
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import io.horizontalsystems.core.Translator
import io.mockk.CapturingSlot
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before

@OptIn(ExperimentalCoroutinesApi::class)
abstract class WCSessionViewModelTestBase {

    protected val proposal = mockk<Wallet.Model.SessionProposal>(relaxed = true) {
        every { proposerPublicKey } returns KEY
        every { pairingTopic } returns PAIRING_TOPIC
    }
    protected val sessionManager = mockk<WCSessionManager>(relaxed = true)
    protected val wcManager = mockk<WCManager>(relaxed = true)
    protected val connectivityManager = mockk<IConnectivityManager> {
        every { isConnected } returns MutableStateFlow(true)
    }
    protected val account = mockk<Account>(relaxed = true) { every { id } returns OWNER }
    protected val activeAccountState = MutableStateFlow<ActiveAccountState>(ActiveAccountState.ActiveAccount(account))
    protected val accountManager = mockk<IAccountManager> {
        every { activeAccount } returns account
        every { activeAccountStateFlow } returns activeAccountState
    }
    protected val walletEvents = MutableSharedFlow<Wallet.Model>()
    protected val viewModelStore = ViewModelStore()
    protected val eventsScope = CoroutineScope(UnconfinedTestDispatcher())

    protected val shownErrors = mutableListOf<String?>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkObject(WCDelegate, WalletKit, Translator)
        // WalletKit methods may be @JvmStatic, which mockkObject does not intercept.
        mockkStatic(WalletKit::class)
        every { Translator.getString(any()) } returns TRANSLATED
        every { WCDelegate.connectionAvailableEvent } returns MutableStateFlow(true)
        every { WCDelegate.walletEvents } returns walletEvents
        every { WCDelegate.sessionProposalEvent } returns (proposal to mockk(relaxed = true))
        every { WCDelegate.sessionProposalEvent = any() } just runs
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        eventsScope.cancel()
        Dispatchers.resetMain()
        unmockkAll()
    }

    protected fun createViewModel(topic: String? = null) = WCSessionViewModel(
        sessionManager = sessionManager,
        connectivityManager = connectivityManager,
        accountManager = accountManager,
        topic = topic,
        wcManager = wcManager,
    ).also { viewModel ->
        viewModelStore.register(viewModel)
        eventsScope.launch { viewModel.errorEvents.collect { shownErrors += it } }
    }

    protected fun otherProposal() = mockk<Wallet.Model.SessionProposal> {
        every { proposerPublicKey } returns "other-key"
    }

    protected fun showExistingSession() {
        every { sessionManager.sessions } returns listOf(wcSession(SESSION_TOPIC, OWNER))
    }

    protected fun settled(pairingTopic: String, ownerAccountId: String?) = Wallet.Model.SettledSessionResponse.Result(
        wcSession("settled", ownerAccountId, pairingTopic)
    )

    protected fun approveSucceeds(): CapturingSlot<Wallet.Params.SessionApprove> {
        val approval = slot<Wallet.Params.SessionApprove>()
        every { WalletKit.getSessionProposals() } returns listOf(proposal)
        every { WalletKit.generateApprovedNamespaces(any(), any()) } returns emptyMap()
        every { WalletKit.approveSession(capture(approval), any(), any()) } answers {
            secondArg<(Wallet.Params.SessionApprove) -> Unit>().invoke(firstArg())
        }
        return approval
    }

    protected fun verifyContext(validation: Wallet.Model.Validation) = Wallet.Model.VerifyContext(
        id = 1L,
        origin = ORIGIN,
        validation = validation,
        verifyUrl = "",
        isScam = false,
    )

    protected companion object {
        const val KEY = "proposal-key"
        const val PAIRING_TOPIC = "pairing-topic"
        const val OWNER = "owner"
        const val SESSION_TOPIC = "session-topic"
        const val ORIGIN = "https://evil.example"
        const val TRANSLATED = "translated"
    }
}

package cash.p.terminal.shared.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.modules.walletconnect.SupportState
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WCWalletRequestHandler
import cash.p.terminal.modules.walletconnect.WalletConnectAvailability
import cash.p.terminal.modules.walletconnect.WalletConnectEntry
import cash.p.terminal.modules.walletconnect.request.WCRequest
import cash.p.terminal.modules.walletconnect.request.WCRequestDecoder
import cash.p.terminal.modules.walletconnect.request.WCRequestPage
import cash.p.terminal.modules.walletconnect.request.WCRequestTracker
import cash.p.terminal.modules.walletconnect.session.WCSessionPage
import cash.p.terminal.modules.walletconnect.storage.WCSentTransactionStorage
import cash.p.terminal.modules.walletconnect.storage.WalletConnectSentTransaction
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.shared.TestWindowHost
import cash.p.terminal.shared.main.DesktopMainPage
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import io.horizontalsystems.core.DispatcherProvider
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class WalletConnectRequestEffectsTest {
    private val navigation = HSNavigation(NavBackStack<HSPage>(DesktopMainPage()))
    private val activeAccountState = MutableStateFlow<ActiveAccountState>(active(OWNER))
    private val accountManager = mockk<IAccountManager> {
        every { activeAccountStateFlow } returns activeAccountState
        every { activeAccount } answers { (activeAccountState.value as? ActiveAccountState.ActiveAccount)?.account }
    }
    private val sentTransactions = mockk<WCSentTransactionStorage> { every { find(any()) } returns null }
    private val pending = mutableListOf<Wallet.Model.SessionRequest>()
    private val events = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    private val walletEvents = MutableSharedFlow<Wallet.Model>(extraBufferCapacity = 8)
    private val dispatcherProvider =
        TestDispatcherProvider(Dispatchers.Unconfined, CoroutineScope(Dispatchers.Unconfined))
    private var supportState: SupportState = SupportState.Supported
    private var unlocked by mutableStateOf(true)
    private val wcManager = mockk<WCManager> { every { isUnsupportedMethod(any()) } returns false }
    private val sessionManager = WCSessionManager(
        accountManager = accountManager,
        storage = mockk(),
        sentTransactions = sentTransactions,
        router = mockk(),
        requestHandler = WCWalletRequestHandler(mockk(relaxed = true), wcManager, WCRequestDecoder()),
        requestTracker = WCRequestTracker(),
        availability = WalletConnectAvailability(available = true),
        dispatcherProvider = dispatcherProvider,
    )

    @BeforeTest
    fun setUp() {
        mockkObject(WCDelegate, WalletKit)
        // WalletKit methods may be @JvmStatic, which mockkObject does not intercept.
        mockkStatic(WalletKit::class)
        every { WCDelegate.getActiveSessions() } returns listOf(session(OWNER), session(OTHER))
        every { WCDelegate.pendingRequestEvents } returns events
        every { WCDelegate.walletEvents } returns walletEvents
        every { WalletKit.getVerifyContext(any()) } returns mockk()
        every { WalletKit.getPendingListOfSessionRequests(any()) } answers {
            pending.filter { it.topic == firstArg<String>() }
        }
        startKoin {
            modules(
                module {
                    single { accountManager }
                    single { sessionManager }
                    single<DispatcherProvider> { dispatcherProvider }
                    single<WalletConnectEntry> { mockk { every { supportState() } answers { supportState } } }
                }
            )
        }
    }

    @AfterTest
    fun tearDown() {
        WCDelegate.sessionProposalEvent = null
        WCDelegate.sessionRequestEvent = null
        stopKoin()
        unmockkAll()
    }

    @Test
    fun request_arrivedUnderTheLock_isShownOnceAfterTheUnlock() = runComposeUiTest {
        unlocked = false
        showEffects()
        arrive(request(1))
        assertEquals(emptyList(), openedRequests())

        setUnlocked(true)
        assertEquals(listOf(1L), openedRequests())

        closePageAfterItWasSeen()
        setUnlocked(false)
        setUnlocked(true)
        arrive()
        assertEquals(emptyList(), openedRequests(), "the user left it undecided, so only the list shows it")
    }

    @Test
    fun request_arrivedWhileAnotherIsOpen_waitsForItsPageToClose() = runComposeUiTest {
        showEffects()
        arrive(request(1))
        arrive(request(2))
        assertEquals(listOf(1L), openedRequests())

        closePageAfterItWasSeen()

        assertEquals(listOf(2L), openedRequests())
    }

    @Test
    fun request_ofAnotherAccount_isShownOnlyWhenThatAccountBecomesActive() = runComposeUiTest {
        showEffects()
        arrive(request(1, topic = OTHER))
        assertEquals(emptyList(), openedRequests())

        runOnIdle { activeAccountState.value = ActiveAccountState.NotLoaded }
        waitForIdle()
        assertEquals(emptyList(), openedRequests())

        runOnIdle { activeAccountState.value = active(OTHER) }
        waitForIdle()
        assertEquals(listOf(1L), openedRequests())
        assertEquals(OTHER, WCDelegate.sessionRequestEvent?.ownerAccountId)
    }

    @Test
    fun request_expiredOrMaybeSent_isNotShown() = runComposeUiTest {
        every { sentTransactions.find(any()) } answers {
            mockk<WalletConnectSentTransaction>().takeIf { firstArg<WCRequest>().id == 2L }
        }
        showEffects()

        arrive(request(1, expiry = 1), request(2))

        assertEquals(emptyList(), openedRequests())
    }

    @Test
    fun walletConnectNotSupported_nothingIsShownUntilItIs() = runComposeUiTest {
        supportState = SupportState.Unavailable
        showEffects()
        WCDelegate.sessionProposalEvent = proposal() to mockk()
        arrive(request(1))
        assertEquals(1, navigation.backStack.size)

        supportState = SupportState.Supported
        arrive()

        assertEquals(1, openedProposals())
        assertEquals(listOf(1L), openedRequests())
    }

    @Test
    fun proposal_pending_isShownOnceAndANewOneAgain() = runComposeUiTest {
        unlocked = false
        showEffects()
        WCDelegate.sessionProposalEvent = proposal() to mockk()
        setUnlocked(true)
        assertEquals(1, openedProposals())

        runOnIdle { navigation.navigateUp() }
        arrive()
        assertEquals(0, openedProposals())

        WCDelegate.sessionProposalEvent = proposal() to mockk()
        arrive()
        assertEquals(1, openedProposals())
    }

    private fun ComposeUiTest.showEffects() {
        setContent { TestWindowHost { if (unlocked) WalletConnectRequestEffects(navigation) } }
        waitForIdle()
    }

    private fun ComposeUiTest.setUnlocked(value: Boolean) {
        runOnIdle { unlocked = value }
        waitForIdle()
    }

    private fun ComposeUiTest.arrive(vararg requests: Wallet.Model.SessionRequest) {
        runOnIdle {
            pending += requests
            events.tryEmit(Unit)
        }
        waitForIdle()
    }

    /** The page is not composed here, so the test does what its view model does. */
    private fun ComposeUiTest.closePageAfterItWasSeen() {
        runOnIdle {
            sessionManager.onShown(requireNotNull(WCDelegate.sessionRequestEvent))
            navigation.navigateUp()
        }
        waitForIdle()
    }

    private fun openedRequests(): List<Long> {
        val pages = navigation.backStack.count { it is WCRequestPage }
        return if (pages == 0) emptyList() else List(pages) { requireNotNull(WCDelegate.sessionRequestEvent).id }
    }

    private fun openedProposals() = navigation.backStack.count { it is WCSessionPage }

    private fun active(id: String) =
        ActiveAccountState.ActiveAccount(mockk<Account> { every { this@mockk.id } returns id })

    private fun proposal() = mockk<Wallet.Model.SessionProposal>()

    private fun request(id: Long, topic: String = OWNER, expiry: Long? = null) = Wallet.Model.SessionRequest(
        topic = topic,
        chainId = "eip155:1",
        peerMetaData = null,
        request = Wallet.Model.SessionRequest.JSONRPCRequest(id, "personal_sign", """["0x68656c6c6f", "0xAddress"]"""),
        expiry = expiry,
    )

    /** Named after its account, one session each. */
    private fun session(accountId: String) = mockk<Wallet.Model.Session>(relaxed = true) {
        every { topic } returns accountId
        every { ownerAccountId } returns accountId
        every { metaData } returns null
        every { namespaces } returns mapOf(
            "eip155" to Wallet.Model.Namespace.Session(
                chains = listOf("eip155:1"),
                accounts = listOf("eip155:1:0xAddress"),
                methods = listOf("personal_sign"),
                events = emptyList(),
            )
        )
    }

    private companion object {
        const val OWNER = "owner"
        const val OTHER = "other"
    }
}

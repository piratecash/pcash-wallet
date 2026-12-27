package cash.p.terminal.modules.walletconnect

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.modules.walletconnect.request.WCRequest
import cash.p.terminal.modules.walletconnect.request.WCRequestDecoder
import cash.p.terminal.modules.walletconnect.request.WCRequestTracker
import cash.p.terminal.modules.walletconnect.storage.WCSentTransactionStorage
import cash.p.terminal.modules.walletconnect.storage.WalletConnectSentTransaction
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkAll
import io.reactivex.Flowable
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Before

abstract class WCSessionManagerRequestsTestBase {

    protected val dispatcher = StandardTestDispatcher()
    protected val activeAccountState = MutableStateFlow<ActiveAccountState>(active(OWNER))
    protected val accountManager = mockk<IAccountManager> {
        every { activeAccount } answers {
            (activeAccountState.value as? ActiveAccountState.ActiveAccount)?.account
        }
        every { activeAccountStateFlow } returns activeAccountState
        every { accountsDeletedFlowable } returns Flowable.never()
    }
    protected val tracker = WCRequestTracker()
    protected var availability = WalletConnectAvailability(available = true)
    protected val wcManager = mockk<WCManager> { every { isUnsupportedMethod(any()) } returns false }
    protected val pending = mutableListOf<Wallet.Model.SessionRequest>()
    protected val rejected = mutableListOf<Wallet.Model.JsonRpcResponse>()
    protected val recorded = mutableListOf<WalletConnectSentTransaction>()
    protected val sentTransactions = mockk<WCSentTransactionStorage> {
        every { firstStartMillis() } returns 0
        every { getAll(any()) } answers { recorded.filter { it.accountId == firstArg<String>() } }
        every { find(any()) } answers {
            val key = firstArg<WCRequest>().key
            recorded.find { it.topic == key.topic && it.requestId == key.id }
        }
        every { delete(any(), any()) } answers { recorded.removeAll(secondArg<List<WalletConnectSentTransaction>>()) }
    }
    protected val manager = createManager(TestScope(dispatcher))

    @Before
    fun setUp() {
        mockkObject(WCDelegate, WalletKit, Clock.System)
        // WalletKit methods may be @JvmStatic, which mockkObject does not intercept.
        mockkStatic(WalletKit::class)
        every { Clock.System.now() } returns Instant.fromEpochSeconds(NOW)
        every { WCDelegate.getActiveSessions() } returns
            listOf(wcSession("own", OWNER), wcSession("foreign", OTHER), wcSession("ownerless", null))
        every { WCDelegate.respondAutomatically(any(), capture(rejected)) } just runs
        every { WCDelegate.dropPendingProposal() } just runs
        every { WalletKit.getAllSessionsForMigration() } returns emptyList()
        every { WalletKit.getVerifyContext(any()) } returns mockk()
        every { WalletKit.getPendingListOfSessionRequests(any()) } answers {
            pending.filter { it.topic == firstArg<String>() }
        }
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    protected fun createManager(scope: CoroutineScope) = WCSessionManager(
        accountManager = accountManager,
        storage = mockk(),
        sentTransactions = sentTransactions,
        router = mockk(),
        requestHandler = WCWalletRequestHandler(mockk(relaxed = true), wcManager, WCRequestDecoder()),
        requestTracker = tracker,
        availability = availability,
        dispatcherProvider = TestDispatcherProvider(dispatcher, scope),
    )

    protected fun ownRequest(): WCRequest = wcRequest(pending.single(), ownerAccountId = OWNER)

    protected fun request(
        id: Long = 1L,
        topic: String = "own",
        params: String = HELLO_PARAMS,
        chainId: String = "eip155:1",
        expiry: Long? = null,
    ) = wcSessionRequest(id = id, topic = topic, params = params, chainId = chainId, expiry = expiry)

    protected fun active(id: String?) =
        ActiveAccountState.ActiveAccount(id?.let { mockk<Account> { every { this@mockk.id } returns it } })

    protected companion object {
        const val OWNER = "owner"
        const val OTHER = "other"
        const val NOW = 1_000L
    }
}

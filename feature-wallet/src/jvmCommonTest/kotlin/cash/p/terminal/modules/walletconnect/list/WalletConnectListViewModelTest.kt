package cash.p.terminal.modules.walletconnect.list

import androidx.lifecycle.ViewModelStore
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.modules.send.register
import cash.p.terminal.modules.walletconnect.ConnectionLinkResult
import cash.p.terminal.modules.walletconnect.SupportState
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WalletConnectCounters
import cash.p.terminal.modules.walletconnect.WalletConnectEntryImpl
import cash.p.terminal.modules.walletconnect.wcSession
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WalletConnectListViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val wcSessionManager = mockk<WCSessionManager> {
        every { sessions } returns emptyList()
    }
    private val wcManager = mockk<WCManager>()
    private val viewModelStore = ViewModelStore()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkObject(WalletKit)
        mockkStatic(WalletKit::class)
        every { WalletKit.pair(any(), any(), any()) } returns Unit
        every { wcManager.getWalletConnectSupportState() } returns SupportState.Supported
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        unmockkAll()
        Dispatchers.resetMain()
    }

    @Test
    fun init_v2DeepLink_pairsExactlyOnce() {
        val viewModel = createViewModel(DEEP_LINK)

        viewModel.refreshList()

        verify(exactly = 1) { WalletKit.pair(Wallet.Params.Pair(DEEP_LINK), any(), any()) }
    }

    @Test
    fun init_noDeepLink_doesNotPair() {
        createViewModel(deepLinkUri = null)

        verify(exactly = 0) { WalletKit.pair(any(), any(), any()) }
    }

    private fun createViewModel(deepLinkUri: String?) = WalletConnectListViewModel(
        wcSessionManager = wcSessionManager,
        wcManager = wcManager,
        walletConnectEntry = WalletConnectEntryImpl(wcManager, mockk(), mockk()),
        dispatcherProvider = TestDispatcherProvider(dispatcher, TestScope(dispatcher)),
        deepLinkUri = deepLinkUri,
    ).also { viewModelStore.register(it) }

    @Test
    fun setConnectionUri_pairingFailsOrNotALink_showsError() {
        every { WalletKit.pair(any(), any(), any()) } answers {
            thirdArg<(Wallet.Model.Error) -> Unit>().invoke(Wallet.Model.Error(IllegalStateException("expired")))
        }
        val viewModel = createViewModel(deepLinkUri = null)

        listOf(DEEP_LINK, "https://example.com").forEach { uri ->
            viewModel.setConnectionUri(uri)
            assertEquals(WalletConnectListViewModel.ConnectionResult.Error, viewModel.connectionResult)
            viewModel.onRouteHandled()
        }
    }

    @Test
    fun openConnectionLink_accountNotSupported_reportsWhyWithoutPairing() = runTest {
        every { wcManager.getWalletConnectSupportState() } returns SupportState.NotSupported

        val result = WalletConnectEntryImpl(wcManager, mockk(), mockk()).openConnectionLink(DEEP_LINK)

        assertEquals(ConnectionLinkResult.WalletConnectNotSupported(SupportState.NotSupported), result)
        verify(exactly = 0) { WalletKit.pair(any(), any(), any()) }
    }

    @Test
    fun openConnectionLink_otherText_isNotAWalletConnectLink() = runTest {
        val entry = WalletConnectEntryImpl(wcManager, mockk(), mockk())

        assertNull(entry.openConnectionLink("0x9eed45bd6de84ef8117e41cc35b30e7cd9135d63"))
        assertNull(entry.openConnectionLink("ton://transfer/address?text=invoice@2026"))
    }

    @Test
    fun counters_accountSwitchedBeforeTheSync_showNothingOfThePreviousAccount() = runTest {
        val activeAccount = MutableStateFlow<ActiveAccountState>(active("owner"))
        val sessionManager = mockk<WCSessionManager> {
            every { sessionsFlow } returns MutableStateFlow(listOf(wcSession("a", "owner"), wcSession("b", "owner")))
            every { pendingRequestCountFlow } returns MutableStateFlow(3)
        }
        val accountManager = mockk<IAccountManager> { every { activeAccountStateFlow } returns activeAccount }
        val entry = WalletConnectEntryImpl(wcManager, accountManager, sessionManager)

        assertEquals(WalletConnectCounters(sessions = 2, pendingRequests = 3), entry.counters.first())

        listOf(active("other"), active(null), ActiveAccountState.NotLoaded).forEach {
            activeAccount.value = it
            assertEquals(WalletConnectCounters(), entry.counters.first())
        }
    }

    private fun active(id: String?) =
        ActiveAccountState.ActiveAccount(id?.let { mockk<Account> { every { this@mockk.id } returns it } })

    private companion object {
        const val DEEP_LINK = "wc:c51d72@2?relay-protocol=irn&symKey=abc"
    }
}

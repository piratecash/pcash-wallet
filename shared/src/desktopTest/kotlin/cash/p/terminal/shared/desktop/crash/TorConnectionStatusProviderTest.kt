package cash.p.terminal.shared.desktop.crash

import cash.p.terminal.core.ITorManager
import cash.p.terminal.core.tor.TorSettings
import cash.p.terminal.modules.settings.security.tor.TorStatus
import io.mockk.every
import io.mockk.mockk
import io.sentry.IConnectionStatusProvider.ConnectionStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class TorConnectionStatusProviderTest {

    private val torStatus = MutableStateFlow(TorStatus.Connecting)
    private val torManager = mockk<ITorManager> { every { torStatusFlow } returns torStatus }

    @Test
    fun connectionStatus_torOff_isUnknownWhateverTorReports() = runTest(UnconfinedTestDispatcher()) {
        val provider = provider(torEnabled = false)

        provider.follow(torManager, backgroundScope)

        assertEquals(ConnectionStatus.UNKNOWN, provider.connectionStatus)
    }

    @Test
    fun connectionStatus_torOnBeforeItsManagerExists_isDisconnected() {
        assertEquals(ConnectionStatus.DISCONNECTED, provider(torEnabled = true).connectionStatus)
    }

    @Test
    fun follow_torConnectsAndFails_tellsTheObserverEachTime() = runTest(UnconfinedTestDispatcher()) {
        val provider = provider(torEnabled = true)
        val seen = mutableListOf<ConnectionStatus>()
        provider.follow(torManager, backgroundScope)
        provider.addConnectionStatusObserver { seen += it }

        torStatus.value = TorStatus.Connected
        torStatus.value = TorStatus.Failed

        assertEquals(listOf(ConnectionStatus.CONNECTED, ConnectionStatus.DISCONNECTED), seen)
    }

    private fun provider(torEnabled: Boolean) = TorConnectionStatusProvider(
        object : TorSettings {
            override var torEnabled = torEnabled
        }
    )
}

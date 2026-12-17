package cash.p.terminal.modules.multiswap

import cash.p.terminal.manager.IConnectivityManager
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NetworkAvailabilityServiceTest {

    @Test
    fun stateFlow_offlineBeforeAnyEvent_reportsError() {
        val state = service(connected = false).stateFlow.value

        assertFalse(state.networkAvailable)
        assertNotNull(state.error)
    }

    @Test
    fun stateFlow_onlineBeforeAnyEvent_noError() {
        assertNull(service(connected = true).stateFlow.value.error)
    }

    private fun service(connected: Boolean) = NetworkAvailabilityService(
        mockk<IConnectivityManager> {
            every { isConnected } returns MutableStateFlow(connected)
            every { networkAvailabilityFlow } returns MutableSharedFlow()
        }
    )
}

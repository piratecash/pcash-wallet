package cash.p.terminal.modules.walletconnect

import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class WCSessionManagerStartTest : WCSessionManagerRequestsTestBase() {

    @Test
    fun start_twice_syncsWithTheNewStorageAndHandlesEachEventOnce() = runTest(dispatcher) {
        val events = MutableSharedFlow<Wallet.Model>()
        every { WCDelegate.walletEvents } returns events
        val manager = createManager(backgroundScope)
        manager.start()
        runCurrent()
        every { WCDelegate.getActiveSessions() } returns listOf(wcSession("new", OWNER))

        manager.start()
        runCurrent()

        assertEquals(listOf("new"), manager.sessionsFlow.value.map { it.topic })
        verify(exactly = 2) { sentTransactions.firstStartMillis() }

        clearMocks(WalletKit, answers = false)
        events.emit(mockk())
        runCurrent()
        verify(exactly = 1) { WalletKit.getAllSessionsForMigration() }

        activeAccountState.value = active(OTHER)
        runCurrent()
        verify(exactly = 1) { WCDelegate.dropPendingProposal() }
    }
}

package cash.p.terminal.modules.send.offline

import cash.p.terminal.core.HSCaution
import cash.p.terminal.modules.send.SendConfirmationData
import cash.p.terminal.modules.send.SendErrorLowFee
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.testCoinAmountFormatter
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineSignGateTest {

    // region shouldShowOfflineSyncBlocker — blocker on real network loss

    @Test
    fun shouldShowOfflineSyncBlocker_notSupported_returnsFalse() {
        assertFalse(shouldShowOfflineSyncBlocker(false, isConnected = false, sendResult = null))
    }

    @Test
    fun shouldShowOfflineSyncBlocker_supportedOffline_returnsTrue() {
        assertTrue(shouldShowOfflineSyncBlocker(true, isConnected = false, sendResult = null))
    }

    @Test
    fun shouldShowOfflineSyncBlocker_supportedConnected_returnsFalse() {
        // Network present (even while the kit resyncs) → never the offline blocker.
        assertFalse(shouldShowOfflineSyncBlocker(true, isConnected = true, sendResult = null))
    }

    @Test
    fun shouldShowOfflineSyncBlocker_sending_returnsFalse() {
        // A send is in flight: swapping the confirmation screen for the blocker hides its
        // outcome and offers retry / offline-sign buttons that can broadcast a second time.
        assertFalse(
            shouldShowOfflineSyncBlocker(true, isConnected = false, sendResult = SendResult.Sending)
        )
    }

    @Test
    fun shouldShowOfflineSyncBlocker_sendFailed_returnsFalse() {
        // The failure caution and the offline-sign prompt live on the confirmation screen.
        assertFalse(
            shouldShowOfflineSyncBlocker(
                true,
                isConnected = false,
                sendResult = SendResult.Failed(SendErrorLowFee),
            )
        )
    }

    // endregion

    // region isWithinSyncGrace

    @Test
    fun isWithinSyncGrace_neverGood_returnsFalse() {
        assertFalse(isWithinSyncGrace(lastGoodElapsedMs = null, nowElapsedMs = 1000L, graceMs = 500L))
    }

    @Test
    fun isWithinSyncGrace_withinWindow_returnsTrue() {
        assertTrue(isWithinSyncGrace(lastGoodElapsedMs = 1000L, nowElapsedMs = 1400L, graceMs = 500L))
    }

    @Test
    fun isWithinSyncGrace_atBoundary_returnsFalse() {
        assertFalse(isWithinSyncGrace(lastGoodElapsedMs = 1000L, nowElapsedMs = 1500L, graceMs = 500L))
    }

    @Test
    fun isWithinSyncGrace_expired_returnsFalse() {
        assertFalse(isWithinSyncGrace(lastGoodElapsedMs = 1000L, nowElapsedMs = 5000L, graceMs = 500L))
    }

    // endregion

    // region isOfflineRetryInProgress (unchanged)

    @Test
    fun isOfflineRetryInProgress_localRetrying_returnsTrue() {
        assertTrue(
            isOfflineRetryInProgress(retrying = true, syncRetrying = false, isConnected = false, hasAdapterError = true)
        )
    }

    @Test
    fun isOfflineRetryInProgress_syncRetryingConnectedNoError_returnsTrue() {
        assertTrue(
            isOfflineRetryInProgress(retrying = false, syncRetrying = true, isConnected = true, hasAdapterError = false)
        )
    }

    @Test
    fun isOfflineRetryInProgress_syncRetryingButOffline_returnsFalse() {
        assertFalse(
            isOfflineRetryInProgress(
                retrying = false, syncRetrying = true, isConnected = false, hasAdapterError = false
            )
        )
    }

    @Test
    fun isOfflineRetryInProgress_idle_returnsFalse() {
        assertFalse(
            isOfflineRetryInProgress(
                retrying = false, syncRetrying = false, isConnected = true, hasAdapterError = false
            )
        )
    }

    // endregion

    // region offlineSignRouteState

    @Test
    fun offlineSignRouteState_blockedWithCaution_propagatesCanSignAndCaution() {
        val caution = HSCaution(TranslatableString.PlainString("Sapling pool closed"))
        val wallet = mockk<Wallet>(relaxed = true) {
            every { token.blockchain.name } returns "Zcash"
        }
        val viewModel = mockk<OfflineSignCapableViewModel>(relaxed = true) {
            every { this@mockk.wallet } returns wallet
            every { getConfirmationData() } returns mockk<SendConfirmationData>(relaxed = true)
            every { canSignOffline } returns false
            every { offlineSignCaution } returns caution
            every { offlineSignState } returns OfflineSignState.Idle
        }

        val state = viewModel.offlineSignRouteState(testCoinAmountFormatter(mockk(relaxed = true)))

        assertEquals(false, state?.canSign)
        assertEquals(caution, state?.caution)
    }

    @Test
    fun offlineSignRouteState_defaultCapabilities_allowsSigningWithNoCaution() {
        val wallet = mockk<Wallet>(relaxed = true) {
            every { token.blockchain.name } returns "Zcash"
        }
        val viewModel = object : OfflineSignCapableViewModel {
            override val wallet = wallet
            override val coinMaxAllowedDecimals = 8
            override val feeCoinMaxAllowedDecimals = 8
            override val coinRate = null
            override val offlineSigningController = mockk<OfflineSigningController<*>>(relaxed = true)
            override val offlineSignSupported = true
            override val sendResult: SendResult? = null
            override val isSynced = true
            override val hasAdapterError = false
            override val syncRetrying = false
            override val isEffectivelySynced = true
            override fun retryAdapterSync() = Unit
            override fun getConfirmationData() = mockk<SendConfirmationData>(relaxed = true)
            override fun onClickSignOffline(format: OfflineTransactionFormat) = Unit
        }

        val state = viewModel.offlineSignRouteState(testCoinAmountFormatter(mockk(relaxed = true)))

        assertEquals(true, state?.canSign)
        assertNull(state?.caution)
    }

    // endregion
}

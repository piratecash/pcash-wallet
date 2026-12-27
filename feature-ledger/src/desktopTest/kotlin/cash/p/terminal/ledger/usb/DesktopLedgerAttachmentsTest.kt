package cash.p.terminal.ledger.usb

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.ledgerkit.device.LedgerModel
import cash.p.terminal.ledgerkit.transport.DesktopLedgerDevice
import cash.p.terminal.ledgerkit.transport.DesktopOpenedLedger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopLedgerAttachmentsTest {

    @Test
    fun attached_baselineIsSilentAndZeroToOneEmits() = runTest {
        var poll: () -> List<DesktopLedgerDevice> = { emptyList() }
        val emissions = mutableListOf<Unit>()
        val attachments = attachments(this) { poll() }

        val job = launch { attachments.attached.collect { emissions += it } }
        runCurrent()
        assertEquals(0, emissions.size)

        poll = { listOf(device("p1")) }
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(1, emissions.size)
        job.cancel()
    }

    @Test
    fun attached_twoToOneEmits_andOneToTwoDoesNot() = runTest {
        var poll: () -> List<DesktopLedgerDevice> = { listOf(device("p1"), device("p2")) }
        val emissions = mutableListOf<Unit>()
        val attachments = attachments(this) { poll() }

        val job = launch { attachments.attached.collect { emissions += it } }
        runCurrent()
        assertEquals(0, emissions.size)

        poll = { listOf(device("p1")) }
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(1, emissions.size)

        poll = { listOf(device("p1"), device("p2")) }
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(1, emissions.size)
        job.cancel()
    }

    @Test
    fun attached_unchangedRemovedReplugAndTransientErrors() = runTest {
        var poll: () -> List<DesktopLedgerDevice> = { listOf(device("p1")) }
        val emissions = mutableListOf<Unit>()
        val attachments = attachments(this) { poll() }

        val job = launch { attachments.attached.collect { emissions += it } }
        runCurrent()
        assertEquals(0, emissions.size)

        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(0, emissions.size)

        poll = { throw IllegalStateException("transient hid error") }
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(0, emissions.size)

        poll = { listOf(device("p1")) }
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(1, emissions.size)

        poll = { emptyList() }
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(1, emissions.size)

        poll = { listOf(device("p1")) }
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(2, emissions.size)
        job.cancel()
    }

    @Test
    fun attached_initialPollFailsThenSingleDeviceAppears_emitsUnit() = runTest {
        var poll: () -> List<DesktopLedgerDevice> = { throw IllegalStateException("initial hid error") }
        val emissions = mutableListOf<Unit>()
        val attachments = attachments(this) { poll() }

        val job = launch { attachments.attached.collect { emissions += it } }
        runCurrent()
        assertEquals(0, emissions.size)

        poll = { listOf(device("p1")) }
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(1, emissions.size)

        // Steady state after recovery stays silent.
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(1, emissions.size)
        job.cancel()
    }

    private fun attachments(
        scope: TestScope,
        read: () -> List<DesktopLedgerDevice>,
    ) = DesktopLedgerAttachments(
        object : DesktopHidBus {
            override fun attachedDevices(): List<DesktopLedgerDevice> = read()
            override fun openSingle(): DesktopOpenedLedger = error("Not used")
        },
        TestDispatcherProvider(StandardTestDispatcher(scope.testScheduler), scope.backgroundScope),
    )

    private fun device(path: String) = DesktopLedgerDevice(path = path, productId = 0x4011, model = LedgerModel.NanoX)
}

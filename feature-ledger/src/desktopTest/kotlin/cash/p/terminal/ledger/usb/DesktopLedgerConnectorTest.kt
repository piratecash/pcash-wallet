package cash.p.terminal.ledger.usb

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.ledger.domain.LedgerNotFoundException
import cash.p.terminal.ledger.domain.LedgerPresence
import cash.p.terminal.ledgerkit.apdu.LedgerException
import cash.p.terminal.ledgerkit.device.LedgerModel
import cash.p.terminal.ledgerkit.transport.DesktopLedgerDevice
import cash.p.terminal.ledgerkit.transport.DesktopOpenedLedger
import cash.p.terminal.ledgerkit.transport.LedgerHidOpenException
import cash.p.terminal.ledgerkit.transport.LedgerHidOpenException.Reason
import cash.p.terminal.ledgerkit.transport.LedgerTransport
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException.Problem
import cash.p.terminal.wallet.hardware.HardwareVendor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopLedgerConnectorTest {

    @Test
    fun open_singleDevice_updatesModelAndReturnsTransport() = runTest {
        val raw = FakeTransport()
        val connector = connector(
            openSingle = { DesktopOpenedLedger(device("p1", LedgerModel.NanoSPlus), raw) },
        )

        val transport = connector.open()

        assertEquals(LedgerModel.NanoSPlus, connector.model)
        assertEquals(0, raw.closes)
        transport.close()
        assertEquals(1, raw.closes)
    }

    @Test
    fun open_notFound_throwsLedgerNotFound() = runTest {
        val connector = connector(openSingle = { throw LedgerHidOpenException(Reason.NotFound, "missing") })

        assertFailsWith<LedgerNotFoundException> { connector.open() }
    }

    @Test
    fun open_multipleDevices_propagatesMultipleDevices() = runTest {
        val connector = connector(openSingle = { throw LedgerException.MultipleDevices() })

        assertFailsWith<LedgerException.MultipleDevices> { connector.open() }
    }

    @Test
    fun open_accessDenied_throwsOsAccessDeniedForLedger() = runTest {
        val connector = connector(openSingle = { throw LedgerHidOpenException(Reason.AccessDenied, "denied") })

        val error = assertFailsWith<DesktopUsbSetupException> { connector.open() }

        assertEquals(Problem.OsAccessDenied, error.problem)
        assertEquals(HardwareVendor.Ledger, error.vendor)
    }

    @Test
    fun open_busy_throwsClaimedByOtherAppForLedger() = runTest {
        val connector = connector(openSingle = { throw LedgerHidOpenException(Reason.Busy, "busy") })

        val error = assertFailsWith<DesktopUsbSetupException> { connector.open() }

        assertEquals(Problem.ClaimedByOtherApp, error.problem)
        assertEquals(HardwareVendor.Ledger, error.vendor)
    }

    @Test
    fun open_failed_throwsTransportClosed() = runTest {
        val connector = connector(openSingle = { throw LedgerHidOpenException(Reason.Failed, "failed") })

        assertFailsWith<LedgerException.TransportClosed> { connector.open() }
    }

    @Test
    fun presence_reflectsAttachedDeviceCountAndErrors() = runTest {
        var devices: () -> List<DesktopLedgerDevice> = { emptyList() }
        val connector = DesktopLedgerConnector(
            object : DesktopHidBus {
                override fun attachedDevices(): List<DesktopLedgerDevice> = devices()
                override fun openSingle(): DesktopOpenedLedger = error("Not used")
            },
            TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler), backgroundScope),
        )

        assertEquals(LedgerPresence.None, connector.presence)
        assertFalse(connector.isDevicePresent)

        devices = { listOf(device("p1")) }
        assertEquals(LedgerPresence.Single, connector.presence)
        assertTrue(connector.isDevicePresent)

        devices = { listOf(device("p1"), device("p2")) }
        assertEquals(LedgerPresence.Multiple, connector.presence)
        assertFalse(connector.isDevicePresent)

        devices = { throw IllegalStateException("hid error") }
        assertEquals(LedgerPresence.None, connector.presence)
        assertFalse(connector.isDevicePresent)
    }

    @Test
    fun exchange_hidOpenExceptions_mapBusyToSetupAndOthersToTransportClosed() = runTest {
        val busy = assertFailsWith<DesktopUsbSetupException> {
            connector(
                openSingle = {
                    DesktopOpenedLedger(device("p1"), FakeTransport(LedgerHidOpenException(Reason.Busy, "busy")))
                },
            ).open().exchange(byteArrayOf(0))
        }
        assertEquals(Problem.ClaimedByOtherApp, busy.problem)
        assertEquals(HardwareVendor.Ledger, busy.vendor)

        assertFailsWith<LedgerException.TransportClosed> {
            connector(
                openSingle = {
                    DesktopOpenedLedger(device("p1"), FakeTransport(LedgerHidOpenException(Reason.Failed, "io")))
                },
            ).open().exchange(byteArrayOf(0))
        }
    }

    @Test
    fun open_cancelledDuringOpenSingle_closesOpenedHandle() = runTest {
        val ioExecutor = Executors.newSingleThreadExecutor()
        val ioDispatcher = ioExecutor.asCoroutineDispatcher()
        try {
            val enteredOpen = CountDownLatch(1)
            val allowReturn = CountDownLatch(1)
            val raw = FakeTransport()
            val connector = DesktopLedgerConnector(
                object : DesktopHidBus {
                    override fun attachedDevices(): List<DesktopLedgerDevice> = emptyList()
                    override fun openSingle(): DesktopOpenedLedger {
                        enteredOpen.countDown()
                        assertTrue(allowReturn.await(5, TimeUnit.SECONDS))
                        return DesktopOpenedLedger(device("p1"), raw)
                    }
                },
                TestDispatcherProvider(ioDispatcher, backgroundScope),
            )

            val job = launch { connector.open() }
            runCurrent()
            assertTrue(enteredOpen.await(5, TimeUnit.SECONDS))
            job.cancel()
            allowReturn.countDown()
            job.join()

            assertEquals(1, raw.closes)
        } finally {
            ioDispatcher.close()
            ioExecutor.shutdownNow()
        }
    }

    @Test
    fun open_cancelledDuringReturnDispatch_closesOpenedHandle() = runTest {
        val ioExecutor = Executors.newSingleThreadExecutor()
        val ioDispatcher = ioExecutor.asCoroutineDispatcher()
        try {
            val returnedFromOpen = CountDownLatch(1)
            val raw = FakeTransport()
            val callerDispatcher = StandardTestDispatcher(testScheduler)
            val connector = DesktopLedgerConnector(
                object : DesktopHidBus {
                    override fun attachedDevices(): List<DesktopLedgerDevice> = emptyList()
                    override fun openSingle(): DesktopOpenedLedger {
                        returnedFromOpen.countDown()
                        return DesktopOpenedLedger(device("p1"), raw)
                    }
                },
                TestDispatcherProvider(ioDispatcher, backgroundScope),
            )

            val job = launch(callerDispatcher) { connector.open() }
            runCurrent()
            assertTrue(returnedFromOpen.await(5, TimeUnit.SECONDS))
            // Drain the single-thread IO executor so withContext has queued its return dispatch onto callerDispatcher.
            ioExecutor.submit {}.get(5, TimeUnit.SECONDS)
            job.cancel()
            runCurrent()
            job.join()

            assertEquals(1, raw.closes)
        } finally {
            ioDispatcher.close()
            ioExecutor.shutdownNow()
        }
    }

    private fun TestScope.connector(
        attached: () -> List<DesktopLedgerDevice> = { emptyList() },
        openSingle: () -> DesktopOpenedLedger,
    ) = DesktopLedgerConnector(
        object : DesktopHidBus {
            override fun attachedDevices(): List<DesktopLedgerDevice> = attached()
            override fun openSingle(): DesktopOpenedLedger = openSingle()
        },
        TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler), backgroundScope),
    )

    private fun device(path: String, model: LedgerModel = LedgerModel.NanoX) =
        DesktopLedgerDevice(path = path, productId = 0x4011, model = model)

    private class FakeTransport(private val exchangeError: Throwable? = null) : LedgerTransport {
        var closes = 0

        override suspend fun exchange(apdu: ByteArray): ByteArray {
            exchangeError?.let { throw it }
            return byteArrayOf(0x90.toByte(), 0x00)
        }

        override fun close() {
            closes++
        }
    }
}

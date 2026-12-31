package cash.p.terminal.shared.desktop.crash

import cash.p.terminal.core.crash.CrashReportSource
import cash.p.terminal.core.crash.CrashSharingStorage
import cash.p.terminal.shared.desktop.qrscanner.DesktopOs
import com.sun.net.httpserver.HttpServer
import io.sentry.IConnectionStatusProvider
import io.sentry.IConnectionStatusProvider.ConnectionStatus
import io.sentry.IConnectionStatusProvider.IConnectionStatusObserver
import io.sentry.Sentry
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SentryDesktopCrashReporterTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val connection = SwitchedConnection()
    private val received = LinkedBlockingQueue<String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

    @Before
    fun setUp() {
        server.createContext("/") { exchange ->
            received += GZIPInputStream(exchange.requestBody).readBytes().decodeToString()
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        server.start()
    }

    @After
    fun tearDown() {
        Sentry.close()
        server.stop(0)
    }

    @Test
    fun report_connected_tellsWhichSystemItCameFrom() {
        val reporter = reporter()
        reporter.setEnabled(true)

        reporter.report(IllegalStateException("boom"), "")

        val report = nextReport()
        assertTrue("\"name\":\"${DesktopOs.current.reportName}\"" in report, report)
        assertTrue("\"archs\":[\"${System.getProperty("os.arch")}\"]" in report, report)
    }

    @Test
    fun reportName_everySystem_isTheOneTheServerGroupsBy() {
        assertEquals(listOf("macOS", "Windows", "Linux"), REPORTED_SYSTEMS.map { it.reportName })
    }

    @Test
    fun setEnabled_reportLeftByARunWithoutConnection_isSentByTheNextStart() {
        leaveUnsentReport("left behind")
        connection.switchTo(ConnectionStatus.CONNECTED)

        reporter().setEnabled(true)

        assertTrue("left behind" in nextReport())
    }

    @Test
    fun setEnabled_stillNoConnection_sendsTheStoredReportOnlyOnceConnected() {
        leaveUnsentReport("left behind")
        reporter().setEnabled(true)
        Sentry.flush(HANG_LIMIT_MILLIS)
        assertTrue(received.isEmpty())

        connection.switchTo(ConnectionStatus.CONNECTED)

        assertTrue("left behind" in nextReport())
    }

    @Test
    fun setEnabled_off_erasesUnsentReports() {
        leaveUnsentReport("left behind")

        reporter().setEnabled(false)

        assertFalse(reportsDirectory.exists())
    }

    // The SDK's own handler waits up to 15 s before the bounded wait even starts.
    @Test
    fun sendStartFailure_enabled_deliversACrashWithoutTheHandlerOfTheSdk() {
        val originalHandler = Thread.getDefaultUncaughtExceptionHandler()
        val reporter = reporter()
        reporter.setEnabled(true)
        try {
            Thread.setDefaultUncaughtExceptionHandler { _, _ -> error("not expected") }

            assertTrue(reporter.sendStartFailure(IllegalStateException("no start")))
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(originalHandler)
        }

        val report = assertNotNull(received.poll())
        assertTrue("no start" in report && "\"handled\":false" in report, report)
    }

    @Test
    fun sendStartFailure_off_leavesTheErrorToTheCaller() {
        assertFalse(reporter().sendStartFailure(IllegalStateException("no start")))
    }

    private val reportsDirectory get() = File(temporaryFolder.root, "reports")

    /** Ends with the SDK closed, as after the process is gone. */
    private fun leaveUnsentReport(message: String) {
        connection.switchTo(ConnectionStatus.DISCONNECTED)
        val reporter = reporter()
        reporter.setEnabled(true)
        reporter.report(IllegalStateException(message), "")
        Sentry.close()
        assertTrue(received.isEmpty())
    }

    private fun nextReport(): String = assertNotNull(received.poll(HANG_LIMIT_MILLIS, TimeUnit.MILLISECONDS))

    private fun reporter() = SentryDesktopCrashReporter(
        source = CrashReportSource("1.2.3", "45", "test", "desktop", "http://key@127.0.0.1:${server.address.port}/1"),
        storage = AgreedStorage,
        reportsDirectory = reportsDirectory,
        connectionStatus = connection,
    )

    private object AgreedStorage : CrashSharingStorage {
        override val sharingChoice = true
        override val sharedByDefault = false
        override val installationId = "installation"
        override fun saveChoice(enabled: Boolean) = Unit
    }

    private class SwitchedConnection : IConnectionStatusProvider {
        private val observers = CopyOnWriteArraySet<IConnectionStatusObserver>()
        private var status = ConnectionStatus.CONNECTED

        fun switchTo(newStatus: ConnectionStatus) {
            status = newStatus
            observers.forEach { it.onConnectionStatusChanged(newStatus) }
        }

        override fun getConnectionStatus() = status
        override fun getConnectionType(): String? = null
        override fun addConnectionStatusObserver(observer: IConnectionStatusObserver) = observers.add(observer)
        override fun removeConnectionStatusObserver(observer: IConnectionStatusObserver) {
            observers.remove(observer)
        }
        override fun close() = Unit
    }

    private companion object {
        const val HANG_LIMIT_MILLIS = 30_000L
        val REPORTED_SYSTEMS = listOf(DesktopOs.MacOs, DesktopOs.Windows, DesktopOs.Linux)
    }
}

package cash.p.terminal.core.crash

import com.sun.net.httpserver.HttpServer
import io.sentry.IScopes
import io.sentry.ITransportFactory
import io.sentry.Integration
import io.sentry.RequestDetails
import io.sentry.Hint
import io.sentry.Sentry
import io.sentry.SentryEnvelope
import io.sentry.SentryEvent
import io.sentry.SentryOptions
import io.sentry.hints.Cached
import io.sentry.hints.DiskFlushNotification
import io.sentry.transport.ITransport
import io.sentry.transport.RateLimiter
import io.sentry.util.HintUtils
import java.io.Closeable
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SentryCrashReporterTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val transport = RecordingTransport()
    private val storage = SettingsStub()
    private val reportsDirectory by lazy { File(temporaryFolder.root, "reports") }

    @After
    fun tearDown() = Sentry.close()

    @Test
    fun report_enabled_sendsTheErrorWithItsMessageAndTheBuild() {
        val reporter = reporter()
        reporter.setEnabled(true)

        reporter.report(IllegalStateException("boom"), "while syncing")

        val event = transport.events.single()
        assertEquals("boom", event.errorText())
        assertEquals("while syncing", event["extra"]?.jsonObject?.text("message"))
        assertEquals("cash.p.terminal@1.2.3", event.text("release"))
        assertEquals("45", event.text("dist"))
        assertEquals("fdroid", event["tags"]?.jsonObject?.text("distribution"))
    }

    // A native crash is read back from disk on the next start, and the SDK adds nothing of its own to such an event.
    @Test
    fun captureEvent_readFromDisk_tellsTheDistribution() {
        reporter().setEnabled(true)

        Sentry.captureEvent(SentryEvent(), HintUtils.createWithTypeCheckHint(object : Cached {}))

        assertEquals("fdroid", transport.events.single()["tags"]?.jsonObject?.text("distribution"))
    }

    @Test
    fun report_enabled_identifiesOnlyTheInstallation() {
        val reporter = reporter()
        reporter.setEnabled(true)

        reporter.report(IllegalStateException("boom"), "")

        val event = transport.events.single()
        assertEquals(setOf("id"), event["user"]?.jsonObject?.keys)
        assertEquals("first-id", event["user"]?.jsonObject?.text("id"))
        assertNull(event["server_name"])
    }

    @Test
    fun report_notEnabled_sendsNothing() {
        val reporter = reporter()

        reporter.report(IllegalStateException("boom"), "")
        reporter.setEnabled(false)
        reporter.report(IllegalStateException("boom"), "")

        assertTrue(transport.events.isEmpty())
    }

    @Test
    fun setEnabled_offAndOnAfterWipe_sendsAgainUnderANewInstallationId() {
        val reporter = reporter()
        reporter.setEnabled(true)
        reporter.setEnabled(false)
        reporter.report(IllegalStateException("while off"), "")
        storage.installationId = "second-id"
        reporter.setEnabled(true)

        reporter.report(IllegalStateException("boom"), "")

        assertEquals("second-id", transport.events.single()["user"]?.jsonObject?.text("id"))
    }

    @Test
    fun report_tooManyHandledErrors_stopsButStillSendsACrash() {
        val reporter = reporter()
        reporter.setEnabled(true)

        repeat(30) { reporter.report(IllegalStateException("error $it"), "") }
        crash(IllegalStateException("crash"))

        assertEquals(21, transport.events.size)
        assertEquals("crash", transport.events.last().errorText())
    }

    @Test
    fun crash_repeatedOnEveryFrame_stopsAfterTheLimit() {
        reporter().setEnabled(true)

        repeat(15) { crash(IllegalStateException("frame $it")) }

        assertEquals(10, transport.events.size)
    }

    @Test
    fun setEnabled_offAtStart_deletesWhatAnInterruptedShutdownLeft() {
        reportsDirectory.mkdirs()
        File(reportsDirectory, "unsent.envelope").writeText("")

        reporter().setEnabled(false)

        assertFalse(reportsDirectory.exists())
    }

    // Closing the SDK flushes its queue: without the gate the second report would leave after the user said no.
    @Test
    fun setEnabled_offWhileAReportIsBeingSent_doesNotSendTheQueuedOne() {
        val requests = AtomicInteger()
        val firstArrived = CountDownLatch(1)
        val closing = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        server.executor = executor
        server.createContext("/") { exchange ->
            requests.incrementAndGet()
            exchange.requestBody.readBytes()
            firstArrived.countDown()
            closing.await(HANG_LIMIT_SECONDS, TimeUnit.SECONDS)
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        server.start()
        try {
            val reporter = reporter(dsn = "http://key@127.0.0.1:${server.address.port}/1") {
                it.addIntegration(CloseSignal(closing))
            }
            reporter.setEnabled(true)
            reporter.report(IllegalStateException("first"), "")
            assertTrue(firstArrived.await(HANG_LIMIT_SECONDS, TimeUnit.SECONDS))
            reporter.report(IllegalStateException("second"), "")

            reporter.setEnabled(false)

            assertEquals(1, requests.get())
            assertFalse(reportsDirectory.exists())
        } finally {
            server.stop(0)
            executor.shutdown()
        }
    }

    private fun crash(error: Throwable) =
        Thread.getDefaultUncaughtExceptionHandler()?.uncaughtException(Thread.currentThread(), error)

    private fun reporter(
        dsn: String = "http://key@localhost/1",
        adjust: (SentryOptions) -> Unit = { it.setTransportFactory(transport) },
    ) = object : SentryCrashReporter(
        CrashReportSource("1.2.3", "45", "test", "fdroid", dsn),
        storage,
        reportsDirectory,
    ) {
        override fun start() = Sentry.init { options ->
            configure(options)
            adjust(options)
        }
    }

    private fun JsonObject.errorText(): String? =
        get("exception")?.jsonObject?.get("values")?.jsonArray?.first()?.jsonObject?.text("value")

    private fun JsonObject.text(key: String): String? = get(key)?.jsonPrimitive?.content

    private class SettingsStub : CrashSharingStorage {
        override val sharingChoice = true
        override val sharedByDefault = false
        override var installationId = "first-id"
        override fun saveChoice(enabled: Boolean) = Unit
    }

    private class CloseSignal(private val closing: CountDownLatch) : Integration, Closeable {
        override fun register(scopes: IScopes, options: SentryOptions) = Unit
        override fun close() = closing.countDown()
    }

    private class RecordingTransport : ITransportFactory, ITransport {
        val events = mutableListOf<JsonObject>()

        override fun create(options: SentryOptions, requestDetails: RequestDetails): ITransport = this
        override fun send(envelope: SentryEnvelope, hint: Hint) {
            envelope.items.forEach { events += Json.parseToJsonElement(it.data.decodeToString()).jsonObject }
            // Otherwise the SDK holds a crashed thread for 15 s.
            HintUtils.runIfHasType(hint, DiskFlushNotification::class.java) { it.markFlushed() }
        }
        override fun flush(timeoutMillis: Long) = Unit
        override fun getRateLimiter(): RateLimiter? = null
        override fun close(isRestarting: Boolean) = Unit
        override fun close() = Unit
    }

    private companion object {
        const val HANG_LIMIT_SECONDS = 30L
    }
}

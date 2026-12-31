package cash.p.terminal.core.crash

import cash.p.terminal.network.data.CRASHES_DSN
import io.sentry.IConnectionStatusProvider.ConnectionStatus
import io.sentry.Sentry
import io.sentry.SentryEvent
import io.sentry.SentryOptions
import io.sentry.protocol.User
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.Volatile

/** What a build tells about itself in every report. */
data class CrashReportSource(
    val versionName: String,
    val buildNumber: String,
    val environment: String,
    val distribution: String,
    val dsn: String = CRASHES_DSN,
)

/** Reports to our own Crashes server, which speaks the Sentry protocol. */
abstract class SentryCrashReporter(
    private val source: CrashReportSource,
    private val storage: CrashSharingStorage,
    private val reportsDirectory: File,
) : CrashReporter {

    private val handledErrors = AtomicInteger()
    private val crashes = AtomicInteger()

    @Volatile
    private var sendingAllowed = false

    /** Starts the SDK of the platform with options prepared by [configure]. */
    protected abstract fun start()

    override fun setEnabled(enabled: Boolean) {
        // First: closing the SDK flushes its queue, and the closed gate sends that queue to disk instead of the server.
        sendingAllowed = enabled
        if (!enabled) {
            Sentry.close()
            reportsDirectory.deleteRecursively()
        } else if (!Sentry.isEnabled()) {
            start()
        }
    }

    override fun report(error: Throwable, message: String) {
        Sentry.captureException(error) { scope -> scope.setExtra("message", message) }
    }

    protected fun configure(options: SentryOptions) {
        val installationId = storage.installationId
        with(options) {
            dsn = source.dsn
            release = "cash.p.terminal@${source.versionName}"
            dist = source.buildNumber
            environment = source.environment
            cacheDirPath = reportsDirectory.path
            isAttachServerName = false
            isEnableEventSizeLimiting = true
            isEnableAutoSessionTracking = false
            isSendClientReports = false
            setTransportGate {
                sendingAllowed && connectionStatusProvider.connectionStatus != ConnectionStatus.DISCONNECTED
            }
            setBeforeSend { event, _ -> event.takeIf(::isWithinLimit)?.withOurDataOnly(installationId) }
        }
    }

    // A failure repeated on every frame would flood the server; handled ones never use up the room for crashes.
    private fun isWithinLimit(event: SentryEvent): Boolean =
        if (event.isCrashed) {
            crashes.incrementAndGet() <= MAX_CRASHES_PER_LAUNCH
        } else {
            handledErrors.incrementAndGet() <= MAX_HANDLED_ERRORS_PER_LAUNCH
        }

    /** The SDK adds data the user was not told about, and its own installation id outlives a wipe of the app. */
    private fun SentryEvent.withOurDataOnly(installationId: String) = apply {
        // Not in the options: their tags are left out of native crashes, which are read back from disk.
        setTag("distribution", source.distribution)
        user = User().apply { id = installationId }
        contexts.device?.id = null
        contexts.app?.permissions = null
        removeTag("isSideLoaded")
        removeTag("installerStore")
    }

    private companion object {
        const val MAX_HANDLED_ERRORS_PER_LAUNCH = 20
        const val MAX_CRASHES_PER_LAUNCH = 10
    }
}

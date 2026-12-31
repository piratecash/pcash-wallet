package cash.p.terminal.shared.desktop.crash

import cash.p.terminal.core.crash.CrashReportSource
import cash.p.terminal.core.crash.CrashSharingStorage
import cash.p.terminal.core.crash.SentryCrashReporter
import cash.p.terminal.shared.desktop.qrscanner.DesktopOs
import io.sentry.EventProcessor
import io.sentry.Hint
import io.sentry.IConnectionStatusProvider
import io.sentry.SendCachedEnvelopeFireAndForgetIntegration
import io.sentry.SendFireAndForgetEnvelopeSender
import io.sentry.Sentry
import io.sentry.SentryEvent
import io.sentry.SentryLevel
import io.sentry.SentryOptions
import io.sentry.exception.ExceptionMechanismException
import io.sentry.protocol.Device
import io.sentry.protocol.Mechanism
import io.sentry.protocol.OperatingSystem
import java.io.File

class SentryDesktopCrashReporter(
    source: CrashReportSource,
    storage: CrashSharingStorage,
    private val reportsDirectory: File,
    private val connectionStatus: IConnectionStatusProvider,
) : SentryCrashReporter(source, storage, reportsDirectory) {

    override fun start() = Sentry.init({ options -> configureDesktop(options) }, true)

    /**
     * An app that fails on every start would otherwise never deliver the reason: the next start ends before sending it.
     * False when reporting is off.
     */
    fun sendStartFailure(error: Throwable): Boolean {
        if (!Sentry.isEnabled()) return false
        // Not through the handler of the SDK: it has a longer wait of its own.
        val mechanism = Mechanism().apply {
            type = "startup"
            isHandled = false
        }
        val crash = SentryEvent(ExceptionMechanismException(mechanism, error, Thread.currentThread()))
        crash.level = SentryLevel.FATAL
        Sentry.captureEvent(crash)
        Sentry.flush(START_FAILURE_WAIT_MILLIS)
        return true
    }

    private fun configureDesktop(options: SentryOptions) {
        configure(options)
        with(options) {
            connectionStatusProvider = connectionStatus
            connectionTimeoutMillis = CONNECTION_TIMEOUT_MILLIS
            isPrintUncaughtStackTrace = true
            // The hook keeps a closed app running for seconds; what is not sent yet is on disk and leaves next time.
            isEnableShutdownHook = false
            addEventProcessor(DesktopSystemInfo)
            // The JVM SDK stores unsent reports but, unlike the Android one, never sends them later.
            addIntegration(
                SendCachedEnvelopeFireAndForgetIntegration(SendFireAndForgetEnvelopeSender { cacheDirPath })
            )
        }
    }

    /** The JVM SDK does not tell which system it runs on. */
    private object DesktopSystemInfo : EventProcessor {
        override fun process(event: SentryEvent, hint: Hint): SentryEvent = event.apply {
            contexts.setOperatingSystem(OperatingSystem().apply {
                name = DesktopOs.current.reportName
                version = System.getProperty("os.version")
            })
            contexts.setDevice(Device().apply { archs = arrayOf(System.getProperty("os.arch")) })
        }
    }

    private companion object {
        const val START_FAILURE_WAIT_MILLIS = 5_000L

        // Below the 15 s the SDK waits for a stored report: only a send that failed by then keeps its file.
        const val CONNECTION_TIMEOUT_MILLIS = 7_000
    }
}

internal val DesktopOs.reportName: String
    get() = when (this) {
        DesktopOs.MacOs -> "macOS"
        DesktopOs.Windows -> "Windows"
        DesktopOs.Linux -> "Linux"
    }

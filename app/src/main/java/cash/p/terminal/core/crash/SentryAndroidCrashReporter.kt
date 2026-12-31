package cash.p.terminal.core.crash

import android.content.Context
import cash.p.terminal.BuildConfig
import io.sentry.android.core.SentryAndroid
import java.io.File

internal class SentryAndroidCrashReporter(
    private val context: Context,
    storage: CrashSharingStorage,
) : SentryCrashReporter(
    source = CrashReportSource(
        versionName = BuildConfig.VERSION_NAME,
        buildNumber = BuildConfig.VERSION_CODE.toString(),
        environment = BuildConfig.BUILD_TYPE,
        distribution = DistributionCrashReporting.NAME,
    ),
    storage = storage,
    reportsDirectory = File(context.cacheDir, "sentry"),
) {
    override fun start() = SentryAndroid.init(context) { options ->
        configure(options)
        with(options) {
            isEnableRootCheck = false
            isEnableUserInteractionBreadcrumbs = false
            isEnableNetworkEventBreadcrumbs = false
            isEnableSystemEventBreadcrumbs = false
            isEnableFramesTracking = false
            isEnableAutoActivityLifecycleTracing = false
        }
    }
}

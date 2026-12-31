package cash.p.terminal.core.crash

import androidx.preference.PreferenceManager
import cash.p.terminal.BuildConfig
import io.horizontalsystems.core.CoreApp

// Not in Koin alone: crashes while Koin starts, or when it never does, have to be reported too.
internal val appCrashSharingStorage by lazy {
    AndroidCrashSharingStorage(PreferenceManager.getDefaultSharedPreferences(CoreApp.instance))
}

internal val appCrashReporters by lazy { CrashReporters(crashReportersOfThisBuild()) }

private fun crashReportersOfThisBuild(): List<CrashReporter> = when {
    // The disposable profile sandbox reuses the production Firebase app_id: its crashes must not reach production.
    BuildConfig.BASELINE_PROFILE_MODE -> emptyList()
    BuildConfig.DEBUG -> DistributionCrashReporting.storeReporters
    // Sentry last: it can take seconds to stop, and the others must not keep collecting meanwhile.
    else -> DistributionCrashReporting.storeReporters +
        SentryAndroidCrashReporter(CoreApp.instance, appCrashSharingStorage)
}

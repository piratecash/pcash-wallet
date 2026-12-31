package cash.p.terminal.core.crash

import com.google.firebase.crashlytics.FirebaseCrashlytics

internal object CrashlyticsCrashReporter : CrashReporter {

    override fun setEnabled(enabled: Boolean) {
        FirebaseCrashlytics.getInstance().isCrashlyticsCollectionEnabled = enabled
    }

    override fun report(error: Throwable, message: String) {
        FirebaseCrashlytics.getInstance().apply {
            log(message)
            recordException(error)
        }
    }
}

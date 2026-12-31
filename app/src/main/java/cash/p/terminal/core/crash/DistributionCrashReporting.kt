package cash.p.terminal.core.crash

/** What differs between distributions; the f-droid branch has its own version of this file. */
internal object DistributionCrashReporting {
    const val NAME = "google"
    const val SHARED_BY_DEFAULT = true
    val storeReporters: List<CrashReporter> = listOf(CrashlyticsCrashReporter)
}

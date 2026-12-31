package cash.p.terminal.core.crash

import co.touchlab.kermit.Logger
import kotlin.concurrent.Volatile

/** Every crash service of this build behind one contract; a failing service does not stop the others. */
class CrashReporters(private val reporters: List<CrashReporter>) : CrashReporter {

    private val logger = Logger.withTag("CrashReporters")

    /** False in builds that send nothing anywhere: they show neither the question nor the switch. */
    val isAvailable: Boolean
        get() = reporters.isNotEmpty()

    @Volatile
    var isEnabled = false
        private set

    override fun setEnabled(enabled: Boolean) {
        isEnabled = enabled
        forEachReporter { it.setEnabled(enabled) }
    }

    override fun report(error: Throwable, message: String) {
        logger.e(error) { message }
        forEachReporter { it.report(error, message) }
    }

    // Throwable: a service that fails to load its native part must not take the app down.
    private fun forEachReporter(action: (CrashReporter) -> Unit) = reporters.forEach { reporter ->
        try {
            action(reporter)
        } catch (e: Throwable) {
            logger.e(e) { "${reporter::class.simpleName} failed" }
        }
    }
}

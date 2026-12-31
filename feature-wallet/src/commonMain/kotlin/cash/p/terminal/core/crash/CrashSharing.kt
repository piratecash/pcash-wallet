package cash.p.terminal.core.crash

import io.horizontalsystems.core.DispatcherProvider
import kotlin.concurrent.Volatile
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The user's choice and the services that follow it. */
class CrashSharing(
    private val storage: CrashSharingStorage,
    private val reporters: CrashReporters,
    private val dispatcherProvider: DispatcherProvider,
) {
    // Stopping a service can take seconds, so changes run one after another and the last press wins.
    private val serialDispatcher = dispatcherProvider.io.limitedParallelism(1)

    // An answer that could not be stored still counts until the next start, or the question would come back at once.
    @Volatile
    private var isAnswered = false

    /** `null` when this build collects nothing. */
    val shared: Boolean?
        get() = storage.isSharing.takeIf { reporters.isAvailable }

    val needsAnswer: Boolean
        get() = !isAnswered && reporters.isAvailable && storage.sharingChoice == null && !storage.sharedByDefault

    /** Throws when the choice could not be stored; the services are off then, whatever [enabled] was. */
    fun set(enabled: Boolean) {
        isAnswered = true
        if (!enabled) launchChange { reporters.setEnabled(false) }
        storage.saveChoice(enabled)
        if (enabled) launchChange { reporters.setEnabled(true) }
    }

    /** Call after the stored settings were erased: a session that was not sharing stays off. */
    fun reset(): Job {
        isAnswered = false
        return launchChange {
            val wasEnabled = reporters.isEnabled
            reporters.setEnabled(false)
            if (wasEnabled && storage.isSharing) reporters.setEnabled(true)
        }
    }

    private fun launchChange(change: () -> Unit): Job =
        dispatcherProvider.applicationScope.launch(serialDispatcher) { change() }
}

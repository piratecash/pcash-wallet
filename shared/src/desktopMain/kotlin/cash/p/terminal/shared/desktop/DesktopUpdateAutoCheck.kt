package cash.p.terminal.shared.desktop

import cash.p.terminal.modules.softwareupdate.AppUpdateChecker
import io.horizontalsystems.core.AppForegroundState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.hours

/** Not tied to focus changes: they are too rare in a window left open and too frequent after a failed check. */
class DesktopUpdateAutoCheck(
    private val foregroundState: AppForegroundState,
    private val appUpdateChecker: AppUpdateChecker,
) {
    fun start(scope: CoroutineScope): Job = scope.launch {
        while (true) {
            foregroundState.inForeground.first { it }
            appUpdateChecker.checkIfNeeded()
            delay(1.hours)
        }
    }
}

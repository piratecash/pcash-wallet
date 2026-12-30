package cash.p.terminal.shared.desktop

import cash.p.terminal.core.managers.FeatureFlagsRepository
import io.horizontalsystems.core.AppForegroundState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.hours

/** At launch, on every return to the window, and hourly for a window left in front for days. */
class DesktopFeatureFlagsRefresh(
    private val foregroundState: AppForegroundState,
    private val featureFlagsRepository: FeatureFlagsRepository,
) {
    fun start(scope: CoroutineScope): Job = scope.launch {
        foregroundState.inForeground.collectLatest { inForeground ->
            while (inForeground) {
                featureFlagsRepository.refreshIfNeeded()
                delay(1.hours)
            }
        }
    }
}

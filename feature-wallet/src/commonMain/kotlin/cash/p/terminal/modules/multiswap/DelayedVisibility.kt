package cash.p.terminal.modules.multiswap

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Shows only what lasts longer than [showAfterMs] and keeps it for at least [minVisibleMs], so it never flickers. */
fun Flow<Boolean>.delayedVisibility(showAfterMs: Long, minVisibleMs: Long): Flow<Boolean> = channelFlow {
    val scope = this
    var visible = false
    var minimumShown: Job? = null
    var pending: Job? = null
    distinctUntilChanged().collect { active ->
        pending?.cancel()
        pending = launch {
            if (active && !visible) {
                delay(showAfterMs)
                visible = true
                minimumShown = scope.launch { delay(minVisibleMs) }
                send(true)
            } else if (!active && visible) {
                minimumShown?.join()
                visible = false
                send(false)
            }
        }
    }
}

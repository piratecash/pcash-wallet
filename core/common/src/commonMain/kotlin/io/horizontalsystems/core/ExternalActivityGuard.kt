package io.horizontalsystems.core

import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

@OptIn(ExperimentalAtomicApi::class)
class ExternalActivityGuard {

    private sealed interface State {
        data object Idle : State
        data class Pending(val startedAtMillis: Long) : State
        data class AwaitingReturn(val startedAtMillis: Long) : State
    }

    private val state = AtomicReference<State>(State.Idle)

    fun markExternalActivityLaunch(nowMillis: Long = elapsedRealtimeMillis()) {
        state.store(State.Pending(nowMillis))
    }

    fun cancelExternalActivityLaunch() {
        while (true) {
            val current = state.load()
            if (current !is State.Pending) return
            if (state.compareAndSet(current, State.Idle)) return
        }
    }

    inline fun <T> runExternalActivity(launch: () -> T): T =
        runExternalActivity(nowMillis = elapsedRealtimeMillis(), launch = launch)

    inline fun <T> runExternalActivity(
        nowMillis: Long,
        launch: () -> T,
    ): T {
        markExternalActivityLaunch(nowMillis)
        return try {
            launch()
        } catch (e: RuntimeException) {
            cancelExternalActivityLaunch()
            throw e
        }
    }

    fun onEnterBackground(nowMillis: Long = elapsedRealtimeMillis()): Boolean {
        while (true) {
            val current = state.load()
            val next = if (current is State.Pending && withinGracePeriod(current.startedAtMillis, nowMillis)) {
                State.AwaitingReturn(current.startedAtMillis)
            } else {
                State.Idle
            }
            if (state.compareAndSet(current, next)) {
                return next is State.AwaitingReturn
            }
        }
    }

    fun onWillEnterForeground(nowMillis: Long = elapsedRealtimeMillis()): Boolean {
        return when (val previous = state.exchange(State.Idle)) {
            is State.AwaitingReturn -> withinGracePeriod(previous.startedAtMillis, nowMillis)
            is State.Pending, State.Idle -> true
        }
    }

    fun clear() {
        state.store(State.Idle)
    }

    private fun withinGracePeriod(startedAtMillis: Long, nowMillis: Long): Boolean =
        nowMillis - startedAtMillis in 0 until GRACE_PERIOD_MS

    companion object {
        const val GRACE_PERIOD_MS = 60_000L
    }
}

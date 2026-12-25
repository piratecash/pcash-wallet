package io.horizontalsystems.core

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class BackgroundManager(application: Application) : Application.ActivityLifecycleCallbacks, IBackgroundManager {

    private val scope = CoroutineScope(Executors.newFixedThreadPool(2).asCoroutineDispatcher())
    private val _stateFlow: MutableStateFlow<BackgroundManagerState> = MutableStateFlow(BackgroundManagerState.Unknown)
    override val stateFlow: StateFlow<BackgroundManagerState>
        get() = _stateFlow

    private val _foregroundEpoch = MutableStateFlow(0)

    /** Raised synchronously with [foregroundActivityCount], so it never lags [inForeground]. */
    override val foregroundEpoch: StateFlow<Int>
        get() = _foregroundEpoch

    var onBeforeEnterBackground: (() -> Unit)? = null

    private val onBeforeEnterBackgroundListeners = CopyOnWriteArrayList<() -> Unit>()

    fun addOnBeforeEnterBackgroundListener(listener: () -> Unit) {
        onBeforeEnterBackgroundListeners.add(listener)
    }

    init {
        application.registerActivityLifecycleCallbacks(this)
    }

    @Volatile
    private var lastResumedActivity: WeakReference<AppCompatActivity>? = null

    val currentActivity: AppCompatActivity?
        get() = lastResumedActivity?.get()?.takeIf { !it.isDestroyed }

    private var foregroundActivityCount: Int = 0

    override val inForeground: Boolean
        @Synchronized get() = foregroundActivityCount > 0
    private var aliveActivityCount: Int = 0

    @Synchronized
    override fun onActivityStarted(activity: Activity) {
        if (foregroundActivityCount == 0) {
            _foregroundEpoch.value++
            scope.launch {
                _stateFlow.emit(BackgroundManagerState.EnterForeground)
            }
        }
        foregroundActivityCount++
    }

    @Synchronized
    override fun onActivityStopped(activity: Activity) {
        foregroundActivityCount--

        if (foregroundActivityCount == 0) {
            //App is in background
            // Run synchronously so a rapid foreground return cannot race card-session relock.
            onBeforeEnterBackgroundListeners.forEach { it() }
            scope.launch {
                onBeforeEnterBackground?.invoke()
                _stateFlow.emit(BackgroundManagerState.EnterBackground)
            }
        }
    }

    @Synchronized
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        aliveActivityCount++
    }

    @Synchronized
    override fun onActivityDestroyed(activity: Activity) {
        aliveActivityCount--

        if (aliveActivityCount == 0) {
            scope.launch {
                _stateFlow.emit(BackgroundManagerState.AllActivitiesDestroyed)
            }
        }

        if (lastResumedActivity?.get() === activity) {
            lastResumedActivity = null
        }
    }

    override fun onActivityPaused(p0: Activity) = Unit

    override fun onActivityResumed(activity: Activity) {
        lastResumedActivity = (activity as? AppCompatActivity)?.let { WeakReference(it) }
    }

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

}

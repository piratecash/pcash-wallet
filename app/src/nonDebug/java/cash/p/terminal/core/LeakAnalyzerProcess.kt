package cash.p.terminal.core

import android.app.Application

/** LeakCanary is a debug-only dependency: other builds have no analyzer process. */
fun Application.isLeakAnalyzerProcess(): Boolean = false

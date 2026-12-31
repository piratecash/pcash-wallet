package cash.p.terminal.core

import cash.p.terminal.core.crash.appCrashReporters

fun logError(t: Throwable, message: String) = appCrashReporters.report(t, message)

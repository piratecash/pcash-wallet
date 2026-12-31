package cash.p.terminal.core.crash

import cash.p.terminal.core.NonFatalReporter

/** A service that receives crashes and handled errors; [setEnabled] passes it the user's choice. */
interface CrashReporter : NonFatalReporter {
    fun setEnabled(enabled: Boolean)
}

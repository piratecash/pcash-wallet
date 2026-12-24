package cash.p.terminal.modules.softwareupdate.domain

import kotlin.time.Clock

interface TimeProvider {
    fun now(): Long
}

class SystemTimeProvider : TimeProvider {
    override fun now(): Long = Clock.System.now().toEpochMilliseconds()
}

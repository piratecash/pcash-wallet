package cash.p.terminal.core.managers

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serializes level changes that load accounts, so a background load cannot interleave with an unlock. */
class UserLevelChangeLock {
    private val mutex = Mutex()

    suspend fun <T> withLock(block: suspend () -> T): T = mutex.withLock { block() }
}

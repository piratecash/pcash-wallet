package cash.p.terminal.modules.market.home

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Holds back per-row requests so that a long list does not open dozens of connections at once. */
internal class RequestLimiter(maxConcurrent: Int = MAX_CONCURRENT) {
    private val semaphore = Semaphore(maxConcurrent)

    suspend fun <T> run(block: suspend () -> T): T = semaphore.withPermit { block() }

    companion object {
        const val MAX_CONCURRENT = 4
    }
}

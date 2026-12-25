package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Runs [block] and reports its failure as a value; cancellation is never swallowed. */
internal suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}.also {
    // A superseded load must not publish an answer or an error that arrived after its cancellation.
    currentCoroutineContext().ensureActive()
}

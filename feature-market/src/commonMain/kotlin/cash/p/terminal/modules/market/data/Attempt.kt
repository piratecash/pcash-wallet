package cash.p.terminal.modules.market.data

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException

/** Failure of a request as a value; a cancellation still goes through. */
internal inline fun <T> Logger.attempt(message: String, block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    // The throwable stays out: a network error message carries the request URL with its query.
    w { "$message: ${e::class.simpleName}" }
    Result.failure(e)
}

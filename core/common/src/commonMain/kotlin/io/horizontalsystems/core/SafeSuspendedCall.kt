package io.horizontalsystems.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object SafeSuspendedCall {

    /**
     * Executes a suspend function with handling exception, temporarily replacing the global exception handler.
     */
    @OptIn(ExperimentalAtomicApi::class)
    suspend fun <T> executeSuspendable(
        libraryCall: suspend () -> T
    ): T = suspendCancellableCoroutine { continuation ->

        val originalHandler = Thread.getDefaultUncaughtExceptionHandler()
        val isCompleted = AtomicBoolean(false)
        fun completeOnce(resume: () -> Unit) {
            if (isCompleted.load()) return
            // Before the flag: whoever finds the call completed must find the handler restored too
            Thread.setDefaultUncaughtExceptionHandler(originalHandler)
            if (isCompleted.compareAndSet(expectedValue = false, newValue = true)) resume()
        }

        // Temporary replace exception handler
        Thread.setDefaultUncaughtExceptionHandler { _, exception ->
            completeOnce { continuation.resumeWithException(exception) }
        }

        // Run library call in a separate coroutine
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val result = libraryCall()
                completeOnce { continuation.resume(result) }
            } catch (e: Exception) {
                completeOnce { continuation.resumeWithException(e) }
            }
        }

        // Handle coroutine cancellation
        continuation.invokeOnCancellation {
            completeOnce {}
        }
    }
}

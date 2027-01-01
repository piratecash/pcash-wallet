package io.horizontalsystems.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import kotlin.concurrent.thread

class SafeSuspendedCallTest {

    private val originalHandler = Thread.getDefaultUncaughtExceptionHandler()
    private val appHandler = Thread.UncaughtExceptionHandler { _, _ -> }

    @Before
    fun setUp() = Thread.setDefaultUncaughtExceptionHandler(appHandler)

    @After
    fun tearDown() = Thread.setDefaultUncaughtExceptionHandler(originalHandler)

    @Test
    fun executeSuspendable_callSucceeds_returnsResultAndRestoresHandler() = runTest {
        assertEquals("hash", SafeSuspendedCall.executeSuspendable { "hash" })

        assertSame(appHandler, Thread.getDefaultUncaughtExceptionHandler())
    }

    @Test
    fun executeSuspendable_callThrows_rethrowsAndRestoresHandler() = runTest {
        val result = runCatching { SafeSuspendedCall.executeSuspendable<String> { error("rejected") } }

        assertEquals("rejected", result.exceptionOrNull()?.message)
        assertSame(appHandler, Thread.getDefaultUncaughtExceptionHandler())
    }

    @Test
    fun executeSuspendable_libraryThreadCrashes_throwsItsExceptionAndRestoresHandler() = runTest {
        val result = runCatching {
            SafeSuspendedCall.executeSuspendable<String> {
                thread { error("library crashed") }
                awaitCancellation()
            }
        }

        assertEquals("library crashed", result.exceptionOrNull()?.message)
        assertSame(appHandler, Thread.getDefaultUncaughtExceptionHandler())
    }

    @Test
    fun executeSuspendable_callerCancelled_restoresHandlerAtOnceWithoutTheLibrary() = runTest {
        val started = CompletableDeferred<Unit>()
        val libraryEnd = CompletableDeferred<Unit>()
        val caller = launch {
            SafeSuspendedCall.executeSuspendable {
                started.complete(Unit)
                libraryEnd.await()
            }
        }
        started.await()

        caller.cancel()

        assertSame(appHandler, Thread.getDefaultUncaughtExceptionHandler())
        caller.join()
        libraryEnd.complete(Unit)
    }
}

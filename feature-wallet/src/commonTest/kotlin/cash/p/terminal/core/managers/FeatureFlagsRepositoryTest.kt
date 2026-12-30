package cash.p.terminal.core.managers

import cash.p.terminal.core.FeatureFlagsStorage
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.modules.softwareupdate.domain.TimeProvider
import cash.p.terminal.network.data.entity.BackendResponseError
import cash.p.terminal.network.data.entity.BackendResponseException
import cash.p.terminal.network.pirate.api.FeatureFlagsApi
import cash.p.terminal.network.pirate.data.entity.FeatureFlags
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.time.Duration.Companion.hours

@OptIn(ExperimentalCoroutinesApi::class)
class FeatureFlagsRepositoryTest {

    private val storage = object : FeatureFlagsStorage {
        override var featureFlags: String? = null
        override var featureFlagsUpdatedAt = 0L
    }
    private var now = 1_800_000_000_000L
    private var requests = 0
    private var answer: suspend () -> String = { MARKETS_OFF }
    private val api = mockk<FeatureFlagsApi> {
        coEvery { getFeatureFlags() } coAnswers {
            requests++
            answer()
        }
    }

    @Test
    fun flags_nothingStored_areTheDefaults() = runTest {
        assertEquals(FeatureFlags(), repository().flags.value)
    }

    @Test
    fun flags_storedAnswer_isInForceBeforeAnyRequest() = runTest {
        storage.featureFlags = MARKETS_OFF

        assertFalse(repository().flags.value.markets.enabled)
        assertEquals(0, requests)
    }

    @Test
    fun flags_freshStoredAnswerUnreadable_areTheDefaultsUntilTheNextRequest() = runTest {
        storage.featureFlags = "{broken"
        storage.featureFlagsUpdatedAt = now
        val repository = repository()
        assertEquals(FeatureFlags(), repository.flags.value)

        repository.refreshIfNeeded()

        assertFalse(repository.flags.value.markets.enabled)
    }

    @Test
    fun refreshIfNeeded_success_publishesAndStoresTheAnswer() = runTest {
        val repository = repository()

        repository.refreshIfNeeded()

        assertFalse(repository.flags.value.markets.enabled)
        assertEquals(MARKETS_OFF, storage.featureFlags)
        assertEquals(now, storage.featureFlagsUpdatedAt)
    }

    @Test
    fun refreshIfNeeded_nullPauseDate_staysNullAfterARestart() = runTest {
        answer = { """{"sdk":{"zcash":{"sapling_pause_date":null}}}""" }

        repository().refreshIfNeeded()

        assertNull(repository().flags.value.sdk.zcash.saplingPauseDate)
    }

    @Test
    fun refreshIfNeeded_failedOrUnreadableAnswer_keepsTheLastOneAndAsksAgain() = runTest {
        val repository = repository()
        repository.refreshIfNeeded()
        val updatedAt = now
        now += 13.hours.inWholeMilliseconds
        val failures = listOf<suspend () -> String>(
            { throw IOException("offline") },
            { throw BackendResponseException(BackendResponseError(message = "Not Found")) },
            { "<html>Sign in</html>" },
            { "[]" },
            { """{"markets":{"enabled":42}}""" },
        )

        failures.forEach {
            answer = it
            repository.refreshIfNeeded()

            assertFalse(repository.flags.value.markets.enabled)
            assertEquals(MARKETS_OFF, storage.featureFlags)
            assertEquals(updatedAt, storage.featureFlagsUpdatedAt)
        }
        assertEquals(1 + failures.size, requests)

        answer = { "{}" }
        repository.refreshIfNeeded()
        assertTrue(repository.flags.value.markets.enabled)
    }

    @Test
    fun refreshIfNeeded_afterASuccess_asksAgainOnlyInTwelveHours() = runTest {
        val repository = repository()
        repository.refreshIfNeeded()

        now += 11.hours.inWholeMilliseconds
        repository.refreshIfNeeded()
        assertEquals(1, requests)

        now += 1.hours.inWholeMilliseconds
        repository.refreshIfNeeded()
        assertEquals(2, requests)
    }

    @Test
    fun refreshIfNeeded_clockMovedBack_asksAgain() = runTest {
        val repository = repository()
        repository.refreshIfNeeded()

        now -= 48.hours.inWholeMilliseconds
        repository.refreshIfNeeded()

        assertEquals(2, requests)
    }

    @Test
    fun refreshIfNeeded_requestStillRunning_isNotRepeated() = runTest {
        val gate = CompletableDeferred<Unit>()
        answer = { gate.await(); throw IOException("offline") }
        val repository = repository()

        repeat(3) { repository.refreshIfNeeded() }
        gate.complete(Unit)

        assertEquals(1, requests)
    }

    private fun TestScope.repository() = FeatureFlagsRepository(
        api = api,
        storage = storage,
        timeProvider = object : TimeProvider {
            override fun now() = this@FeatureFlagsRepositoryTest.now
        },
        dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler), unconfinedScope()),
    )

    private fun TestScope.unconfinedScope() =
        CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))

    private companion object {
        const val MARKETS_OFF = """{"markets":{"enabled":false}}"""
    }
}

package cash.p.terminal.core.managers

import cash.p.terminal.core.FeatureFlagsStorage
import cash.p.terminal.modules.softwareupdate.domain.TimeProvider
import cash.p.terminal.network.pirate.api.FeatureFlagsApi
import cash.p.terminal.network.pirate.data.entity.FeatureFlags
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlin.time.Duration.Companion.hours

/** Switches set on the server. The last good answer stays in force until the next good one, also after a restart. */
class FeatureFlagsRepository(
    private val api: FeatureFlagsApi,
    private val storage: FeatureFlagsStorage,
    private val timeProvider: TimeProvider,
    private val dispatcherProvider: DispatcherProvider,
) {
    private val refreshMutex = Mutex()
    private val _flags = MutableStateFlow(loadStored() ?: FeatureFlags())
    val flags: StateFlow<FeatureFlags> = _flags.asStateFlow()

    /** Asks the server at most every 12 hours after a success; a failure is repeated by the next call. */
    fun refreshIfNeeded() {
        dispatcherProvider.applicationScope.launch {
            if (!refreshMutex.tryLock()) return@launch
            try {
                if (!isFresh()) refresh()
            } finally {
                refreshMutex.unlock()
            }
        }
    }

    // A timestamp from the future is a clock moved back, not a fresh answer.
    private fun isFresh(): Boolean =
        timeProvider.now() - storage.featureFlagsUpdatedAt in 0 until REFRESH_INTERVAL_MS

    private suspend fun refresh() {
        try {
            val answer = api.getFeatureFlags()
            val flags = FeatureFlags.parse(answer)
            storage.featureFlags = answer
            storage.featureFlagsUpdatedAt = timeProvider.now()
            _flags.value = flags
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Feature flags refresh failed, the previous ones stay" }
        }
    }

    private fun loadStored(): FeatureFlags? = try {
        storage.featureFlags?.let(FeatureFlags::parse)
    } catch (e: IllegalArgumentException) {
        logger.w(e) { "Stored feature flags are unreadable, using the defaults" }
        storage.featureFlagsUpdatedAt = 0L
        null
    }

    private companion object {
        val REFRESH_INTERVAL_MS = 12.hours.inWholeMilliseconds
        val logger = Logger.withTag("FeatureFlags")
    }
}

package cash.p.terminal.network.pirate.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Only complete answers are stored: an exception or a value that is not `isComplete` leaves the cache as it was. */
class TtlCache<K, V : Any>(private val timeSource: TimeSource = TimeSource.Monotonic) {
    private class Entry<V>(val value: V, val ttl: Duration, val storedAt: TimeMark) {
        val isFresh get() = storedAt.elapsedNow() < ttl
    }

    private val entries = MutableStateFlow<Map<K, Entry<V>>>(emptyMap())

    suspend fun getOrLoad(key: K, ttl: Duration, load: suspend () -> V): V = getOrLoad(key, ttl, { true }, load)

    suspend fun getOrLoad(key: K, ttl: Duration, isComplete: (V) -> Boolean, load: suspend () -> V): V {
        entries.value[key]?.takeIf { it.isFresh && isComplete(it.value) }?.let { return it.value }
        val value = load()
        if (!isComplete(value)) return value
        val entry = Entry(value, ttl, timeSource.markNow())
        entries.update { current -> current.filterValues { it.isFresh } + (key to entry) }
        return value
    }
}

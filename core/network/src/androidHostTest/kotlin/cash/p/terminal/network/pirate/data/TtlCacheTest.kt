package cash.p.terminal.network.pirate.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class TtlCacheTest {

    private val time = TestTimeSource()
    private val cache = TtlCache<String, Int>(time)
    private var loads = 0

    private suspend fun load(key: String = "k") = cache.getOrLoad(key, 1.minutes) { ++loads }

    @Test
    fun getOrLoad_withinTtl_loadsOnce() = runTest {
        load()
        time += 59.seconds

        assertEquals(1, load())
        assertEquals(1, loads)
    }

    @Test
    fun getOrLoad_afterTtl_loadsAgain() = runTest {
        load()
        time += 61.seconds

        assertEquals(2, load())
    }

    @Test
    fun getOrLoad_loadThrows_nothingIsStored() = runTest {
        runCatching { cache.getOrLoad("k", 1.minutes) { error("boom") } }

        assertEquals(1, load())
    }

    @Test
    fun getOrLoad_differentKeys_areIndependent() = runTest {
        load("a")
        load("b")

        assertEquals(2, loads)
    }

    @Test
    fun getOrLoad_incompleteValue_isReturnedButLoadedAgain() = runTest {
        suspend fun loadEven() = cache.getOrLoad("k", 1.minutes, isComplete = { it % 2 == 0 }) { ++loads }

        assertEquals(listOf(1, 2, 2), List(3) { loadEven() })
    }
}

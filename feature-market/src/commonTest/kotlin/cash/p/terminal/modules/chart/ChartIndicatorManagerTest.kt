package cash.p.terminal.modules.chart

import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

class ChartIndicatorManagerTest {

    @Test
    fun init_emptyStorage_insertsDefaultIndicators() {
        val storage = FakeStorage()

        ChartIndicatorManager(storage, mockk())

        assertEquals(ChartIndicatorSetting.defaults(), storage.items)
    }

    @Test
    fun init_storedIndicators_keepsThemUntouched() {
        val stored = listOf(ChartIndicatorSetting.defaults().first().copy(enabled = false))
        val storage = FakeStorage(stored)

        ChartIndicatorManager(storage, mockk())

        assertEquals(stored, storage.items)
    }

    private class FakeStorage(var items: List<ChartIndicatorSetting> = emptyList()) : ChartIndicatorStorage {
        override fun count() = items.size
        override fun insertAll(settings: List<ChartIndicatorSetting>) {
            items = settings
        }
    }
}

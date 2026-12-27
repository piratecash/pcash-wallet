package cash.p.terminal.modules.softwareupdate.domain

import cash.p.terminal.core.AppUpdateStorage
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShouldAutoCheckUseCaseTest {

    private val storage = mockk<AppUpdateStorage>()
    private val timeProvider = mockk<TimeProvider>()
    private val useCase = ShouldAutoCheckUseCase(storage, timeProvider)

    @Test
    fun invoke_intervalElapsed_returnsTrue() {
        every { storage.lastUpdateCheckTimestamp } returns 0L
        every { storage.updateCheckInterval } returns UpdateCheckInterval.DAY
        every { timeProvider.now() } returns UpdateCheckInterval.DAY.millis + 1

        assertTrue(useCase())
    }

    @Test
    fun invoke_intervalNotElapsed_returnsFalse() {
        every { storage.lastUpdateCheckTimestamp } returns 1_000L
        every { storage.updateCheckInterval } returns UpdateCheckInterval.WEEK
        every { timeProvider.now() } returns 1_000L + 5_000L

        assertFalse(useCase())
    }
}

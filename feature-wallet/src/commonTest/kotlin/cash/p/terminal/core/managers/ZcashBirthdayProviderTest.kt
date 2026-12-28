package cash.p.terminal.core.managers

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

class ZcashBirthdayProviderTest {

    private val provider = ZcashBirthdayProvider()

    @Test
    fun heightAt_realBlockAfterTheAnchor_isTwoDaysBelowIt() {
        val blocksBelowTip = 3_712_629L - provider.heightAt(Instant.parse("2026-12-25T03:13:02Z"))

        assertTrue(blocksBelowTip in 6_900L..6_950L, "was $blocksBelowTip")
    }

    @Test
    fun heightAt_yearAfterTheAnchor_keepsGrowingWithoutARelease() {
        // 365 days of 3456 blocks on top of the anchor, minus two days
        assertEquals(4_966_528L, provider.heightAt(Instant.parse("2027-12-24T22:55:07Z")))
    }

    @Test
    fun heightAt_clockBehindTheAnchor_staysTwoDaysBelowTheAnchor() {
        assertEquals(3_705_088L, provider.heightAt(Instant.parse("2020-01-01T00:00:00Z")))
    }

    @Test
    fun getLatestCheckpointBlockHeight_followsTheCurrentDate() {
        val before = provider.heightAt(Clock.System.now())
        val height = provider.getLatestCheckpointBlockHeight()
        val after = provider.heightAt(Clock.System.now())

        assertTrue(height in before..after, "$height is not in $before..$after")
    }
}

package cash.p.terminal.core.managers

import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Start heights for ZEC wallets. Works offline: the height is estimated from the date, not asked from a server. */
class ZcashBirthdayProvider {

    /** Height for a wallet created right now, a little below the tip so that no payment to it is missed. */
    fun getLatestCheckpointBlockHeight(): Long = heightAt(Clock.System.now())

    /** The account may be older than this feature, or a copy of an older one, so today's height could hide its payments. */
    val heightForUnknownCreationDate = 3_424_810L

    internal fun heightAt(now: Instant): Long {
        val sinceAnchor = (now - ANCHOR_TIME).coerceAtLeast(Duration.ZERO)
        return ANCHOR_HEIGHT + blocksIn(sinceAnchor) - blocksIn(SAFETY_MARGIN)
    }

    private fun blocksIn(duration: Duration): Long = duration.inWholeSeconds / BLOCK_INTERVAL.inWholeSeconds

    private companion object {
        /** A real mainnet block mined after NU7, which shortened the interval to 25 seconds. */
        const val ANCHOR_HEIGHT = 3_712_000L
        val ANCHOR_TIME = Instant.parse("2026-12-24T22:55:07Z")
        val BLOCK_INTERVAL = 25.seconds

        /** Covers a device clock that runs ahead and blocks that come slower than the target. */
        val SAFETY_MARGIN = 2.days
    }
}

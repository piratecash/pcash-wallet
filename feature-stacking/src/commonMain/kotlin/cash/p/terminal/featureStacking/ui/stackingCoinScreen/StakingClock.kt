package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import kotlin.time.Clock

internal interface StakingClock {
    fun nowMillis(): Long
}

internal class SystemStakingClock : StakingClock {
    override fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()
}

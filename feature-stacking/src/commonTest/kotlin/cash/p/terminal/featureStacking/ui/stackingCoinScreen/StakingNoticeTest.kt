package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.network.pirate.domain.enity.InvestmentData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class StakingNoticeTest {

    @Test
    fun stakingNotice_belowThreshold_asksToTopUp() {
        val notice = stakingNotice(StackingType.PCASH, inactive("40"), BigDecimal("40"))

        assertEquals(StakingNotice.ToActivation(BigDecimal("60"), BigDecimal("40")), notice)
    }

    @Test
    fun stakingNotice_belowThresholdWithoutReason_asksToTopUp() {
        val notice = stakingNotice(StackingType.PCASH, compact(balance = "10", active = false), BigDecimal("10"))

        assertEquals(StakingNotice.ToActivation(BigDecimal("90"), BigDecimal("10")), notice)
    }

    @Test
    fun stakingNotice_belowThresholdWithUnrecognisedReason_waitsForFirstAccrual() {
        val compact = compact(balance = "10", active = false, reason = "maintenance")

        assertEquals(StakingNotice.WaitingFirstAccrual, stakingNotice(StackingType.PCASH, compact, BigDecimal("10")))
    }

    @Test
    fun stakingNotice_equalToThresholdButInactive_waitsForFirstAccrual() {
        val notice = stakingNotice(StackingType.PCASH, inactive("100"), BigDecimal("100"))

        assertEquals(StakingNotice.WaitingFirstAccrual, notice)
    }

    @Test
    fun stakingNotice_aboveThresholdInactive_waitsForFirstAccrual() {
        val notice = stakingNotice(StackingType.PCASH, compact(balance = "500", active = false), BigDecimal("500"))

        assertEquals(StakingNotice.WaitingFirstAccrual, notice)
    }

    @Test
    fun stakingNotice_activeWithNoIncomeYet_waitsForFirstAccrual() {
        val notice = stakingNotice(StackingType.COSANTA, compact(balance = "5", active = true), BigDecimal("5"))

        assertEquals(StakingNotice.WaitingFirstAccrual, notice)
    }

    @Test
    fun stakingNotice_activeWithIncome_hasNoNotice() {
        val compact = compact(balance = "5", active = true, mint = "1")

        assertNull(stakingNotice(StackingType.COSANTA, compact, BigDecimal("5")))
    }

    @Test
    fun stakingNotice_wdashUnpaidBelowMinimum_showsPayoutShortfall() {
        val compact = compact(balance = "2", active = true, mint = "0.2", unpaid = "0.4")

        val notice = stakingNotice(StackingType.WDASH, compact, BigDecimal("2"))

        assertEquals(StakingNotice.ToPayout(BigDecimal("0.6"), BigDecimal("0.4")), notice)
    }

    @Test
    fun stakingNotice_wdashUnpaidAtMinimum_hasNoPayoutNotice() {
        val compact = compact(balance = "2", active = true, mint = "1", unpaid = "1")

        assertNull(stakingNotice(StackingType.WDASH, compact, BigDecimal("2")))
    }

    @Test
    fun stakingNotice_noServerData_hasNoNotice() {
        assertNull(stakingNotice(StackingType.PCASH, null, BigDecimal("500")))
    }

    @Test
    fun stakingNotice_addressUnseenAndBalanceBelowThreshold_usesShownBalance() {
        val notice = stakingNotice(StackingType.PCASH, unseenAddressData(), BigDecimal("40"))

        assertEquals(StakingNotice.ToActivation(BigDecimal("60"), BigDecimal("40")), notice)
    }

    @Test
    fun stakingNotice_addressUnseenWithSmallWdash_showsActivationShortfall() {
        val notice = stakingNotice(StackingType.WDASH, unseenAddressData(), BigDecimal("0.4"))

        assertEquals(StakingNotice.ToActivation(BigDecimal("0.6"), BigDecimal("0.4")), notice)
    }

    @Test
    fun stakingNotice_shownBalanceReachedMinimumBeforeServer_waitsForFirstAccrual() {
        val notice = stakingNotice(StackingType.WDASH, inactive("0.07455885"), BigDecimal("1.07455885"))

        assertEquals(StakingNotice.WaitingFirstAccrual, notice)
    }

    @Test
    fun stakingNotice_serverBalanceOutdatedBelowThreshold_countsShortfallFromShownBalance() {
        val notice = stakingNotice(StackingType.PCASH, inactive("10"), BigDecimal("40"))

        assertEquals(StakingNotice.ToActivation(BigDecimal("60"), BigDecimal("40")), notice)
    }

    private fun inactive(balance: String) = compact(balance, active = false, reason = "insufficient_balance")

    private fun compact(
        balance: String,
        active: Boolean,
        reason: String? = null,
        mint: String = "0",
        unpaid: String = "0",
    ) = InvestmentData(
        balance = balance,
        unrealizedValue = "0",
        unpaidBalance = unpaid,
        mint = mint,
        stakingActive = active,
        stakingInactiveReason = reason,
    )
}

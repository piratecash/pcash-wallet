package cash.p.terminal.premium.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumAddressState
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import java.math.BigInteger

@Entity(tableName = "premium_address_state")
internal data class PremiumAddressStateEntity(
    /** Lowercase. */
    @PrimaryKey
    val address: String,
    val historyBlock: Long,
    val historyDay: Long,
    val historyStatus: PremiumRuleStatus,
    val pirateUnits: BigInteger,
    val cosaUnits: BigInteger,
    val lastScannedDay: Long,
    val status: PremiumRuleStatus,
    val activatedDay: Long?,
    val legacyLost: Boolean,
    val checkedAtEpochMillis: Long,
) {
    fun toState() = PremiumAddressState(
        historyBlock = historyBlock,
        historyDay = historyDay,
        historyStatus = historyStatus,
        holdings = Holdings(pirateUnits, cosaUnits),
        lastScannedDay = lastScannedDay,
        status = status,
        activatedDay = activatedDay,
        legacyLost = legacyLost,
    )

    companion object {
        fun of(address: String, state: PremiumAddressState, checkedAtEpochMillis: Long) = PremiumAddressStateEntity(
            address = address.lowercase(),
            historyBlock = state.historyBlock,
            historyDay = state.historyDay,
            historyStatus = state.historyStatus,
            pirateUnits = state.holdings.pirate,
            cosaUnits = state.holdings.cosa,
            lastScannedDay = state.lastScannedDay,
            status = state.status,
            activatedDay = state.activatedDay,
            legacyLost = state.legacyLost,
            checkedAtEpochMillis = checkedAtEpochMillis,
        )
    }
}

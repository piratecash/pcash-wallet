package cash.p.terminal.premium.domain.status

import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumAddressState
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.usecase.PremiumType

internal sealed interface AddressStatus {
    /**
     * [state] is null before the snapshot and for an address that never held either coin: nothing is stored.
     * [unreadCoin]'s balance could not be read; [holdings] count it as zero.
     */
    data class Known(
        val status: PremiumRuleStatus,
        val holdings: Holdings,
        val state: PremiumAddressState?,
        val unreadCoin: PremiumCoin? = null,
    ) : AddressStatus

    /** The chain, the history or a price the outcome depends on could not be read. */
    data object Unknown : AddressStatus
}

/** The one place the Premium rule is applied to an address. */
internal interface PremiumStatusEvaluator {
    /** Records [address] as [accountId]'s, then evaluates it; concurrent callers of one address share a run. */
    suspend fun evaluate(accountId: String, address: String): AddressStatus

    /** Drops what is kept for addresses no longer owned by any of [accountIds]. */
    suspend fun forgetAllExcept(accountIds: List<String>)
}

/** Null when unknown. Early terms on both coins show as PIRATE. */
internal fun AddressStatus.premiumType(): PremiumType? = when (this) {
    AddressStatus.Unknown -> null
    is AddressStatus.Known -> when (status) {
        PremiumRuleStatus.LEGACY ->
            if (holdings.meetsLegacy(PremiumCoin.PIRATE)) PremiumType.PIRATE else PremiumType.COSA
        PremiumRuleStatus.ACTIVE -> PremiumType.NEW_TERMS
        PremiumRuleStatus.NONE -> PremiumType.NONE
    }
}

package cash.p.terminal.premium.domain.usecase

import cash.p.terminal.network.pirate.domain.enity.TrialPremiumResult
import cash.p.terminal.wallet.Account
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface CheckPremiumUseCase {
    fun getPremiumType(): PremiumType

    /** Premium of the current level as cached in memory, with no live check: a NONE may still be Premium for [getPremiumType]. */
    val cachedPremiumTypeFlow: Flow<PremiumType>
    fun getParentPremiumType(userLevel: Int): PremiumType
    suspend fun isPremiumWithParentInCache(userLevel: Int): Boolean

    fun isTrialPremium(): Boolean
    suspend fun update(): PremiumType

    /**
     * True only when the main level is open and every one of its accounts is confirmed, by a live check,
     * to hold neither tokens nor a trial; any doubt (offline, another level, undecrypted accounts) is false.
     */
    suspend fun isMainPremiumLost(): Boolean

    suspend fun checkTrialPremiumStatus(): TrialPremiumResult
    suspend fun activateTrialPremium(accountId: String): TrialPremiumResult

    /**
     * Checks premium status by querying blockchain balance directly.
     * Always performs a fresh balance check.
     */
    suspend fun checkPremiumByBalanceForAccount(account: Account, checkTrial: Boolean = true): PremiumType

    /**
     * Observable per-account premium type (keyed by account id), for the wallet-list screens. Seeded from
     * the persisted cache on startup so a cold start shows the last known type immediately, then updated in
     * the background as the re-scan completes. An active trial takes display precedence over the token type;
     * accounts absent from the map are treated as [PremiumType.NONE].
     */
    val premiumTypesFlow: StateFlow<Map<String, PremiumType>>

    /** Starts the background re-scan behind [premiumTypesFlow] once storage is readable; later calls are no-ops. */
    fun startWarmUp()

    /** Stops the re-scan from reaching storage without waiting for it; [stopWarmUp] still follows. */
    fun cancelWarmUp()

    /** Ends the re-scan and forgets the cached types, so the next [startWarmUp] reads the storage anew. */
    suspend fun stopWarmUp()
}

/** Persisted by name. PIRATE/COSA are the early (legacy) terms, NEW_TERMS is $100 in each coin. */
enum class PremiumType {
    NONE, TRIAL, COSA, PIRATE, NEW_TERMS;

    fun isPremium(): Boolean {
        return this != NONE
    }
}

package cash.p.terminal.premium.domain.status

import cash.p.terminal.premium.domain.PremiumNetworkGate
import cash.p.terminal.premium.domain.usecase.CheckAdapterPremiumBalanceUseCase
import cash.p.terminal.premium.domain.usecase.GetBnbAddressUseCase
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountsStorage
import cash.p.terminal.wallet.eligibleForPremium
import kotlinx.coroutines.flow.Flow

/** [definitive] is false when [type] must not be stored: unknown, offline, not eligible or no address. */
internal data class PremiumResolution(val type: PremiumType, val definitive: Boolean, val address: String? = null)

/** Token Premium of an account: the rule over the chain, and the adapters' provisional answer. */
internal class TokenPremiumSource(
    private val getBnbAddressUseCase: GetBnbAddressUseCase,
    private val checkAdapterPremiumBalanceUseCase: CheckAdapterPremiumBalanceUseCase,
    private val statusEvaluator: PremiumStatusEvaluator,
    private val networkGate: PremiumNetworkGate,
    private val chain: PremiumChain,
    private val accountsStorage: IAccountsStorage,
) {
    suspend fun hydrate() = chain.hydrate()

    fun provisional(): CheckAdapterPremiumBalanceUseCase.Premium? = checkAdapterPremiumBalanceUseCase()

    val activeBalanceIncreases: Flow<Unit> get() = checkAdapterPremiumBalanceUseCase.activeBalanceIncreases

    suspend fun resolve(account: Account): PremiumResolution {
        if (!account.eligibleForPremium()) return PremiumResolution(PremiumType.NONE, definitive = false)
        val address = getBnbAddressUseCase.getAddress(account)
            ?: return PremiumResolution(PremiumType.NONE, definitive = false)
        // Offline Mode: the cached status stays.
        val type = if (networkGate.isBscPaused(account.id)) {
            null
        } else {
            statusEvaluator.evaluate(account.id, address).premiumType()
        }
        return PremiumResolution(type ?: PremiumType.NONE, definitive = type != null, address)
    }

    suspend fun forgetAccount(accountId: String) = getBnbAddressUseCase.deleteBnbAddress(accountId)

    /** Every stored account counts, hidden levels included: a deleted wallet leaves no address state behind. */
    suspend fun forgetDeletedAccounts() {
        val stored = accountsStorage.allStoredAccountIds
        statusEvaluator.forgetAllExcept(stored)
        if (stored.isNotEmpty()) getBnbAddressUseCase.deleteExcludeAccountIds(stored)
    }
}

package cash.p.terminal.premium.domain.usecase

import cash.p.terminal.premium.data.database.PremiumDatabaseRouter
import cash.p.terminal.premium.data.database.sessionDatabase
import cash.p.terminal.premium.domain.PremiumNetworkGate
import cash.p.terminal.premium.domain.rule.DailyPriceSource
import cash.p.terminal.premium.domain.rule.PremiumAddressState
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRule
import cash.p.terminal.premium.domain.status.AddressStatus
import cash.p.terminal.premium.domain.status.ChainPhase
import cash.p.terminal.premium.domain.status.PremiumChain
import cash.p.terminal.premium.domain.status.PremiumDayPrices
import cash.p.terminal.premium.domain.status.PremiumOverview
import cash.p.terminal.premium.domain.status.PremiumStatusEvaluator
import cash.p.terminal.premium.domain.status.PremiumTrialView
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.eligibleForPremium
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.withContext
import kotlin.time.Clock

interface GetPremiumOverviewUseCase {
    suspend operator fun invoke(account: Account): PremiumOverview
}

internal class GetPremiumOverviewUseCaseImpl(
    private val getBnbAddressUseCase: GetBnbAddressUseCase,
    private val statusEvaluator: PremiumStatusEvaluator,
    private val networkGate: PremiumNetworkGate,
    private val chain: PremiumChain,
    private val prices: DailyPriceSource,
    private val premiumDatabaseRouter: PremiumDatabaseRouter,
    private val dispatcherProvider: DispatcherProvider,
) : GetPremiumOverviewUseCase {
    private val database get() = premiumDatabaseRouter.sessionDatabase

    override suspend fun invoke(account: Account): PremiumOverview = withContext(dispatcherProvider.io) {
        val address = account.takeIf { it.eligibleForPremium() }?.let { getBnbAddressUseCase.getAddress(it) }
        val online = !networkGate.isBscPaused(account.id)
        val evaluated = address?.takeIf { online }?.let { statusEvaluator.evaluate(account.id, it) }
        // Unknown or offline: the last stored state stands.
        val known = evaluated as? AddressStatus.Known
            ?: address?.let { database.premiumAddressStateDao().get(it.lowercase())?.toState()?.known() }
        val phase = if (online) chain.phase() else null
        val state = known?.state
        PremiumOverview(
            address = address,
            beforeSnapshot = phase?.let { it is ChainPhase.Promo },
            status = known?.status,
            holdings = known?.holdings,
            legacyPirateOk = state?.legacyPirateOk ?: false,
            legacyCosaOk = state?.legacyCosaOk ?: false,
            legacyLost = state?.legacyLost ?: false,
            activatedDay = state?.activatedDay,
            trial = address?.let { database.demoPremiumUserDao().getByAddress(it) }
                ?.let { PremiumTrialView(it.daysLeft, it.lastCheckDate) },
            today = todayPrices(online),
            countdown = (phase as? ChainPhase.Promo)?.let { chain.countdown(it) },
            unreadCoin = known?.unreadCoin,
        )
    }

    private suspend fun todayPrices(online: Boolean): PremiumDayPrices {
        val today = PremiumRule.dayStart(Clock.System.now().epochSeconds)
        return PremiumDayPrices(
            dayEpochSeconds = today,
            prices = PremiumCoin.entries.associateWith { if (online) prices.price(it, today) else null },
        )
    }

    private fun PremiumAddressState.known() = AddressStatus.Known(status, holdings, this)
}

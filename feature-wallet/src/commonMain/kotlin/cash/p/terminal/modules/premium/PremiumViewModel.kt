package cash.p.terminal.modules.premium

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.premium.domain.PremiumReserveSettings
import cash.p.terminal.network.pirate.domain.enity.PremiumAccountEligibility
import cash.p.terminal.network.pirate.domain.enity.TrialPremiumResult
import cash.p.terminal.premium.domain.reserve.PremiumReserveCheck
import cash.p.terminal.premium.domain.reserve.PremiumReserveService
import cash.p.terminal.premium.domain.reserve.PremiumSpend
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.status.PremiumOverview
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.premium.domain.usecase.GetPremiumOverviewUseCase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.premiumEligibility
import cash.p.terminal.wallet.entities.TokenQuery
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Clock

/** Every screen of the Premium flow reads its own part; null until the first load ends. */
data class PremiumUiState(
    val page: PremiumPageState? = null,
    val reserve: PremiumReserveState? = null,
    val conditions: PremiumConditionsState? = null,
    val functions: PremiumFunctionsState? = null,
    val loadFailed: Boolean = false,
    val activatingTrial: Boolean = false,
    // Known before the holdings: a trial or another wallet's Premium needs none of them.
    val hasPremium: Boolean = false,
)

class PremiumViewModel(
    private val getPremiumOverview: GetPremiumOverviewUseCase,
    private val checkPremiumUseCase: CheckPremiumUseCase,
    private val accountManager: IAccountManager,
    private val reserveSettings: PremiumReserveSettings,
    private val reserveService: PremiumReserveService,
    private val marketKit: MarketKitWrapper,
    private val dispatcherProvider: DispatcherProvider,
) : ViewModel() {
    private val logger = Logger.withTag("PremiumViewModel")

    var uiState by mutableStateOf(PremiumUiState())
        private set

    private var overview: PremiumOverview? = null
    private var reserveCheck: PremiumReserveCheck? = null
    private var hasLevelPremium = false
    private var refreshJob: Job? = null

    private val _trialMessages = Channel<TrialMessage>(Channel.UNLIMITED)
    internal val trialMessages = _trialMessages.receiveAsFlow()

    fun refresh() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch { load() }
    }

    fun retry() {
        uiState = uiState.copy(loadFailed = false)
        refresh()
    }

    fun activateTrial() {
        if (uiState.activatingTrial) return
        viewModelScope.launch {
            uiState = uiState.copy(activatingTrial = true)
            val result = requestTrial()
            result.toMessage()?.let(_trialMessages::trySend)
            if (result !is TrialPremiumResult.DemoError) load()
            uiState = uiState.copy(activatingTrial = false)
        }
    }

    private suspend fun requestTrial(): TrialPremiumResult {
        val account = accountManager.activeAccount
        val eligibility = account?.premiumEligibility()
        if (account == null || eligibility != PremiumAccountEligibility.ELIGIBLE) {
            return TrialPremiumResult.DemoError(eligibility)
        }
        return try {
            checkPremiumUseCase.activateTrialPremium(account.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Trial was not activated" }
            TrialPremiumResult.DemoError()
        }
    }

    private suspend fun load() {
        try {
            val account = accountManager.activeAccount
            if (account == null) {
                uiState = uiState.copy(loadFailed = true)
                return
            }
            hasLevelPremium = checkPremiumUseCase.update().isPremium()
            uiState = uiState.copy(hasPremium = hasLevelPremium)
            val loaded = getPremiumOverview(account)
            if (loaded.holdingsUnknown) {
                uiState = uiState.copy(loadFailed = true)
                return
            }
            overview = loaded
            render()
            reserveCheck = reserveCheck(account, loaded)
            render()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Premium overview was not loaded" }
            uiState = uiState.copy(loadFailed = true)
        }
    }

    // The Reserve page (new terms) and the early-terms Max hint show the free amounts Max and the hint use.
    private suspend fun reserveCheck(account: Account, overview: PremiumOverview): PremiumReserveCheck? =
        if (overview.status == PremiumRuleStatus.ACTIVE || overview.status == PremiumRuleStatus.LEGACY) {
            reserveService.check(account, PremiumSpend.NONE)
        } else {
            null
        }

    fun setReserveEnabled(enabled: Boolean) {
        reserveSettings.reserveEnabled = enabled
        render()
    }

    fun setWarnEnabled(enabled: Boolean) {
        reserveSettings.warnEnabled = enabled
        render()
    }

    suspend fun tokenToBuy(coin: PremiumCoin): Token? = withContext(dispatcherProvider.io) {
        marketKit.token(TokenQuery.eip20(BlockchainType.BinanceSmartChain, coin.contract))
    }

    private fun render() {
        val overview = overview ?: return
        val page = overview.toPageState(
            accountName = accountManager.activeAccount?.name.orEmpty(),
            reserveEnabled = reserveSettings.reserveEnabled,
            now = Clock.System.now(),
            hasLevelPremium = hasLevelPremium,
            eligibleForPremium =
                accountManager.activeAccount?.premiumEligibility() == PremiumAccountEligibility.ELIGIBLE,
            reserveCheck = reserveCheck,
        )
        uiState = uiState.copy(
            loadFailed = false,
            page = page,
            reserve = overview.toReserveState(
                reserveCheck, reserveSettings.reserveEnabled, reserveSettings.warnEnabled
            ),
            conditions = overview.toConditionsState(),
            functions = page.toFunctionsState(hasLevelPremium),
        )
    }
}

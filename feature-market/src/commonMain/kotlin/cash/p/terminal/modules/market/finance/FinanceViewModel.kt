package cash.p.terminal.modules.market.finance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.data.MarketWalletHoldings
import cash.p.terminal.modules.market.data.attempt
import cash.p.terminal.modules.market.data.currency
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.MarketCellFactory
import cash.p.terminal.modules.market.home.MarketEntry
import cash.p.terminal.modules.market.home.MarketHomeProjector
import cash.p.terminal.modules.market.settings.MarketHomeSettings
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.enity.CalculatorItemData
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository
import cash.p.terminal.wallet.StackingType
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val STAKING_DEBOUNCE_MS = 300L

internal data class FinanceRequest(val ids: Set<String>, val currency: String, val token: Int)

internal data class FinanceModel(
    val tab: FinanceTab,
    val period: ChartPeriod,
    val currency: Currency,
    val holdings: MarketHoldings? = null,
    /** Currency of [holdings], which can lag behind [currency]. */
    val holdingsCurrency: Currency = currency,
    val entries: Map<String, MarketEntry> = emptyMap(),
    val status: LoadStatus = LoadStatus.Loading,
    val token: Int = 0,
    val staking: StakingModel = StakingModel(),
) {
    val code = currency.code.lowercase()

    fun request() = FinanceRequest(ECOSYSTEM_COINS.toSet() + portfolio().pagedIds(), code, token)
}

@OptIn(ExperimentalCoroutinesApi::class)
class FinanceViewModel(
    initialTab: FinanceTab,
    private val places: PlaceMarketsRepository,
    private val walletHoldings: MarketWalletHoldings,
    private val settings: MarketHomeSettings,
    private val currencyManager: CurrencyManager,
    private val piratePlaces: PiratePlaceRepository,
    formatter: IAppNumberFormatter,
) : ViewModel() {

    private val logger = Logger.withTag("FinanceViewModel")
    private val cells = MarketCellFactory(formatter)
    private val projector =
        FinanceProjector(cells, MarketHomeProjector(cells, formatter), StakingProjector(cells, formatter))
    private val model = MutableStateFlow(
        FinanceModel(initialTab, settings.values.value.period, currencyManager.baseCurrency)
    )

    val uiState: StateFlow<FinanceState> = model
        .map(projector::project)
        .stateIn(viewModelScope, SharingStarted.Eagerly, projector.project(model.value))

    init {
        viewModelScope.launch {
            walletHoldings.observe().collect { holdings ->
                model.update { it.withHoldings(holdings).copy(holdingsCurrency = holdings.currency(currencyManager)) }
            }
        }
        viewModelScope.launch {
            settings.values.collect { values -> model.update { it.copy(period = values.period) } }
        }
        viewModelScope.launch {
            currencyManager.baseCurrencyUpdatedFlow.collect {
                model.update { it.copy(currency = currencyManager.baseCurrency) }
            }
        }
        viewModelScope.launch {
            model.map { it.request() }.distinctUntilChanged().mapLatest(::load)
                .collect { change -> model.update(change) }
        }
        collectStaking()
    }

    fun onSelectTab(tab: FinanceTab) = model.update { it.copy(tab = tab) }

    fun onSelectStakingCoin(coin: StackingType) = model.update { it.copy(staking = it.staking.copy(coin = coin)) }

    fun onCalculateStaking(coin: StackingType) =
        model.update { it.copy(tab = FinanceTab.Staking, staking = it.staking.copy(coin = coin)) }

    fun onStakeInput(text: String) = model.update { it.copy(staking = it.staking.withInput(text)) }

    fun onInsertBalance() = model.update(FinanceModel::insertBalance)

    fun onRetry() = model.update { it.copy(token = it.token + 1, status = LoadStatus.Loading) }

    private fun collectStaking() {
        viewModelScope.launch {
            model.map { it.stakingRequest() }.distinctUntilChanged().mapLatest { request ->
                request?.let { StakingQuote(it, calculate(it)) }
            }.collect { quote ->
                if (quote != null) model.update { it.copy(staking = it.staking.copy(quote = quote)) }
            }
        }
        viewModelScope.launch {
            model.map { it.token }.distinctUntilChanged().mapLatest {
                logger.attempt("Staking ROI request failed") { piratePlaces.getStakingRoi() }
            }.collect { roi -> model.update { it.copy(staking = it.staking.copy(roi = roi)) } }
        }
    }

    /** Typing goes on for a while: only the amount it stops at is asked for. */
    private suspend fun calculate(request: StakingRequest): Result<List<CalculatorItemData>> {
        delay(STAKING_DEBOUNCE_MS)
        return logger.attempt("Staking calculator request failed") {
            piratePlaces.getCalculatorData(request.coin.apiCode, request.amount).items
        }
    }

    /** The coins carry the changes for every period, so another period needs no request. */
    private suspend fun load(request: FinanceRequest): (FinanceModel) -> FinanceModel {
        val coins = logger.attempt("Finance request failed") {
            places.coinsByIds(request.ids.toList(), request.currency)
        }
        return { m ->
            coins.fold(
                { m.copy(entries = it.map(MarketEntry::of).associateBy(MarketEntry::id), status = LoadStatus.Content) },
                { m.copy(status = LoadStatus.Error) },
            )
        }
    }
}

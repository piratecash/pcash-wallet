package cash.p.terminal.modules.coin.page

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.modules.coin.TokenWalletActions
import cash.p.terminal.modules.market.converter.ConverterController
import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.converter.insertableBalances
import cash.p.terminal.modules.market.data.MarketWalletHoldings
import cash.p.terminal.modules.market.data.currency
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository
import cash.p.terminal.wallet.favorites.MarketFavoritesManager
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.ILanguageManager
import java.math.BigDecimal
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class CoinPageViewModel(
    initialKey: CoinPageKey,
    private val loader: CoinPageLoader,
    places: PlaceMarketsRepository,
    val walletActions: TokenWalletActions,
    private val favoritesManager: MarketFavoritesManager,
    private val walletHoldings: MarketWalletHoldings,
    private val currencyManager: CurrencyManager,
    languageManager: ILanguageManager,
    formatter: IAppNumberFormatter,
) : ViewModel(), CoinPageTexts {

    private val projector = CoinPageProjector(formatter, languageManager, walletActions)
    private val model = MutableStateFlow(CoinPageModel(initialKey.normalized(), currencyManager.baseCurrency))

    val uiState: StateFlow<CoinPageState> = model
        .map(projector::project)
        .stateIn(viewModelScope, SharingStarted.Eagerly, projector.project(model.value))

    /** Closed while the coin has no price. */
    val converter = ConverterController(viewModelScope, places)

    /** What the "Analytics" and "Markets" tabs change. */
    val tabs = CoinTabActions(model, converter)

    init {
        applyAnswers({ CoinsRequest(it.key.coins, it.currency.code, it.retryToken) }, loader::coins)
        applyAnswers({ SeriesRequest(it.key.neededSeries(), it.seriesGeneration) }, loader::series)
        applyAnswers(
            { m -> if (m.key.tab == CoinPageTab.Markets) MarketsRequest(m.key.coinA, m.retryToken) else null },
            { request -> request?.let(loader::markets) ?: emptyFlow() },
        )
        collectInputs()
        collectConverterInputs()
    }

    fun onSelectPeriod(period: ChartPeriod) = changeKey { if (it.canSelect(period)) it.copy(period = period) else it }

    fun onSelectMode(mode: ChartMode) = changeKey { it.copy(mode = mode) }

    /** A neighbour by rank or a coin from the rank list; the period and the chart mode stay. */
    fun onOpenCoin(id: String) = changeKey { it.copy(coinA = id) }

    /** Starts a comparison or replaces one side of it; the coin of the other side is ignored. */
    fun onSelectSide(side: PairSide, id: String) = changeKey { it.withSide(side, id) }

    fun onSwapSides() = changeKey(CoinPageKey::swapped)

    fun onCloseComparison() = changeKey { it.copy(coinB = null) }

    fun onToggleLine(kind: ChartLineKind) = model.update {
        it.copy(visibleLines = if (kind in it.visibleLines) it.visibleLines - kind else it.visibleLines + kind)
    }

    fun onToggleFavorite() {
        val id = model.value.key.coinA
        viewModelScope.launch {
            if (id in model.value.favorites) favoritesManager.remove(id) else favoritesManager.add(id)
        }
    }

    fun onRetry() = model.update(CoinPageModel::retried)

    /**
     * Only for [NetworkWalletState.NotAdded]. `true` when a hardware wallet [has to be scanned][needsScan] for the
     * network first, which the coin manager does.
     */
    fun addNetwork(id: String): Boolean {
        if (stateOf(id) != NetworkWalletState.NotAdded) return false
        if (needsScan(id)) return true
        addable(id)?.let(walletActions::enable)
        return false
    }

    fun needsScan(id: String): Boolean = addable(id)?.let(walletActions::needsScan) == true

    /** Only for [NetworkWalletState.CanHide]: the balance may have arrived while the user was confirming. */
    fun hideNetwork(id: String) {
        if (stateOf(id) != NetworkWalletState.CanHide) return
        val tokens = network(id)?.tokens.orEmpty()
        val wallets = model.value.holdings?.items.orEmpty().flatMap { it.wallets }
        wallets.map { it.wallet.token }.filter { it in tokens }.forEach(walletActions::disable)
    }

    override fun chartText(kind: ChartLineKind, value: Double): String = projector.chartText(model.value, kind, value)

    override fun priceText(value: BigDecimal): String = projector.priceText(model.value, value)

    override fun amountText(value: BigDecimal, unit: ConverterUnit): String = projector.amountText(value, unit)

    private fun addable(id: String) = network(id)?.let { walletActions.addable(it.tokens) }

    private fun network(id: String) = model.value.networks().firstOrNull { it.id == id }

    private fun stateOf(id: String) = uiState.value.networks.firstOrNull { it.id == id }?.walletState

    private fun changeKey(change: (CoinPageKey) -> CoinPageKey) = model.update { it.withKey(change(it.key)) }

    private fun <T> applyAnswers(
        request: (CoinPageModel) -> T,
        answers: (T) -> Flow<(CoinPageModel) -> CoinPageModel>,
    ) {
        viewModelScope.launch {
            model.map { request(it) }.distinctUntilChanged().flatMapLatest { answers(it) }
                .collect { change -> model.update(change) }
        }
    }

    private fun collectInputs() {
        viewModelScope.launch {
            favoritesManager.favoriteCoinUids.collect { ids -> model.update { it.copy(favorites = ids) } }
        }
        viewModelScope.launch {
            currencyManager.baseCurrencyUpdatedFlow.collect {
                model.update { it.copy(currency = currencyManager.baseCurrency) }
            }
        }
        // The only subscription of this screen to the balances: each one runs its own balance service.
        viewModelScope.launch {
            walletHoldings.observe().collect { holdings ->
                model.update { it.copy(holdings = holdings, holdingsCurrency = holdings.currency(currencyManager)) }
                converter.onBalances(holdings.accountId, holdings.insertableBalances())
            }
        }
    }

    private fun collectConverterInputs() {
        viewModelScope.launch {
            model.map { it.converterPair() }.distinctUntilChanged().collect { pair ->
                if (pair == null) converter.close() else converter.open(pair.first, pair.second)
            }
        }
    }
}

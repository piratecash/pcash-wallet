package cash.p.terminal.modules.market.picker

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.data.MarketExtrasRepository
import cash.p.terminal.modules.market.data.attempt
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.MarketCellFactory
import cash.p.terminal.modules.market.home.MarketHomeProjector
import cash.p.terminal.modules.market.home.PickItem
import cash.p.terminal.modules.market.home.PickKind
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinsQuery
import cash.p.terminal.network.pirate.domain.market.CoinsSort
import cash.p.terminal.network.pirate.domain.market.CoinsSortColumn
import cash.p.terminal.network.pirate.domain.market.CurrencyInfo
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import cash.p.terminal.network.pirate.domain.market.SortDirection
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.helpers.currencyName
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val SEARCH_DEBOUNCE_MS = 300L
private const val PAGE_SIZE = 100
private const val USD = "usd"

/** What the list is opened for. */
sealed interface PickerPurpose {
    /** [rank] is the place of the current coin: the list opens around it. */
    data class ByRank(val currentId: String, val rank: Int?) : PickerPurpose

    /** [current] is the coin to be replaced, [opposite] is the one it is compared with. */
    data class CompareWith(val opposite: String, val current: String?, val period: ChartPeriod) : PickerPurpose

    data class ConvertTo(val opposite: ConverterUnit, val current: ConverterUnit) : PickerPurpose
}

/** A choice by one tap. */
data class PopularUnit(val unit: ConverterUnit, val isSelected: Boolean)

data class PickerCoin(val item: PickItem, val isSelected: Boolean) {
    val unit get() = ConverterUnit.Coin(item.id, item.symbol.uppercase())
}

data class PickerCurrency(val code: String, val name: String, val imageUrl: String?, val isSelected: Boolean) {
    val unit get() = ConverterUnit.Fiat(code)
}

/** Nothing was found when the status is Content and both lists are empty. */
data class CoinPickerState(
    val query: String = "",
    val status: LoadStatus = LoadStatus.Loading,
    /** Empty during a search. */
    val popular: List<PopularUnit> = emptyList(),
    /** Only for the converter. */
    val currencies: List<PickerCurrency> = emptyList(),
    val coins: List<PickerCoin> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class CoinPickerViewModel(
    private val purpose: PickerPurpose,
    private val places: PlaceMarketsRepository,
    private val extras: MarketExtrasRepository,
    private val currencyManager: CurrencyManager,
    formatter: IAppNumberFormatter,
) : ViewModel() {

    private data class Request(val query: String, val currency: Currency, val token: Int)

    private class Found(val coins: List<MarketCoin>, val currencies: List<CurrencyInfo>)

    private class Loaded(val request: Request, val found: Result<Found>)

    private val logger = Logger.withTag("CoinPickerViewModel")
    private val projector = MarketHomeProjector(MarketCellFactory(formatter), formatter)
    private val typed = MutableStateFlow("")
    private val request = MutableStateFlow(Request("", currencyManager.baseCurrency, 0))
    private val loaded = MutableStateFlow<Loaded?>(null)

    val uiState: StateFlow<CoinPickerState> = combine(typed, request, loaded, ::state)
        .stateIn(viewModelScope, SharingStarted.Eagerly, CoinPickerState())

    init {
        viewModelScope.launch {
            request.flatMapLatest { r ->
                flow {
                    if (r.query.isNotEmpty()) delay(SEARCH_DEBOUNCE_MS)
                    emit(Loaded(r, logger.attempt("Picker request failed") { load(r) }))
                }
            }.collect { loaded.value = it }
        }
        viewModelScope.launch {
            currencyManager.baseCurrencyUpdatedFlow.collect {
                request.update { it.copy(currency = currencyManager.baseCurrency) }
            }
        }
    }

    fun onQueryChange(query: String) {
        typed.value = query
        request.update { it.copy(query = query.trim()) }
    }

    fun onRetry() = request.update { it.copy(token = it.token + 1) }

    private suspend fun load(r: Request): Found = coroutineScope {
        val currencies = async { if (purpose is PickerPurpose.ConvertTo) extras.currencies() else emptyList() }
        val coins = if (r.query.isEmpty()) topCoins(r) else places.search(r.query, emptyList())
        Found(coins, currencies.await().filter { it.matches(r.query) })
    }

    private suspend fun topCoins(r: Request): List<MarketCoin> {
        val rank = (purpose as? PickerPurpose.ByRank)?.rank ?: 1
        return places.coins(
            CoinsQuery(
                currency = r.currency.code.lowercase(),
                page = (rank - 1) / PAGE_SIZE + 1,
                perPage = PAGE_SIZE,
                sort = CoinsSort(CoinsSortColumn.Rank, SortDirection.Asc),
            )
        ).coins
    }

    private fun state(query: String, r: Request, l: Loaded?): CoinPickerState {
        val result = l?.takeIf { it.request == r }?.found
        val found = result?.getOrNull()
        return CoinPickerState(
            query = query,
            status = when {
                result == null -> LoadStatus.Loading
                result.isSuccess -> LoadStatus.Content
                else -> LoadStatus.Error
            },
            popular = if (r.query.isEmpty()) popular(found) else emptyList(),
            currencies = found?.currencies.orEmpty().map { it.toRow() }.filter { it.unit.key != purpose.excludedKey },
            coins = found?.coins.orEmpty().filter { it.isOffered() }.map { it.toRow(r.currency) },
        )
    }

    private fun popular(found: Found?): List<PopularUnit> {
        val units = purpose.popular.filter { it.key != purpose.excludedKey }
        val offered = if (purpose is PickerPurpose.ConvertTo) units.filter { found?.hasRate(it) == true } else units
        return offered.map { PopularUnit(it, isSelected = it.key == purpose.selectedKey) }
    }

    private fun Found.hasRate(unit: ConverterUnit) = when (unit) {
        is ConverterUnit.Fiat -> currencies.any { ConverterUnit.Fiat(it.id).key == unit.key }
        is ConverterUnit.Coin -> coins.any { it.id == unit.id && it.hasUsdPrice }
    }

    private fun MarketCoin.isOffered(): Boolean {
        val isConvertible = purpose !is PickerPurpose.ConvertTo || hasUsdPrice
        return isConvertible && ConverterUnit.Coin(id, symbol).key != purpose.excludedKey
    }

    private val MarketCoin.hasUsdPrice get() = (prices[USD]?.signum() ?: 0) > 0

    private fun MarketCoin.toRow(currency: Currency): PickerCoin {
        val item = projector.pickItem(this, PickKind.PCash, purpose.changePeriod, currency) { null }
        return PickerCoin(item, isSelected = ConverterUnit.Coin(id, symbol).key == purpose.selectedKey)
    }

    private fun CurrencyInfo.toRow() = PickerCurrency(
        code = id.uppercase(), name = displayName, imageUrl = image,
        isSelected = ConverterUnit.Fiat(id).key == purpose.selectedKey,
    )

    private fun CurrencyInfo.matches(query: String) =
        listOf(id, name, displayName).any { it.contains(query, ignoreCase = true) }

    private val CurrencyInfo.displayName get() = currencyName(id) ?: name
}

private val PickerPurpose.excludedKey: String?
    get() = when (this) {
        is PickerPurpose.ByRank -> null
        is PickerPurpose.CompareWith -> coinKey(opposite)
        is PickerPurpose.ConvertTo -> opposite.key
    }

private val PickerPurpose.selectedKey: String?
    get() = when (this) {
        is PickerPurpose.ByRank -> coinKey(currentId)
        is PickerPurpose.CompareWith -> current?.let(::coinKey)
        is PickerPurpose.ConvertTo -> current.key
    }

private val PickerPurpose.changePeriod: ChartPeriod
    get() = if (this is PickerPurpose.CompareWith) period else ChartPeriod.DAY

private fun coinKey(id: String) = ConverterUnit.Coin(id, symbol = id).key

private val BTC = ConverterUnit.Coin("bitcoin", "BTC")
private val ETH = ConverterUnit.Coin("ethereum", "ETH")

private val COMPARED = listOf(
    ConverterUnit.Coin("piratecash", "PIRATE"), ConverterUnit.Coin("cosanta", "COSA"), BTC, ETH,
    ConverterUnit.Coin("dash", "DASH"), ConverterUnit.Coin("zcash", "ZEC"),
)

private val CONVERTED =
    listOf("USD", "EUR", "RUB", "UAH").map(ConverterUnit::Fiat) + BTC + ETH + ConverterUnit.Coin("tether", "USDT")

private val PickerPurpose.popular: List<ConverterUnit>
    get() = when (this) {
        is PickerPurpose.ByRank -> emptyList()
        is PickerPurpose.CompareWith -> COMPARED
        is PickerPurpose.ConvertTo -> CONVERTED
    }

package cash.p.terminal.modules.market.converter

import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.data.attempt
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.network.pirate.domain.market.PlaceNotFoundException
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * An error keeps the former quote in [converter]. [balances] is keyed by [ConverterUnit.key]: no key means the unit
 * is not in the wallet, null means its balance is hidden.
 */
data class ConverterUiState(
    val converter: ConverterState,
    val status: LoadStatus,
    val balances: Map<String, BigDecimal?>,
    /** The currency of the app. */
    val base: ConverterUnit,
) {
    /** What [ConverterController.insertBalance] would put on [side]. */
    fun balanceAt(side: ConverterSide): BigDecimal? = balances[converter.unitAt(side).key]

    fun isBalanceHidden(side: ConverterSide) = converter.unitAt(side).key in balances && balanceAt(side) == null

    /** Asking again may help: the request failed or its answer has no rate for the pair. */
    val canRetry get() = status == LoadStatus.Error || (status == LoadStatus.Content && converter.unitRate == null)
}

/** By [ConverterUnit.key]; empty while loading, so the balances of the former account are not insertable. */
internal fun MarketHoldings.insertableBalances(): Map<String, BigDecimal?> =
    if (isLoading) emptyMap() else items.filterNot { it.isCustom }.associate { holding ->
        ConverterUnit.Coin(holding.coinUid, holding.symbol).key to holding.amount.takeUnless { holding.isHidden }
    }

/** A balance inserted from [key] is taken back once the account changed or that balance is hidden. */
internal fun isInsertedBalanceGone(
    key: String,
    accountBefore: String?,
    accountNow: String?,
    balancesNow: Map<String, BigDecimal?>,
) = accountNow != accountBefore || balancesNow[key] == null

private data class QuoteKey(val units: Set<ConverterUnit>, val base: ConverterUnit, val token: Int)

private data class ConverterModel(
    val converter: ConverterState? = null,
    val base: ConverterUnit? = null,
    val status: LoadStatus = LoadStatus.Loading,
    val token: Int = 0,
    val balances: Map<String, BigDecimal?> = emptyMap(),
    /** Whose [balances] these are. */
    val accountId: String? = null,
    /** Unit whose balance was inserted last. */
    val insertedUnit: String? = null,
    val quoteTime: Instant? = null,
) {
    val quoteKey get() = base?.let { base -> converter?.let { QuoteKey(setOf(it.top, it.bottom), base, token) } }

    fun reduce(event: ConverterEvent): ConverterModel {
        val next = copy(converter = converter?.reduce(event))
        return if (next.quoteKey == quoteKey) next else next.copy(status = LoadStatus.Loading)
    }

    fun toUiState(now: Instant) = base?.let { base ->
        converter?.let { ConverterUiState(it.copy(quote = it.quote?.agedAt(now)), status, balances, base) }
    }

    private fun ConverterQuote.agedAt(now: Instant) =
        quoteTime?.let { agedBy((now - it).inWholeMilliseconds) } ?: this
}

/** Keeps a [ConverterState] supplied with quotes for its pair. [uiState] is null until [open]. */
@OptIn(ExperimentalCoroutinesApi::class)
class ConverterController(
    scope: CoroutineScope,
    private val places: PlaceMarketsRepository,
    private val clock: Clock = Clock.System,
) {

    private val logger = Logger.withTag("ConverterController")
    private val model = MutableStateFlow(ConverterModel())

    val uiState: StateFlow<ConverterUiState?> =
        model.map { it.toUiState(clock.now()) }.stateIn(scope, SharingStarted.Eagerly, null)

    init {
        scope.launch {
            model.map { it.quoteKey }.distinctUntilChanged().flatMapLatest { key ->
                if (key == null) emptyFlow() else flow {
                    emit(key to logger.attempt("Converter quote failed") { loadQuote(key) })
                }
            }.collect { (key, quote) -> applyQuote(key, quote) }
        }
    }

    /** Starts over with one [top]. */
    fun open(top: ConverterUnit, bottom: ConverterUnit, base: ConverterUnit = bottom) = model.update {
        val converter = ConverterState(top, bottom).reduce(ConverterEvent.Input(ConverterSide.Top, "1"))
        it.copy(
            converter = converter, base = base, status = LoadStatus.Loading, token = it.token + 1, insertedUnit = null,
        )
    }

    fun close() = model.update { it.copy(converter = null) }

    fun onEvent(event: ConverterEvent) = model.update { it.reduce(event) }

    fun insertBalance(side: ConverterSide) = model.update { m ->
        val unit = m.converter?.unitAt(side)?.key ?: return@update m
        val amount = m.balances[unit] ?: return@update m
        m.reduce(ConverterEvent.BalanceInserted(side, amount)).copy(insertedUnit = unit)
    }

    /** A balance inserted from another account is taken back. */
    fun onBalances(accountId: String?, balances: Map<String, BigDecimal?>) = model.update { m ->
        val next = m.copy(balances = balances, accountId = accountId)
        val isGone = m.insertedUnit?.let { isInsertedBalanceGone(it, m.accountId, accountId, balances) } == true
        if (isGone) next.reduce(ConverterEvent.BalanceHidden).copy(insertedUnit = null) else next
    }

    fun refresh() = model.update { it.copy(status = LoadStatus.Loading, token = it.token + 1) }

    /** The page was away: a quote older than [QUOTE_TTL] is asked again, the shown one stays until the answer. */
    fun onResume() = model.update { m ->
        val quoteTime = m.quoteTime ?: return@update m
        if (clock.now() - quoteTime > QUOTE_TTL) m.copy(token = m.token + 1) else m
    }

    private fun applyQuote(key: QuoteKey, quote: Result<ConverterQuote>) = model.update { m ->
        if (m.quoteKey != key) return@update m
        quote.fold(
            { m.reduce(ConverterEvent.NewQuote(it)).copy(status = LoadStatus.Content, quoteTime = clock.now()) },
            { m.copy(status = LoadStatus.Error) },
        )
    }

    private suspend fun loadQuote(key: QuoteKey): ConverterQuote = coroutineScope {
        val units = key.units
        val coinIds = units.filterIsInstance<ConverterUnit.Coin>().map { it.id }
        val ids = if (units.any { it is ConverterUnit.Fiat }) coinIds + TETHER_ID else coinIds
        val quotes = ids.distinct().map { async { quoteOrNull(it) } }.awaitAll().filterNotNull()
        val oldest = quotes.filter { it.updatedAtMs != null && it.serverTimeMs != null }
            .minByOrNull { it.updatedAtMs ?: 0 }
        val prices = quotes.associate { it.id to it.prices }
        val tetherPrices = prices[TETHER_ID].orEmpty()
        buildConverterQuote(
            first = units.first(),
            second = units.last(),
            coinPrices = prices,
            tetherPrices = tetherPrices,
            updatedAt = oldest?.updatedAtMs ?: 0,
            serverTime = oldest?.serverTimeMs ?: 0,
        ).copy(
            basePrices = units.mapNotNull { unit ->
                basePrice(unit, key.base, prices, tetherPrices)?.let { unit.key to it }
            }.toMap(),
        )
    }

    /** A coin the server does not know has no rate, which is not an error of the request. */
    private suspend fun quoteOrNull(id: String) = try {
        places.converterQuote(id)
    } catch (_: PlaceNotFoundException) {
        null
    }

    private companion object {
        const val TETHER_ID = "tether"
        val QUOTE_TTL = 1.minutes
    }
}

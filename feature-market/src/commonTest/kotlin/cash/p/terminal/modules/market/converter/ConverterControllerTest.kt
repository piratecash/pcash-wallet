package cash.p.terminal.modules.market.converter

import cash.p.terminal.modules.market.home.FakePlaces
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.network.pirate.domain.market.ConverterQuote
import cash.p.terminal.network.pirate.domain.market.PlaceNotFoundException
import cash.p.terminal.network.pirate.domain.market.PlaceRequestException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ConverterControllerTest {

    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(StandardTestDispatcher(scheduler) + Job())
    private val places = FakePlaces()
    private val prices = mutableMapOf("btc" to "100", "eth" to "50", "tether" to "1")
    private val clock = object : Clock {
        override fun now() = Instant.fromEpochMilliseconds(scheduler.currentTime)
    }
    private val controller = ConverterController(scope, places, clock)

    private val btc = ConverterUnit.Coin("btc", "BTC")
    private val eth = ConverterUnit.Coin("eth", "ETH")
    private val usd = ConverterUnit.Fiat("USD")

    init {
        places.quoteHandler = { quote(it) }
    }

    @After
    fun tearDown() = scope.cancel()

    private fun quote(id: String, updatedAt: Long = 0): ConverterQuote {
        val price = prices[id] ?: throw PlaceNotFoundException(id)
        return ConverterQuote(id, mapOf("usd" to BigDecimal(price)), updatedAt, serverTimeMs = 0)
    }

    private fun settle() = scheduler.advanceUntilIdle()

    private val state get() = checkNotNull(controller.uiState.value)

    private fun assertOutput(expected: String) {
        val output = checkNotNull(state.converter.output)
        assertEquals("$output", 0, BigDecimal(expected).compareTo(output))
    }

    private fun openBtcToUsd() {
        controller.open(btc, usd)
        settle()
    }

    @Test
    fun open_coinToFiat_convertsOneCoin() {
        openBtcToUsd()

        assertEquals(LoadStatus.Content, state.status)
        assertEquals("1", state.converter.input)
        assertOutput("100")
    }

    @Test
    fun open_pairWithoutTheCurrencyOfTheApp_knowsPricesOfBothUnitsInIt() {
        val eur = ConverterUnit.Fiat("EUR")
        places.quoteHandler = { id ->
            val prices = if (id == "tether") mapOf("usd" to "1", "eur" to "0.8") else mapOf("usd" to "100")
            ConverterQuote(id, prices.mapValues { BigDecimal(it.value) }, updatedAtMs = 0, serverTimeMs = 0)
        }

        controller.open(btc, eur, base = usd)
        settle()

        val prices = state.converter.quote?.basePrices.orEmpty().mapValues { it.value.stripTrailingZeros() }
        assertEquals(mapOf(btc.key to BigDecimal(100).stripTrailingZeros(), eur.key to BigDecimal("1.25")), prices)
    }

    @Test
    fun onEvent_unitReplacedWhileItsQuoteIsLoading_lateAnswerIsIgnored() {
        val gate = CompletableDeferred<Unit>()
        places.quoteHandler = { id ->
            if (id == "btc") withContext(NonCancellable) { gate.await() }
            quote(id)
        }
        openBtcToUsd()

        controller.onEvent(ConverterEvent.SelectUnit(ConverterSide.Top, eth))
        settle()
        gate.complete(Unit)
        settle()

        assertEquals(eth, state.converter.top)
        assertOutput("50")
    }

    @Test
    fun refresh_newPrice_recalculatesTheSideThatWasNotTyped() {
        openBtcToUsd()
        controller.onEvent(ConverterEvent.Input(ConverterSide.Bottom, "400"))
        prices["btc"] = "200"

        controller.refresh()
        settle()

        assertEquals("400", state.converter.input)
        assertOutput("2")
    }

    @Test
    fun refresh_failed_keepsTheFormerRateAndCanBeRepeated() {
        openBtcToUsd()
        places.quoteHandler = { throw PlaceRequestException(500) }
        controller.refresh()
        settle()

        assertEquals(LoadStatus.Error, state.status)
        assertOutput("100")
        assertTrue(state.canRetry)

        places.quoteHandler = { quote(it) }
        controller.refresh()
        settle()
        assertEquals(LoadStatus.Content, state.status)
        assertFalse(state.canRetry)
    }

    @Test
    fun onResume_quoteOlderThanItsTtl_isAskedAgain() {
        openBtcToUsd()
        prices["btc"] = "200"

        controller.onResume()
        settle()
        assertOutput("100")

        scheduler.advanceTimeBy(2.minutes)
        controller.onResume()
        settle()
        assertOutput("200")
    }

    @Test
    fun onResume_quoteAgedPastStaleAndRefetchFails_rateIsStale() {
        openBtcToUsd()
        assertFalse(state.converter.isRateStale)
        places.quoteHandler = { throw PlaceRequestException(500) }

        scheduler.advanceTimeBy(31.minutes)
        controller.onResume()
        settle()

        assertEquals(LoadStatus.Error, state.status)
        assertOutput("100")
        assertTrue(state.converter.isRateStale)
    }

    @Test
    fun open_coinUnknownToTheServer_hasNoRateInsteadOfAnError() {
        prices.remove("btc")

        openBtcToUsd()

        assertEquals(LoadStatus.Content, state.status)
        assertTrue(state.converter.hasNoRate(ConverterSide.Top))
        assertNull(state.converter.output)
        assertTrue(state.canRetry)
    }

    @Test
    fun open_oneOfTheQuotesIsOld_rateIsStale() {
        places.quoteHandler = { id -> quote(id, updatedAt = if (id == "tether") -31 * 60_000L else 0) }

        openBtcToUsd()

        assertTrue(state.converter.isRateStale)
    }

    @Test
    fun onBalances_insertedBalanceBecomesHidden_clearsBothSides() {
        openBtcToUsd()
        controller.onBalances("account", mapOf(btc.key to BigDecimal("3")))
        controller.insertBalance(ConverterSide.Top)
        settle()
        assertOutput("300")

        controller.onBalances("account", mapOf(btc.key to null))
        settle()

        assertEquals("", state.converter.input)
        assertNull(state.converter.output)
    }

    @Test
    fun onBalances_hiddenAfterTheSumWasRetyped_keepsTheTypedSum() {
        openBtcToUsd()
        controller.onBalances("account", mapOf(btc.key to BigDecimal("3")))
        controller.insertBalance(ConverterSide.Top)
        controller.onEvent(ConverterEvent.Input(ConverterSide.Top, "7"))

        controller.onBalances("account", mapOf(btc.key to null))
        settle()

        assertEquals("7", state.converter.input)
    }

    @Test
    fun onBalances_otherUnitBecomesHidden_keepsTheInsertedSum() {
        openBtcToUsd()
        controller.onBalances("account", mapOf(btc.key to BigDecimal("3"), eth.key to BigDecimal.ONE))
        controller.insertBalance(ConverterSide.Top)

        controller.onBalances("account", mapOf(btc.key to BigDecimal("3"), eth.key to null))
        settle()

        assertEquals("3", state.converter.input)
    }

    @Test
    fun isBalanceHidden_onlyForAUnitOfTheWalletWithoutItsAmount() {
        openBtcToUsd()
        val shown = listOf(mapOf(btc.key to null), mapOf(btc.key to BigDecimal.ONE), emptyMap()).map {
            controller.onBalances("account", it)
            settle()
            state.isBalanceHidden(ConverterSide.Top)
        }

        assertEquals(listOf(true, false, false), shown)
    }

    @Test
    fun insertBalance_hiddenBalance_isIgnored() {
        openBtcToUsd()
        controller.onBalances("account", mapOf(btc.key to null))

        controller.insertBalance(ConverterSide.Top)
        settle()

        assertEquals("1", state.converter.input)
    }
}

package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.data.ExchangeListing
import cash.p.terminal.modules.market.data.UsdRate
import cash.p.terminal.modules.market.home.FakeFormatter
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.MarketCellFactory
import cash.p.terminal.network.pirate.domain.market.CoinTicker
import cash.p.terminal.network.pirate.domain.market.PlaceRequestException
import io.horizontalsystems.core.entities.Currency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoinMarketsProjectorTest {

    private val projector = CoinMarketsProjector(MarketCellFactory(FakeFormatter()), FakeFormatter())

    private fun model(vararg tickers: CoinTicker) = CoinPageModel(
        key = CoinPageKey("a", tab = CoinPageTab.Markets),
        currency = Currency("USD", "$", 2),
        coins = mapOf("a" to CoinData(card = Result.success(coinCard("a", price = "2")))),
        rates = mapOf("usd" to Result.success(UsdRate.One)),
        tickers = mapOf("a" to Result.success(tickers.toList())),
        ratedCurrencies = setOf("usd", "eur"),
    )

    private fun CoinPageModel.listed(vararg listings: ExchangeListing) =
        copy(listings = mapOf("a" to listings.toList()))

    private fun listing(exchange: String, isVerified: Boolean = false, base: String = "A", tradeUrl: String? = null) =
        ExchangeListing(exchange, logoUrl = null, isVerified, base, tradeUrl)

    private fun CoinPageModel.row() = projector.project(this).rows.single()

    @Test
    fun groups_moreThanThreeQuotes_twoBiggestAndTheRestTogether() {
        val markets = projector.project(
            model(
                ticker(quote = "btc", percent = "5"), ticker(quote = "usdt", percent = "30"),
                ticker(quote = "usd", percent = "15"), ticker(quote = "eur", percent = "10"),
                ticker(quote = "USDT", targetId = "bridged-usdt", percent = "40"),
            )
        )

        val groups = markets.groups.map { it.quote to it.share }
        assertEquals(listOf("USDT" to "70%", "USD" to "15%", null to "15%"), groups)
        assertEquals(listOf("USDT", "USD", "EUR", "BTC"), markets.quotes.map { it.quote })
    }

    @Test
    fun groups_threeQuotes_haveNoOthers() {
        val markets = projector.project(model(ticker(quote = "btc"), ticker(quote = "usdt"), ticker(quote = "usd")))

        assertEquals(setOf("BTC", "USDT", "USD"), markets.groups.map { it.quote }.toSet())
    }

    @Test
    fun groups_selectedQuoteIsAmongTheOthers_marksOthers() {
        val quotes = listOf("a1" to "40", "a2" to "30", "a3" to "20", "a4" to "10")
        val model = model(*quotes.map { (quote, percent) -> ticker(quote = quote, percent = percent) }.toTypedArray())
            .withMarketsSettings(MarketsSettings(quote = "A4"))

        assertEquals(listOf(false, false, true), projector.project(model).groups.map { it.isSelected })
    }

    @Test
    fun rows_filtered_keepTheirNumberAndShareOfAllMarkets() {
        val model = model(
            ticker("Small", quote = "btc", volumeUsd = "10", percent = "10"),
            ticker("Big", quote = "usdt", volumeUsd = "60", percent = "60"),
            ticker("Middle", quote = "btc", volumeUsd = "30", percent = "30"),
        ).withMarketsSettings(MarketsSettings(quote = "BTC"))

        val markets = projector.project(model)

        assertEquals(listOf(2 to "30%", 3 to "10%"), markets.rows.map { it.number to it.share })
        assertEquals(2, markets.foundCount)
        assertEquals(listOf("60%", "40%"), markets.groups.map { it.share })
    }

    @Test
    fun rows_portions_offerOnlyWhatIsLeft() {
        val model = model(*Array(23) { ticker(volumeUsd = "${100 - it}") })

        val sizes = listOf(10, 20, 30).map { shown ->
            projector.project(model.copy(shownMarkets = shown)).let { it.rows.size to it.nextPortion }
        }

        assertEquals(listOf(10 to 10, 20 to 3, 23 to 0), sizes)
    }

    @Test
    fun row_missingOrZeroNumbers_areGapsAndGoLast() {
        val empty = ticker("Empty", volumeUsd = null, percent = null, price = null, priceUsd = null)
        val zero = ticker("Zero", volumeUsd = "0", percent = "0", price = "0", priceUsd = "0")

        val rows = projector.project(model(empty, zero, ticker("Live"))).rows

        assertEquals("Live", rows.first().exchange)
        rows.drop(1).forEach { row ->
            assertEquals(List(4) { GAP }, listOf(row.rate, row.volumeFiat, row.volumeCoins, row.share))
            assertNull(row.converterUnit)
        }
    }

    @Test
    fun row_units_changeWhatComesFirst() {
        val model = model(ticker(volumeUsd = "100", priceUsd = "4", percent = "7"))

        val shown = VolumeUnit.entries.associateWith { unit ->
            model.withMarketsSettings(MarketsSettings(unit = unit)).row().let { it.volume to it.secondaryVolume }
        }

        assertEquals("$100" to "25.00000000 A", shown[VolumeUnit.Fiat])
        assertEquals("25.00000000 A" to "$100", shown[VolumeUnit.Coins])
        assertEquals("7%" to "$100", shown[VolumeUnit.Percent])
    }

    @Test
    fun row_coinPaidWithAnotherCoin_canBeComparedAndConverted() {
        val row = model(ticker(quote = "btc", targetId = "bitcoin")).row()

        assertEquals("bitcoin", row.compareCoinId)
        assertEquals(ConverterUnit.Coin("bitcoin", "BTC"), row.converterUnit)
        assertEquals("2 BTC", row.rate)
    }

    @Test
    fun row_currencyQuote_canOnlyBeConvertedAndOnlyWithARate() {
        val euro = model(ticker(quote = "EUR", targetId = "")).row()
        val unknown = model(ticker(quote = "XYZ", targetId = null)).row()

        assertNull(euro.compareCoinId)
        assertEquals(ConverterUnit.Fiat("EUR"), euro.converterUnit)
        assertNull(unknown.compareCoinId)
        assertNull(unknown.converterUnit)
    }

    /** On both sides of a pair `priceUsd` is the USD price of the page coin; `price` is of the base in the quote. */
    @Test
    fun row_coinIsTheQuote_takesTheOtherSideFromTheListingOrLeavesAGap() {
        val model = model(
            ticker(
                "Pancake V3 (BSC)", quote = "a", targetId = "a", price = "35134.47", priceUsd = "0.01936898",
                volumeUsd = "75269", tradeUrl = "url",
            )
        )

        val unknown = model.row()
        val ambiguous = model.listed(
            listing("Pancake V3 (BSC)", base = "ZEC", tradeUrl = "url"),
            listing("Pancake V3 (BSC)", base = "SOL", tradeUrl = "url"),
        ).row()
        val known = model.listed(listing("pancake v3 BSC", base = "ZEC", tradeUrl = "url")).row()

        assertEquals(listOf(GAP, GAP), listOf(unknown.base, unknown.rate))
        assertEquals(GAP, ambiguous.base)
        assertEquals(listOf("ZEC", "A", "35134.47 A"), listOf(known.base, known.quote, known.rate))
        assertEquals("3886059.04905679 A", known.volumeCoins)
        assertNull(known.compareCoinId)
        assertNull(known.converterUnit)
    }

    @Test
    fun topMarket_coinIsTheQuoteOfTheBusiest_namesTheOtherSideOrTakesTheNextMarket() {
        val model = model(
            ticker(
                "Pancake V3 (BSC)", quote = "a", targetId = "a", volumeUsd = "900", percent = "60", tradeUrl = "url"
            ),
            ticker("Binance", volumeUsd = "100", percent = "7"),
        )

        val unknown = projector.topMarket(model)
        val known = projector.topMarket(model.listed(listing("pancake v3 BSC", base = "ZEC", tradeUrl = "url")))

        assertEquals(TopMarketAnswer("Binance", "A/USDT", "7%"), unknown)
        assertEquals(TopMarketAnswer("Pancake V3 (BSC)", "ZEC/A", "60%"), known)
    }

    @Test
    fun verified_filter_matchesNamesSpelledDifferently() {
        val markets = projector.project(
            model(ticker("Crypto.com Exchange"), ticker("Shady"))
                .listed(listing("crypto com exchange", isVerified = true), listing("Shady"))
                .withMarketsSettings(MarketsSettings(verifiedOnly = true))
        )

        assertEquals(listOf("Crypto.com Exchange" to true), markets.rows.map { it.exchange to it.isVerified })
    }

    @Test
    fun verified_listingsAreNotLoaded_noMarksAndNoFilter() {
        val markets = projector.project(
            model(ticker("Binance")).withMarketsSettings(MarketsSettings(verifiedOnly = true))
        )

        assertFalse(markets.canFilterVerified)
        assertNull(markets.rows.single().isVerified)
    }

    @Test
    fun verified_noExchangeOfTheCoinIsVerified_noFilter() {
        val markets = projector.project(
            model(ticker("Shady"))
                .listed(listing("Shady"), listing("Binance", isVerified = true))
                .withMarketsSettings(MarketsSettings(verifiedOnly = true))
        )

        assertFalse(markets.canFilterVerified)
        assertEquals(listOf("Shady"), markets.rows.map { it.exchange })
    }

    @Test
    fun status_noMarketsAndFailedRequest_areToldApart() {
        val failed = model().copy(tickers = mapOf("a" to Result.failure(PlaceRequestException(500))))

        assertEquals(LoadStatus.Error, projector.project(failed).status)
        assertEquals(LoadStatus.Content, projector.project(model()).status)
        assertTrue(projector.project(model()).quotes.isEmpty())
    }
}

package cash.p.terminal.modules.market.converter

/** Units are told apart by [key] (coin id or fiat code), never by ticker. */
sealed interface ConverterUnit {
    val key: String

    /** Key of this unit in a coin's price map; null when coins are not priced in it. */
    val priceCode: String?

    data class Coin(val id: String, val symbol: String) : ConverterUnit {
        override val key get() = "coin:$id"
        override val priceCode get() = QUOTE_CODES[id]
    }

    data class Fiat(val code: String) : ConverterUnit {
        override val key get() = "fiat:${code.lowercase()}"
        override val priceCode get() = code.lowercase()
    }
}

/** By coin id: a ticker can belong to an unrelated coin. */
internal val QUOTE_CODES = mapOf("bitcoin" to "btc", "ethereum" to "eth")

package cash.p.terminal.wallet.amount

import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.strings.helpers.WithTranslatableTitle
import kotlinx.coroutines.flow.StateFlow

/** The name of a constant is its stored form. */
enum class BitcoinUnit(val code: String) : WithTranslatableTitle {
    Btc("BTC"),
    Sats("sats");

    override val title: TranslatableString
        get() = TranslatableString.PlainString(code)

    companion object {
        fun fromName(name: String?): BitcoinUnit = entries.firstOrNull { it.name == name } ?: Btc
    }
}

interface BitcoinUnitProvider {
    val bitcoinUnitFlow: StateFlow<BitcoinUnit>
}

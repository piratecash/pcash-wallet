package cash.p.terminal.wallet.amount

import io.horizontalsystems.core.AmountInputResult
import io.horizontalsystems.core.entities.BlockchainType
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertEquals

class AmountUnitTest {

    private val sats = amountUnit(BlockchainType.Bitcoin, "BTC", 8, BitcoinUnit.Sats)
    private val btc = amountUnit(BlockchainType.Bitcoin, "BTC", 8, BitcoinUnit.Btc)

    @Test
    fun conversion_sats_isExactBothWays() {
        mapOf(
            "0" to "0",
            "0.00000001" to "1",
            "0.0000005" to "50",
            "0.00384304" to "384304",
            "1" to "100000000",
            "100" to "10000000000",
            "21000000" to "2100000000000000",
        ).forEach { (coins, units) ->
            assertEquals(units, sats.fromCoin(BigDecimal(coins)).toPlainString())
            assertEquals(BigDecimal(coins), sats.toCoin(BigDecimal(units)))
        }
    }

    @Test
    fun conversion_btc_keepsTheValueUntouched() {
        val value = BigDecimal("1.500")

        assertEquals(value, btc.fromCoin(value))
        assertEquals(value, btc.toCoin(value))
    }

    @Test
    fun amountUnit_satsChosen_appliesToBitcoinBlockchainOnly() {
        assertEquals("sats", sats.code)
        assertEquals(0, sats.decimals)
        assertEquals(8, sats.coinDecimals)

        listOf(BlockchainType.Thorchain, BlockchainType.fromUid("zano"), BlockchainType.Litecoin, null).forEach {
            assertEquals(AmountUnit("BTC", 8), amountUnit(it, "BTC", 8, BitcoinUnit.Sats))
        }
    }

    @Test
    fun amountUnit_btcChosen_keepsCodeAndDecimals() {
        assertEquals(AmountUnit("BTC", 8), btc)
        assertEquals(8, btc.decimals)
    }

    @Test
    fun parse_sats_returnsCoins() {
        mapOf("1" to "0.00000001", "1240000" to "0.0124", "1 240 000" to "0.0124", "100000000" to "1").forEach {
            assertEquals(AmountInputResult.Valid(BigDecimal(it.value)), sats.parse(it.key))
        }
        assertEquals(AmountInputResult.Empty, sats.parse(""))
    }

    @Test
    fun parse_satsWithSeparatorOrNotANumber_isInvalid() {
        listOf("0.005", "1,000", "1000.", "100.00", "+1", "1e3", "abc").forEach {
            assertEquals(AmountInputResult.Invalid, sats.parse(it), it)
        }
    }

    @Test
    fun parse_btc_acceptsSeparatorsUpToCoinDecimals() {
        assertEquals(AmountInputResult.Valid(BigDecimal("0.005")), btc.parse("0,005"))
        assertEquals(AmountInputResult.Invalid, btc.parse("0.123456789"))
    }

    @Test
    fun fromName_unknownOrMissing_isBtc() {
        assertEquals(BitcoinUnit.Sats, BitcoinUnit.fromName("Sats"))
        assertEquals(BitcoinUnit.Btc, BitcoinUnit.fromName("Bits"))
        assertEquals(BitcoinUnit.Btc, BitcoinUnit.fromName(null))
    }
}

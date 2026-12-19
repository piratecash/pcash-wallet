package cash.p.terminal.modules.multiswap

import cash.p.terminal.entities.CoinValue
import cash.p.terminal.modules.send.SendModule
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.entities.CurrencyValue
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SwapTotalDebitTest {

    private val ethereum = Blockchain(BlockchainType.Ethereum, "Ethereum", null)
    private val ton = Blockchain(BlockchainType.Ton, "The Open Network", null)
    private val eth = Token(Coin("ethereum", "Ethereum", "ETH"), ethereum, TokenType.Native, 18)
    private val usdt = Token(Coin("tether", "Tether", "USDT"), ethereum, TokenType.Eip20("0xdac17f"), 6)
    private val toncoin = Token(Coin("toncoin", "Toncoin", "TON"), ton, TokenType.Native, 9)
    private val jetton = Token(Coin("tether", "Tether", "USDT"), ton, TokenType.Jetton("0:usdt"), 6)
    private val usd = Currency("USD", "$", 2)

    @Test
    fun swapTotalDebit_feeInSameCoin_sumsIntoOneValueWithFiat() {
        val total = debit(eth, "1.5", null, rate = "2000", fee = amount(eth, "0.0004", fiat = "0.8"))

        assertParts(total, eth to "1.5004")
        assertDecimal("3000.8", total.fiat)
    }

    @Test
    fun swapTotalDebit_feeInOtherCoin_listsBothWithoutSumming() {
        val total = debit(usdt, "120", null, rate = "1", fee = amount(eth, "0.0004", fiat = "0.59"))

        assertParts(total, usdt to "120", eth to "0.0004")
        assertDecimal("120.59", total.fiat)
    }

    @Test
    fun swapTotalDebit_noFee_returnsNull() {
        assertNull(swapTotalDebit(usdt, BigDecimal("120"), null, BigDecimal.ONE, null, null))
    }

    @Test
    fun swapTotalDebit_amountInMaxSameCoin_debitsMaximum() {
        val total = debit(eth, "1", amountInMax = "1.02", rate = "2000", fee = amount(eth, "0.0004", fiat = "0.8"))

        assertParts(total, eth to "1.0204")
        assertDecimal("2040.8", total.fiat)
    }

    @Test
    fun swapTotalDebit_amountInMaxOtherCoin_debitsMaximum() {
        val total = debit(usdt, "120", amountInMax = "121.5", rate = "1", fee = amount(eth, "0.0004", fiat = "0.59"))

        assertParts(total, usdt to "121.5", eth to "0.0004")
        assertDecimal("122.09", total.fiat)
    }

    @Test
    fun swapTotalDebit_noPrice_hidesFiat() {
        val total = debit(usdt, "120", null, rate = null, fee = amount(eth, "0.0004", fiat = "0.59"))

        assertParts(total, usdt to "120", eth to "0.0004")
        assertNull(total.fiat)
    }

    @Test
    fun swapTotalDebit_zeroPrice_hidesFiat() {
        val total = debit(usdt, "120", null, rate = "0", fee = amount(eth, "0.0004", fiat = "0.59"))

        assertNull(total.fiat)
    }

    @Test
    fun swapTotalDebit_unknownFeeFiat_hidesFiat() {
        val total = debit(usdt, "120", null, rate = "1", fee = amount(eth, "0.0004", fiat = null))

        assertNull(total.fiat)
    }

    // Fixture of SendTransactionServiceTonSwapTest: offer 0.5747 + gas 0.24 + pTON 0.01 + fee 0.01.
    @Test
    fun swapTotalDebit_tonInWithTotalNativeDebit_showsRequiredTonOnly() {
        val total = debit(
            toncoin, "0.5747", null, rate = "2",
            fee = amount(toncoin, "0.24", fiat = "0.48"),
            totalNativeDebit = amount(toncoin, "0.8347", fiat = "1.6694"),
        )

        assertParts(total, toncoin to "0.8347")
        assertDecimal("1.6694", total.fiat)
    }

    @Test
    fun swapTotalDebit_jettonInWithTotalNativeDebit_listsJettonAndRequiredTon() {
        val total = debit(
            jetton, "120", null, rate = "1",
            fee = amount(toncoin, "0.24", fiat = "0.48"),
            totalNativeDebit = amount(toncoin, "0.8347", fiat = "1.6694"),
        )

        assertParts(total, jetton to "120", toncoin to "0.8347")
        assertDecimal("121.6694", total.fiat)
    }

    @Test
    fun swapTotalDebit_tonInWithZeroTonPrice_hidesFiat() {
        val total = debit(
            toncoin, "0.5747", null, rate = "0",
            fee = amount(toncoin, "0.24", fiat = "0"),
            totalNativeDebit = amount(toncoin, "0.8347", fiat = "0"),
        )

        assertParts(total, toncoin to "0.8347")
        assertNull(total.fiat)
    }

    @Test
    fun swapTotalDebit_jettonInWithZeroTonPrice_hidesFiat() {
        val total = debit(
            jetton, "120", null, rate = "1",
            fee = amount(toncoin, "0.24", fiat = "0"),
            totalNativeDebit = amount(toncoin, "0.8347", fiat = "0"),
        )

        assertParts(total, jetton to "120", toncoin to "0.8347")
        assertNull(total.fiat)
    }

    private fun debit(
        tokenIn: Token,
        amountIn: String,
        amountInMax: String?,
        rate: String?,
        fee: SendModule.AmountData,
        totalNativeDebit: SendModule.AmountData? = null,
    ): SwapTotalDebit = assertNotNull(
        swapTotalDebit(
            tokenIn = tokenIn,
            amountIn = BigDecimal(amountIn),
            amountInMax = amountInMax?.let(::BigDecimal),
            tokenInRate = rate?.let(::BigDecimal),
            networkFee = fee,
            totalNativeDebit = totalNativeDebit,
        )
    )

    private fun amount(token: Token, value: String, fiat: String?) = SendModule.AmountData(
        SendModule.AmountInfo.CoinValueInfo(CoinValue(token, BigDecimal(value))),
        fiat?.let { SendModule.AmountInfo.CurrencyValueInfo(CurrencyValue(usd, BigDecimal(it))) },
    )

    private fun assertParts(total: SwapTotalDebit, vararg expected: Pair<Token, String>) {
        assertEquals(expected.map { it.first.coin.uid }, total.parts.map { it.coin.uid })
        expected.zip(total.parts).forEach { (exp, actual) -> assertDecimal(exp.second, actual.value) }
    }

    private fun assertDecimal(expected: String, actual: BigDecimal?) {
        assertEquals(0, BigDecimal(expected).compareTo(assertNotNull(actual)), "expected $expected, was $actual")
    }
}

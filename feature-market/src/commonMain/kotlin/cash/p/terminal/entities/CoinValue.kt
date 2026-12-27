package cash.p.terminal.entities

import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import cash.p.terminal.wallet.entities.Coin
import io.horizontalsystems.core.entities.BlockchainType
import java.math.BigDecimal
import java.math.BigInteger

data class CoinValue(
    val coin: Coin,
    val decimal: Int,
    val value: BigDecimal,
    val blockchainType: BlockchainType? = null,
) {

    constructor(token: Token, value: BigDecimal) : this(token.coin, token.decimals, value, token.blockchainType)

    override fun equals(other: Any?): Boolean {
        if (other is CoinValue) {
            return coin.uid == other.coin.uid && value == other.value
        }

        return super.equals(other)
    }

    override fun hashCode(): Int {
        var result = coin.uid.hashCode()
        result = 31 * result + value.hashCode()
        return result
    }

    fun getFormattedFull(): String {
        val formatter = getKoinInstance<CoinAmountFormatter>()
        return formatter.full(value, formatter.unit(blockchainType, coin.code, 8))
    }
}

fun BigDecimal.isMaxValue(decimals: Int): Boolean {
    //biggest number in Ethereum platform
    val max256BitsNumber = BigInteger(
        "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff",
        16
    ).toBigDecimal().movePointLeft(decimals).stripTrailingZeros()
    return this == max256BitsNumber
}

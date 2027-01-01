package cash.p.terminal.network.binance.api

import cash.p.terminal.network.binance.data.TokenBalance
import co.touchlab.kermit.Logger
import java.math.BigInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val logger = Logger.withTag("BinanceApi")

internal class BinanceApiImpl(
    private val ethereumRpcApi: EthereumRpcApi
) : BinanceApi {
    private companion object Companion {
        val QUANTITY = Regex("0x[0-9a-fA-F]+")

        val BINANCE_BSC_URL_LIST = listOf(
            "https://bsc-dataseed.binance.org/",
            "https://bsc-dataseed1.defibit.io/",
            "https://bsc-dataseed1.ninicoin.io/",
            "https://bsc-dataseed2.defibit.io/",
            "https://bsc-dataseed3.defibit.io/",
            "https://bsc-dataseed4.defibit.io/",
            "https://bsc-dataseed2.ninicoin.io/",
            "https://bsc-dataseed3.ninicoin.io/",
            "https://bsc-dataseed4.ninicoin.io/",
            "https://bsc-dataseed1.binance.org/",
            "https://bsc-dataseed2.binance.org/",
            "https://bsc-dataseed3.binance.org/",
            "https://bsc-dataseed4.binance.org/"
        )
    }

    override suspend fun getTokenBalance(
        contractAddress: String,
        walletAddress: String
    ): TokenBalance? = withContext(Dispatchers.IO) {
        firstValidAnswer(
            call = { url -> ethereumRpcApi.getTokenBalance(url, contractAddress, walletAddress) },
            parse = { TokenBalance.fromHexBalance(it, TokenBalance.PIRATE_DECIMALS) },
        )
    }

    override suspend fun getTokenBalanceUnits(
        contractAddress: String,
        walletAddress: String,
        blockTag: String
    ): BigInteger? = firstValidAnswer(
        call = { url -> ethereumRpcApi.getTokenBalanceAt(url, contractAddress, walletAddress, blockTag) },
        parse = { it.toQuantity() },
    )

    override suspend fun headBlock(): Long? = firstValidAnswer(
        call = { url -> ethereumRpcApi.blockNumber(url) },
        parse = { it.toLongQuantity() },
    )

    override suspend fun blockTimestamp(block: Long): Long? = firstValidAnswer(
        call = { url -> ethereumRpcApi.blockTimestamp(url, block) },
        parse = { it.toLongQuantity() },
    )

    override suspend fun transactionCount(address: String, blockTag: String): Long? = firstValidAnswer(
        call = { url -> ethereumRpcApi.transactionCount(url, address, blockTag) },
        parse = { it.toLongQuantity() },
    )

    override suspend fun isTransactionMined(txHash: String, from: String, nonce: Long): Boolean =
        firstValidAnswer(
            call = { url -> ethereumRpcApi.transactionByHash(url, txHash) },
            parse = { tx ->
                if (!tx.found || tx.blockNumberHex == null) {
                    false
                } else {
                    tx.blockNumberHex.toLongQuantity()
                    val txFrom = requireNotNull(tx.from)
                    val txNonce = requireNotNull(tx.nonceHex).toLongQuantity()
                    txFrom.equals(from, ignoreCase = true) && txNonce == nonce
                }
            },
        ) ?: false

    // An answer that does not parse counts as a node failure and falls over to the next node.
    private suspend fun <R, T> firstValidAnswer(
        call: suspend (String) -> R?,
        parse: (R) -> T,
    ): T? {
        for (url in BINANCE_BSC_URL_LIST) {
            try {
                call(url)?.let { return parse(it) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                logger.d(throwable) { "Error for url: $url" }
            }
        }
        return null
    }

    private fun String.toQuantity(): BigInteger {
        require(QUANTITY.matches(this)) { "not a hex quantity" }
        return BigInteger(removePrefix("0x"), 16)
    }

    // BigInteger.longValueExact() is missing below Android API 31.
    private fun String.toLongQuantity(): Long {
        val quantity = toQuantity()
        require(quantity.bitLength() < Long.SIZE_BITS) { "quantity exceeds Long" }
        return quantity.toLong()
    }
}

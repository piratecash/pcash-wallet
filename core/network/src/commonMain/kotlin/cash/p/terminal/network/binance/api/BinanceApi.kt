package cash.p.terminal.network.binance.api

import cash.p.terminal.network.binance.data.TokenBalance
import java.math.BigInteger

interface BinanceApi{
    suspend fun getTokenBalance(
        contractAddress: String,
        walletAddress: String
    ): TokenBalance?

    /** Raw base units; [blockTag] is a hex block number, `latest` or `pending`. */
    suspend fun getTokenBalanceUnits(
        contractAddress: String,
        walletAddress: String,
        blockTag: String
    ): BigInteger?

    suspend fun headBlock(): Long?

    suspend fun blockTimestamp(block: Long): Long?

    suspend fun transactionCount(address: String, blockTag: String): Long?

    suspend fun isTransactionMined(txHash: String, from: String, nonce: Long): Boolean
}

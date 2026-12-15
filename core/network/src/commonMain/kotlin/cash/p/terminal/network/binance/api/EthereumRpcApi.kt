package cash.p.terminal.network.binance.api

interface EthereumRpcApi {
    suspend fun getTokenBalance(
        rpcUrl: String,
        contractAddress: String,
        walletAddress: String
    ): String?

    /** [blockTag] is a hex block number, `latest` or `pending`. */
    suspend fun getTokenBalanceAt(
        rpcUrl: String,
        contractAddress: String,
        walletAddress: String,
        blockTag: String
    ): String?

    suspend fun getCode(
        rpcUrl: String,
        address: String
    ): String?

    suspend fun blockNumber(rpcUrl: String): String?

    suspend fun blockTimestamp(rpcUrl: String, block: Long): String?

    suspend fun transactionCount(rpcUrl: String, address: String, blockTag: String): String?
}

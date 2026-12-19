package cash.p.terminal.network.baltex.api

object BaltexHelper {
    const val BALTEX_URL = "baltex.io"

    fun getViewTransactionUrl(transactionId: String): String {
        return "https://app.baltex.io/en/standard/exchange/$transactionId"
    }
}

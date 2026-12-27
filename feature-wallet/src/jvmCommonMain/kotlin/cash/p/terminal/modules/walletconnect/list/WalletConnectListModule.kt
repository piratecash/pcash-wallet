package cash.p.terminal.modules.walletconnect.list

object WalletConnectListModule {

    data class SessionViewItem(
        val sessionTopic: String,
        val title: String,
        val subtitle: String,
        val url: String,
        val imageUrl: String?,
        val pendingRequestsCount: Int = 0,
    )

    /** The scheme is checked too: a payment link may have "@2" in its memo. */
    fun isConnectionUri(text: String): Boolean =
        text.trim().startsWith("wc:", ignoreCase = true) && text.contains("@2")

}

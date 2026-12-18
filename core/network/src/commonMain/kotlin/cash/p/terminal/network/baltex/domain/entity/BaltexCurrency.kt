package cash.p.terminal.network.baltex.domain.entity

data class BaltexCurrency(
    val ticker: String,
    val network: String,
    val isNative: Boolean,
    val contractAddress: String?,
)

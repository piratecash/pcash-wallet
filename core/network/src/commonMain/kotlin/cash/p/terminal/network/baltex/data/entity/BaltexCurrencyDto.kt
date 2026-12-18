package cash.p.terminal.network.baltex.data.entity

import kotlinx.serialization.Serializable

// Only the fields the client uses: the rest of the ~1.4 MB catalog is skipped while decoding.
@Serializable
internal data class BaltexCurrencyDto(
    val ticker: String,
    val network: String,
    val isNative: Boolean = false,
    val contractAddress: String? = null,
    val enabled: Boolean = false,
)

package cash.p.terminal.network.pirate.data.entity

import cash.p.terminal.network.data.serializers.BigDecimalSerializer
import cash.p.terminal.network.data.serializers.ISO8601InstantSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.time.Instant

@Serializable
internal data class StakeDataDto(
    val stakes: List<StakeDto>,
    val meta: StakeMetaDto? = null,
)

@Serializable
internal data class StakeMetaDto(
    @SerialName("total_count")
    val totalCount: Int? = null,
)

@Serializable
data class StakeDto(
    val id: Long,
    val type: String,
    @Serializable(with = BigDecimalSerializer::class)
    val balance: BigDecimal,
    @Serializable(with = BigDecimalSerializer::class)
    val amount: BigDecimal,
    @Serializable(with = ISO8601InstantSerializer::class)
    @SerialName("created_at")
    val createdAt: Instant,
    @SerialName("balance_price")
    val balancePrice: Map<String, String>?,

    @SerialName("amount_price")
    val amountPrice: Map<String, String>?,
    val payout: StakePayoutDto? = null,
)

@Serializable
data class StakePayoutDto(
    val status: String? = null,
    val txid: String? = null,
    @SerialName("sent_at")
    val sentAt: String? = null,
    @SerialName("confirmed_at")
    val confirmedAt: String? = null,
)

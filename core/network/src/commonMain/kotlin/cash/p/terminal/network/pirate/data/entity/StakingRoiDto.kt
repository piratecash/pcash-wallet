package cash.p.terminal.network.pirate.data.entity

import cash.p.terminal.network.data.serializers.BigDecimalSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.math.BigDecimal

@Serializable
internal data class StakingRoiDto(
    @Serializable(with = BigDecimalSerializer::class)
    val roi: BigDecimal? = null,
    @SerialName("roi_status")
    val roiStatus: String? = null,
)

package cash.p.terminal.network.pirate.data.entity

import cash.p.terminal.network.data.serializers.BigDecimalSerializer
import kotlinx.serialization.Serializable
import java.math.BigDecimal

@Serializable
internal data class MasternodeReservesDto(
    val nodes: List<MasternodeDto>,
)

@Serializable
internal data class MasternodeDto(
    val id: String,
    val name: String,
    val type: String,
    val status: String,
    @Serializable(with = BigDecimalSerializer::class)
    val collateral: BigDecimal? = null,
    val nextPayment: String? = null,
)

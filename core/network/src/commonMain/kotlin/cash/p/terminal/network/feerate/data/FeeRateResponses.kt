package cash.p.terminal.network.feerate.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class MempoolPreciseFees(
    val fastestFee: Double,
    val halfHourFee: Double,
    val hourFee: Double,
    val minimumFee: Double,
)

@Serializable
internal data class BlockstreamEstimates(
    @SerialName("1") val nextBlock: Double,
    @SerialName("3") val threeBlocks: Double,
    @SerialName("6") val sixBlocks: Double,
    @SerialName("1008") val week: Double,
)

@Serializable
internal data class BlockCypherChain(
    @SerialName("high_fee_per_kb") val highFeePerKb: Long = 10_000,
)

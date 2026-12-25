package cash.p.terminal.network.pirate.data.entity

import cash.p.terminal.network.data.serializers.BigDecimalSerializer
import kotlinx.serialization.Serializable
import java.math.BigDecimal

@Serializable
data class CalculatorDataDto(
    val day: CalculatorItemDataDto,
    val week: CalculatorItemDataDto,
    val month: CalculatorItemDataDto,
    val year: CalculatorItemDataDto
)

@Serializable
data class CalculatorItemDataDto(
    @Serializable(with = BigDecimalSerializer::class)
    val amount: BigDecimal,
    val price: Map<String, Double>,
)

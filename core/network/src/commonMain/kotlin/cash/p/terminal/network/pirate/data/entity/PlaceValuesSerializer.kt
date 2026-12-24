package cash.p.terminal.network.pirate.data.entity

import kotlinx.serialization.KSerializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal

/** Currency → number object; null and non-numeric values are dropped, a non-object (`[]`) is an empty map. */
internal object PlaceValuesSerializer : KSerializer<Map<String, BigDecimal>> {
    override val descriptor = JsonElement.serializer().descriptor

    override fun deserialize(decoder: Decoder): Map<String, BigDecimal> {
        val element = (decoder as JsonDecoder).decodeJsonElement()
        return (element as? JsonObject).orEmpty().mapNotNull { (currency, value) ->
            val number = (value as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.toBigDecimalOrNull()
            number?.let { currency to it }
        }.toMap()
    }

    override fun serialize(encoder: Encoder, value: Map<String, BigDecimal>) {
        throw UnsupportedOperationException("Decode-only serializer")
    }
}

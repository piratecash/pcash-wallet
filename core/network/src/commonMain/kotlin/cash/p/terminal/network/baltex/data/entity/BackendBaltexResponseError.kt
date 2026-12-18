package cash.p.terminal.network.baltex.data.entity

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

@Serializable
class BackendBaltexResponseError(
    val statusCode: Int? = null,
    val error: String? = null,
    // A string, an array of validation messages or an object.
    @SerialName("message")
    val details: JsonElement? = null,
) : Throwable() {
    override val message: String?
        get() = when (val details = details) {
            is JsonPrimitive -> details.contentOrNull
            is JsonArray -> details.joinToString("; ") { (it as? JsonPrimitive)?.contentOrNull ?: it.toString() }
            is JsonObject -> details.toString()
            null -> null
        }
}

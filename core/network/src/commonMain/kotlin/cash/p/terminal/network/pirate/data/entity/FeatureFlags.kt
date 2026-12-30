package cash.p.terminal.network.pirate.data.entity

import cash.p.terminal.network.data.serializers.FlexibleNullableBigDecimalSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import java.math.BigDecimal

/** The defaults apply until the server answers, and to every field its answer lacks. */
@Serializable
data class FeatureFlags(
    val sdk: SdkFlags = SdkFlags(),
    val cex: CexFlags = CexFlags(),
    @SerialName("cex_providers")
    val cexProviders: Map<String, CexProviderFlags> = mapOf(
        "changenow" to CexProviderFlags(enabled = true, fixedRateEnabled = true),
        "quickex" to CexProviderFlags(enabled = true),
        "exolix" to CexProviderFlags(enabled = false),
        "baltex" to CexProviderFlags(enabled = true, fixedRateEnabled = true),
        "yifi" to CexProviderFlags(enabled = false),
        "p_changelly" to CexProviderFlags(enabled = true),
    ),
    val markets: MarketsFlags = MarketsFlags(),
) {
    /** Swaps worth less are not sent to the provider. Its own minimum wins even when it is below the common one. */
    fun cexMinAmountUsd(providerId: String): BigDecimal =
        cexProviders[providerId]?.minAmountUsd ?: cex.minAmountUsd ?: DEFAULT_CEX_MIN_AMOUNT_USD

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        /** Throws when [text] is not a JSON object or one of its known fields has a wrong type. */
        fun parse(text: String): FeatureFlags {
            val defaults = json.encodeToJsonElement(FeatureFlags()).jsonObject
            return json.decodeFromJsonElement(defaults.overriddenBy(json.parseToJsonElement(text).jsonObject))
        }
    }
}

@Serializable
data class SdkFlags(val zcash: ZcashFlags = ZcashFlags())

/** @property saplingPauseDate ISO date without a time zone; null when there is nothing to warn about. */
@Serializable
data class ZcashFlags(
    @SerialName("sapling_pause_date")
    val saplingPauseDate: String? = "2027-01-12",
)

private val DEFAULT_CEX_MIN_AMOUNT_USD = BigDecimal.ONE

@Serializable
data class CexFlags(
    @SerialName("min_amount_usd")
    @Serializable(with = FlexibleNullableBigDecimalSerializer::class)
    val minAmountUsd: BigDecimal? = DEFAULT_CEX_MIN_AMOUNT_USD,
)

/** @property minAmountUsd null when the provider has no minimum of its own and the common one applies. */
@Serializable
data class CexProviderFlags(
    val enabled: Boolean = true,
    @SerialName("fixed_rate_enabled")
    val fixedRateEnabled: Boolean = true,
    @SerialName("min_amount_usd")
    @Serializable(with = FlexibleNullableBigDecimalSerializer::class)
    val minAmountUsd: BigDecimal? = null,
)

@Serializable
data class MarketsFlags(val enabled: Boolean = true)

private fun JsonObject.overriddenBy(answer: JsonObject): JsonObject = JsonObject(
    this + answer.mapValues { (key, value) ->
        val default = this[key]
        if (default is JsonObject && value is JsonObject) default.overriddenBy(value) else value
    }
)

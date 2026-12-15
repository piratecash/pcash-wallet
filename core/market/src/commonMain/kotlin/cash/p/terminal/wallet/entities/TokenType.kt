package cash.p.terminal.wallet.entities

import io.horizontalsystems.core.common.CommonParcelable
import io.horizontalsystems.core.common.CommonParcelize

sealed class TokenType : CommonParcelable {

    enum class Derivation {
        Bip44,
        Bip49,
        Bip84,
        Bip86,
    }

    enum class AddressType {
        Type0,
        Type145,
    }

    enum class AddressSpecType {
        Shielded,
        Transparent,
        Unified,
    }

    @CommonParcelize
    object Native : TokenType()

    /**
     * Litecoin-only MWEB account type.
     */
    @CommonParcelize
    object Mweb : TokenType()

    @CommonParcelize
    data class Derived(val derivation: Derivation) : TokenType()

    @CommonParcelize
    data class AddressTyped(val type: AddressType) : TokenType()

    @CommonParcelize
    data class AddressSpecTyped(val type: AddressSpecType) : TokenType()

    @CommonParcelize
    data class Eip20(val address: String) : TokenType()

    @CommonParcelize
    data class Trc10(val assetId: String) : TokenType()

    @CommonParcelize
    data class Spl(val address: String) : TokenType()

    @CommonParcelize
    data class Jetton(val address: String) : TokenType()

    @CommonParcelize
    object TonW5Native : TokenType()

    @CommonParcelize
    data class TonW5Jetton(val address: String) : TokenType()

    @CommonParcelize
    data class Asset(val code: String, val issuer: String) : TokenType()

    @CommonParcelize
    data class ThorchainAsset(val denom: String) : TokenType()

    @CommonParcelize
    data class Unsupported(val type: String, val reference: String) : TokenType()

    val id: String
        get() {
            val parts = when (this) {
                Native -> listOf("native")
                Mweb -> listOf("mweb")
                is Eip20 -> listOf("eip20", address)
                is Trc10 -> listOf("trc10", assetId)
                is Spl -> listOf("spl", address)
                is Jetton -> listOf("the-open-network", address)
                TonW5Native -> listOf("ton_w5_native")
                is TonW5Jetton -> listOf("ton_w5_jetton", address)
                is Asset -> listOf("stellar", "$code-$issuer")
                is ThorchainAsset -> listOf("thorchain", denom)
                is AddressTyped -> listOf("address_type", type.name.lowercase())
                is AddressSpecTyped -> listOf("address_spec_type", type.name.lowercase())
                is Derived -> listOf("derived", derivation.name.lowercase())
                is Unsupported -> if (reference.isNotBlank()) {
                    listOf("unsupported", type, reference)
                } else {
                    listOf("unsupported", type)
                }
            }
            return parts.joinToString(":")
        }

    val values: Value
        get() = when (this) {
            is Native -> Value("native", "")
            Mweb -> Value("mweb", "")
            is Eip20 -> Value("eip20", address)
            is Trc10 -> Value("trc10", assetId)
            is Spl -> Value("spl", address)
            is Jetton -> Value("the-open-network", address)
            TonW5Native -> Value("ton_w5_native", "")
            is TonW5Jetton -> Value("ton_w5_jetton", address)
            is Asset -> Value("stellar", "$code-$issuer")
            is ThorchainAsset -> Value("thorchain", denom)
            is AddressTyped -> Value("address_type", type.name)
            is AddressSpecTyped -> Value("address_spec_type", type.name)
            is Derived -> Value("derived", derivation.name)
            is Unsupported -> Value(type, reference)
        }

    data class Value(
        val type: String,
        val reference: String
    )

    companion object {

        fun fromType(type: String, reference: String = ""): TokenType {
            when (type) {
                "native" -> return Native
                "mweb" -> return Mweb
                "ton_w5_native" -> return TonW5Native

                "eip20" -> {
                    if (reference.isNotBlank()) {
                        return Eip20(reference)
                    }
                }

                "trc10" -> if (reference.isNotBlank()) return Trc10(reference)

                "spl" -> {
                    if (reference.isNotBlank()) {
                        return Spl(reference)
                    }
                }

                "the-open-network" -> {
                    if (reference.isNotBlank()) {
                        return Jetton(reference)
                    }
                }

                "ton_w5_jetton" -> if (reference.isNotBlank()) return TonW5Jetton(reference)

                "stellar" -> {
                    if (reference.isNotBlank()) {
                        val dash = reference.indexOf('-')
                        if (dash > 0 && dash < reference.length - 1) {
                            return Asset(
                                code = reference.substring(0, dash),
                                issuer = reference.substring(dash + 1),
                            )
                        }
                    }
                }

                "thorchain" -> if (reference.isNotBlank()) return ThorchainAsset(reference)

                "address_type" -> {
                    if (reference.isNotBlank()) {
                        try {
                            return AddressTyped(
                                AddressType.valueOf(
                                    reference.lowercase().replaceFirstChar(Char::uppercase)
                                )
                            )
                        } catch (e: IllegalArgumentException) {
                        }
                    }
                }

                "address_spec_type" -> {
                    if (reference.isNotBlank()) {
                        try {
                            return AddressSpecTyped(
                                AddressSpecType.valueOf(
                                    reference.lowercase().replaceFirstChar(Char::uppercase)
                                )
                            )
                        } catch (e: IllegalArgumentException) {
                        }
                    }
                }

                "derived" -> {
                    if (reference.isNotBlank()) {
                        try {
                            return Derived(
                                Derivation.valueOf(
                                    reference.lowercase().replaceFirstChar(Char::uppercase)
                                )
                            )
                        } catch (e: IllegalArgumentException) {
                        }
                    }
                }
            }

            return Unsupported(type, reference)
        }

        fun fromId(id: String): TokenType {
            val chunks = id.split(":", limit = 2)
            val type = chunks[0]
            val reference = chunks.getOrNull(1) ?: ""

            return fromType(type, reference)
        }
    }

}

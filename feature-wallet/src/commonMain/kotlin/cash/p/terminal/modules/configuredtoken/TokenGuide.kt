package cash.p.terminal.modules.configuredtoken

import cash.p.terminal.modules.configuredtoken.VariantDetails.AddressFormat
import cash.p.terminal.modules.configuredtoken.VariantDetails.Network
import cash.p.terminal.modules.configuredtoken.VariantDetails.OwnAddress
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.token_guide_address_starts_with
import cash.p.terminal.resources.token_guide_address_usually_starts_with
import cash.p.terminal.resources.token_guide_badge_new
import cash.p.terminal.resources.token_guide_badge_new_address
import cash.p.terminal.resources.token_guide_badge_old
import cash.p.terminal.resources.token_guide_badge_open
import cash.p.terminal.resources.token_guide_badge_own_network
import cash.p.terminal.resources.token_guide_badge_private
import cash.p.terminal.resources.token_guide_badge_standard
import cash.p.terminal.resources.token_guide_badge_universal
import cash.p.terminal.resources.token_guide_bch_type0
import cash.p.terminal.resources.token_guide_bch_type145
import cash.p.terminal.resources.token_guide_bip84
import cash.p.terminal.resources.token_guide_btc_bip44
import cash.p.terminal.resources.token_guide_btc_bip49
import cash.p.terminal.resources.token_guide_btc_bip86
import cash.p.terminal.resources.token_guide_contract
import cash.p.terminal.resources.token_guide_hint_bch
import cash.p.terminal.resources.token_guide_hint_formats
import cash.p.terminal.resources.token_guide_hint_networks
import cash.p.terminal.resources.token_guide_hint_ton
import cash.p.terminal.resources.token_guide_hint_zcash
import cash.p.terminal.resources.token_guide_intro_bch
import cash.p.terminal.resources.token_guide_intro_cosanta
import cash.p.terminal.resources.token_guide_intro_formats
import cash.p.terminal.resources.token_guide_intro_piratecash
import cash.p.terminal.resources.token_guide_intro_ton
import cash.p.terminal.resources.token_guide_intro_zcash
import cash.p.terminal.resources.token_guide_jetton_address
import cash.p.terminal.resources.token_guide_ltc_bip44
import cash.p.terminal.resources.token_guide_ltc_bip49
import cash.p.terminal.resources.token_guide_ltc_bip86
import cash.p.terminal.resources.token_guide_ltc_mweb
import cash.p.terminal.resources.token_guide_network_bnb
import cash.p.terminal.resources.token_guide_network_own
import cash.p.terminal.resources.token_guide_network_ton
import cash.p.terminal.resources.token_guide_own_address_variant
import cash.p.terminal.resources.token_guide_own_address_version
import cash.p.terminal.resources.token_guide_recommended_for_most
import cash.p.terminal.resources.token_guide_recommended_for_staking
import cash.p.terminal.resources.token_guide_title_formats
import cash.p.terminal.resources.token_guide_title_networks
import cash.p.terminal.resources.token_guide_title_ton
import cash.p.terminal.resources.token_guide_title_zcash
import cash.p.terminal.resources.token_guide_ton_v4r2
import cash.p.terminal.resources.token_guide_ton_w5
import cash.p.terminal.resources.token_guide_zcash_post_quantum
import cash.p.terminal.resources.token_guide_zcash_shielded
import cash.p.terminal.resources.token_guide_zcash_transparent
import cash.p.terminal.resources.token_guide_zcash_unified
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.strings.helpers.TranslatableString.PlainString
import cash.p.terminal.strings.helpers.TranslatableString.ResString
import cash.p.terminal.wallet.PirateContracts
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import org.jetbrains.compose.resources.StringResource

/** Explains the variants of one coin: address formats, wallet versions or networks. */
data class TokenGuide(
    val title: TranslatableString,
    val intro: TranslatableString,
    val variants: List<TokenVariant>,
    val hint: TranslatableString,
    val hintHighlight: String,
)

data class TokenVariant(
    val name: String,
    val badge: TranslatableString,
    val description: TranslatableString,
    val details: VariantDetails,
    val recommendation: StringResource? = null,
    val isPrivate: Boolean = false,
)

sealed interface VariantDetails {
    data class AddressFormat(
        val prefix: String,
        val sample: String,
        val label: StringResource = Res.string.token_guide_address_starts_with,
    ) : VariantDetails

    data class OwnAddress(val text: StringResource, val sample: String? = null) : VariantDetails

    data class Network(
        val blockchainType: BlockchainType,
        val hasStaking: Boolean = false,
        val contract: NetworkContract? = null,
    ) : VariantDetails
}

data class NetworkContract(val label: StringResource, val address: String)

/** Null for a coin with a single variant and for its copies on foreign chains. */
internal val Token.guide: TokenGuide?
    get() = when (type) {
        TokenType.Mweb,
        is TokenType.Derived -> when (blockchainType) {
            BlockchainType.Litecoin -> litecoinGuide
            BlockchainType.Bitcoin -> bitcoinGuide
            else -> null
        }

        is TokenType.AddressTyped -> bitcoinCashGuide
        is TokenType.AddressSpecTyped -> zcashGuide.takeIf { blockchainType == BlockchainType.Zcash }
        TokenType.TonW5Native -> tonGuide
        TokenType.Native -> if (blockchainType == BlockchainType.Ton) tonGuide else networksGuide
        is TokenType.Eip20,
        is TokenType.Jetton,
        is TokenType.TonW5Jetton -> networksGuide

        is TokenType.Spl,
        is TokenType.Asset,
        is TokenType.Trc10,
        is TokenType.ThorchainAsset,
        is TokenType.Unsupported -> null
    }

private val Token.networksGuide: TokenGuide?
    get() = when (tokenQuery) {
        TokenQuery(BlockchainType.PirateCash, TokenType.Native),
        TokenQuery.PirateCashBnb,
        TokenQuery.PirateJetton,
        TokenQuery(BlockchainType.Ton, TokenType.TonW5Jetton(PirateContracts.PIRATE_JETTON_ADDRESS)) -> pirateCashGuide

        TokenQuery(BlockchainType.Cosanta, TokenType.Native),
        TokenQuery.CosantaBnb -> cosantaGuide

        else -> null
    }

private val bitcoinGuide = addressFormatsGuide(
    coinName = "Bitcoin",
    recommendedPrefix = "bc1q",
    variants = listOf(
        TokenVariant(
            name = "BIP-44",
            badge = PlainString("Legacy"),
            description = ResString(Res.string.token_guide_btc_bip44),
            details = AddressFormat("1", "1A1z…DivfNa"),
        ),
        TokenVariant(
            name = "BIP-49",
            badge = PlainString("Nested SegWit"),
            description = ResString(Res.string.token_guide_btc_bip49),
            details = AddressFormat("3", "3J98…WNLy", Res.string.token_guide_address_usually_starts_with),
        ),
        bip84Variant("Bitcoin", AddressFormat("bc1q", "bc1q…f3t4")),
        TokenVariant(
            name = "BIP-86",
            badge = PlainString("Taproot"),
            description = ResString(Res.string.token_guide_btc_bip86),
            details = AddressFormat("bc1p", "bc1p…5cyx"),
        ),
    ),
)

private val litecoinGuide = addressFormatsGuide(
    coinName = "Litecoin",
    recommendedPrefix = "ltc1q",
    variants = listOf(
        TokenVariant(
            name = "BIP-44",
            badge = PlainString("Legacy"),
            description = ResString(Res.string.token_guide_ltc_bip44),
            details = AddressFormat("L", "LZyP…w8XK"),
        ),
        TokenVariant(
            name = "BIP-49",
            badge = PlainString("Nested SegWit"),
            description = ResString(Res.string.token_guide_ltc_bip49),
            details = AddressFormat("M", "M9xQ…c8tR", Res.string.token_guide_address_usually_starts_with),
        ),
        bip84Variant("Litecoin", AddressFormat("ltc1q", "ltc1q…5e7d")),
        TokenVariant(
            name = "BIP-86",
            badge = PlainString("Taproot"),
            description = ResString(Res.string.token_guide_ltc_bip86),
            details = AddressFormat("ltc1p", "ltc1p…9f2a"),
        ),
        TokenVariant(
            name = "MWEB",
            badge = ResString(Res.string.token_guide_badge_private),
            description = ResString(Res.string.token_guide_ltc_mweb),
            details = AddressFormat("ltcmweb1", "ltcmweb1…3k9d"),
            isPrivate = true,
        ),
    ),
)

private val bitcoinCashGuide = TokenGuide(
    title = ResString(Res.string.token_guide_title_formats),
    intro = ResString(Res.string.token_guide_intro_bch),
    variants = listOf(
        TokenVariant(
            name = "Type 145",
            badge = ResString(Res.string.token_guide_badge_standard),
            description = ResString(Res.string.token_guide_bch_type145),
            details = OwnAddress(Res.string.token_guide_own_address_variant),
            recommendation = Res.string.token_guide_recommended_for_most,
        ),
        TokenVariant(
            name = "Type 0",
            badge = ResString(Res.string.token_guide_badge_old),
            description = ResString(Res.string.token_guide_bch_type0),
            details = OwnAddress(Res.string.token_guide_own_address_variant),
        ),
    ),
    hint = ResString(Res.string.token_guide_hint_bch, "Type 145"),
    hintHighlight = "Type 145",
)

private val zcashGuide = TokenGuide(
    title = ResString(Res.string.token_guide_title_zcash),
    intro = ResString(Res.string.token_guide_intro_zcash),
    variants = listOf(
        TokenVariant(
            name = "Unified",
            badge = ResString(Res.string.token_guide_badge_universal),
            description = ResString(Res.string.token_guide_zcash_unified),
            details = AddressFormat("u1", "u1x8…k2d9"),
            recommendation = Res.string.token_guide_recommended_for_most,
        ),
        TokenVariant(
            name = "Shielded",
            badge = ResString(Res.string.token_guide_badge_private),
            description = ResString(Res.string.token_guide_zcash_shielded),
            details = AddressFormat("zs1", "zs1q…7mfa"),
            isPrivate = true,
        ),
        TokenVariant(
            name = "Transparent",
            badge = ResString(Res.string.token_guide_badge_open),
            description = ResString(Res.string.token_guide_zcash_transparent),
            details = AddressFormat("t1", "t1Kz…9QwP"),
        ),
        TokenVariant(
            name = "PQ",
            badge = ResString(Res.string.token_guide_badge_new_address),
            description = ResString(Res.string.token_guide_zcash_post_quantum),
            details = AddressFormat("tu1", "tu1k…4m7x"),
        ),
    ),
    hint = ResString(Res.string.token_guide_hint_zcash, "Unified (u1…)"),
    hintHighlight = "Unified (u1…)",
)

private val tonGuide = TokenGuide(
    title = ResString(Res.string.token_guide_title_ton),
    intro = ResString(Res.string.token_guide_intro_ton),
    variants = listOf(
        TokenVariant(
            name = "v4R2",
            badge = ResString(Res.string.token_guide_badge_standard),
            description = ResString(Res.string.token_guide_ton_v4r2),
            details = OwnAddress(Res.string.token_guide_own_address_version, "UQBv…3kQx"),
            recommendation = Res.string.token_guide_recommended_for_most,
        ),
        TokenVariant(
            name = "W5",
            badge = ResString(Res.string.token_guide_badge_new),
            description = ResString(Res.string.token_guide_ton_w5),
            details = OwnAddress(Res.string.token_guide_own_address_version, "UQD2…9fLm"),
        ),
    ),
    hint = ResString(Res.string.token_guide_hint_ton, "v4R2"),
    hintHighlight = "v4R2",
)

private val pirateCashGuide = networksGuide(
    coinName = "PirateCash",
    intro = Res.string.token_guide_intro_piratecash,
    variants = listOf(
        bep20Variant(PirateContracts.PIRATE_CONTRACT),
        ownNetworkVariant("PirateCash", BlockchainType.PirateCash),
        TokenVariant(
            name = "TON",
            badge = PlainString("Jetton"),
            description = ResString(Res.string.token_guide_network_ton),
            details = Network(
                blockchainType = BlockchainType.Ton,
                contract = NetworkContract(
                    Res.string.token_guide_jetton_address,
                    PirateContracts.PIRATE_JETTON_ADDRESS,
                ),
            ),
        ),
    ),
)

private val cosantaGuide = networksGuide(
    coinName = "Cosanta",
    intro = Res.string.token_guide_intro_cosanta,
    variants = listOf(
        bep20Variant(PirateContracts.COSANTA_CONTRACT),
        ownNetworkVariant("Cosanta", BlockchainType.Cosanta),
    ),
)

private fun addressFormatsGuide(coinName: String, recommendedPrefix: String, variants: List<TokenVariant>): TokenGuide {
    val recommended = "BIP-84 ($recommendedPrefix…)"
    return TokenGuide(
        title = ResString(Res.string.token_guide_title_formats),
        intro = ResString(Res.string.token_guide_intro_formats, coinName),
        variants = variants,
        hint = ResString(Res.string.token_guide_hint_formats, recommended, coinName),
        hintHighlight = recommended,
    )
}

private fun bip84Variant(coinName: String, format: AddressFormat) = TokenVariant(
    name = "BIP-84",
    badge = PlainString("Native SegWit"),
    description = ResString(Res.string.token_guide_bip84, coinName),
    details = format,
    recommendation = Res.string.token_guide_recommended_for_most,
)

private fun networksGuide(coinName: String, intro: StringResource, variants: List<TokenVariant>) = TokenGuide(
    title = ResString(Res.string.token_guide_title_networks, coinName),
    intro = ResString(intro),
    variants = variants,
    hint = ResString(Res.string.token_guide_hint_networks, "BEP20"),
    hintHighlight = "BEP20",
)

private fun bep20Variant(contractAddress: String) = TokenVariant(
    name = "BNB Smart Chain",
    badge = PlainString("BEP20"),
    description = ResString(Res.string.token_guide_network_bnb),
    details = Network(
        blockchainType = BlockchainType.BinanceSmartChain,
        hasStaking = true,
        contract = NetworkContract(Res.string.token_guide_contract, contractAddress),
    ),
    recommendation = Res.string.token_guide_recommended_for_staking,
)

private fun ownNetworkVariant(name: String, blockchainType: BlockchainType) = TokenVariant(
    name = name,
    badge = ResString(Res.string.token_guide_badge_own_network),
    description = ResString(Res.string.token_guide_network_own, name),
    details = Network(blockchainType),
)

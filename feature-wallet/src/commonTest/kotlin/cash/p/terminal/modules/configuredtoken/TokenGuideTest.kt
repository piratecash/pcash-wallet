package cash.p.terminal.modules.configuredtoken

import cash.p.terminal.wallet.PirateContracts
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TokenGuideTest {

    @Test
    fun guide_litecoinRows_listsFiveFormatsIncludingMweb() {
        val bip84 = token("litecoin", BlockchainType.Litecoin, TokenType.Derived(TokenType.Derivation.Bip84))
        val mweb = token("litecoin", BlockchainType.Litecoin, TokenType.Mweb)

        assertEquals(listOf("BIP-44", "BIP-49", "BIP-84", "BIP-86", "MWEB"), bip84.variantNames())
        assertEquals(bip84.guide, mweb.guide)
    }

    @Test
    fun guide_bitcoinRow_listsFourFormats() {
        val bip44 = token("bitcoin", BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip44))

        assertEquals(listOf("BIP-44", "BIP-49", "BIP-84", "BIP-86"), bip44.variantNames())
    }

    @Test
    fun guide_bitcoinCashAndZcashRows_listOwnVariants() {
        val bitcoinCash =
            token("bitcoin-cash", BlockchainType.BitcoinCash, TokenType.AddressTyped(TokenType.AddressType.Type0))
        val zcash = token(
            "zcash",
            BlockchainType.Zcash,
            TokenType.AddressSpecTyped(TokenType.AddressSpecType.Transparent)
        )

        assertEquals(listOf("Type 145", "Type 0"), bitcoinCash.variantNames())
        assertEquals(listOf("Unified", "Shielded", "Transparent", "PQ"), zcash.variantNames())
        assertEquals(TokenType.AddressSpecType.entries.size, zcash.guide?.variants?.size)
    }

    @Test
    fun guide_bothTonVersions_openSameGuide() {
        val v4r2 = token("the-open-network", BlockchainType.Ton, TokenType.Native)
        val w5 = token("the-open-network", BlockchainType.Ton, TokenType.TonW5Native)

        assertEquals(listOf("v4R2", "W5"), v4r2.variantNames())
        assertEquals(v4r2.guide, w5.guide)
    }

    @Test
    fun guide_everyPirateCashRow_opensSameThreeNetworks() {
        val native = token("piratecash", BlockchainType.PirateCash, TokenType.Native)
        val catalogueBep20 = token(
            "piratecash",
            BlockchainType.BinanceSmartChain,
            TokenType.Eip20(PirateContracts.PIRATE_CONTRACT.lowercase())
        )
        val jetton =
            token("piratecash", BlockchainType.Ton, TokenType.Jetton(PirateContracts.PIRATE_JETTON_ADDRESS))
        val w5Jetton =
            token("piratecash", BlockchainType.Ton, TokenType.TonW5Jetton(PirateContracts.PIRATE_JETTON_ADDRESS))

        assertEquals(listOf("BNB Smart Chain", "PirateCash", "TON"), native.variantNames())
        listOf(catalogueBep20, jetton, w5Jetton).forEach { assertEquals(native.guide, it.guide) }
    }

    @Test
    fun guide_cosantaRows_openTwoNetworks() {
        val native = token("cosanta", BlockchainType.Cosanta, TokenType.Native)
        val catalogueBep20 = token(
            "cosanta",
            BlockchainType.BinanceSmartChain,
            TokenType.Eip20(PirateContracts.COSANTA_CONTRACT.lowercase())
        )

        assertEquals(listOf("BNB Smart Chain", "Cosanta"), native.variantNames())
        assertEquals(native.guide, catalogueBep20.guide)
    }

    @Test
    fun guide_copiesWithOtherContractAndSingleVariantCoins_returnNull() {
        val withoutGuide = listOf(
            token("zcash", BlockchainType.BinanceSmartChain, TokenType.Eip20("0xzec")),
            token("the-open-network", BlockchainType.Ethereum, TokenType.Eip20("0xton")),
            token("litecoin", BlockchainType.Thorchain, TokenType.ThorchainAsset("ltc-ltc")),
            token("dash", BlockchainType.Dash, TokenType.Native),
            token("tether", BlockchainType.Ton, TokenType.Jetton("EQusdt")),
            token("piratecash", BlockchainType.BinanceSmartChain, TokenType.Eip20("0xother")),
            token("cosanta", BlockchainType.Ethereum, TokenType.Eip20(PirateContracts.COSANTA_CONTRACT.lowercase())),
        )

        withoutGuide.forEach { assertNull(it.guide, it.tokenQuery.id) }
    }

    @Test
    fun guide_everyCoin_recommendsExactlyOneVariant() {
        val tokens = listOf(
            token("litecoin", BlockchainType.Litecoin, TokenType.Mweb),
            token("bitcoin", BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84)),
            token("bitcoin-cash", BlockchainType.BitcoinCash, TokenType.AddressTyped(TokenType.AddressType.Type145)),
            token("zcash", BlockchainType.Zcash, TokenType.AddressSpecTyped(TokenType.AddressSpecType.Unified)),
            token("the-open-network", BlockchainType.Ton, TokenType.Native),
            token("piratecash", BlockchainType.PirateCash, TokenType.Native),
            token("cosanta", BlockchainType.Cosanta, TokenType.Native),
        )

        tokens.forEach { token ->
            assertEquals(1, token.guide?.variants?.count { it.recommendation != null }, token.coin.uid)
        }
    }

    private fun Token.variantNames() = guide?.variants?.map { it.name }
}

internal fun token(coinUid: String, blockchainType: BlockchainType, type: TokenType) = Token(
    coin = Coin(uid = coinUid, name = coinUid, code = coinUid),
    blockchain = Blockchain(blockchainType, blockchainType.uid, null),
    type = type,
    decimals = 8
)

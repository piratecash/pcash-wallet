package cash.p.terminal.modules.receive.viewmodels

import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class AddressUriServiceTest {

    @Test
    fun refreshUri_tonW5Native_equalsV4r2NativeUri() {
        assertEquals(
            "toncoin:UQaddress?amount=1&blockchain_uid=the-open-network&token_uid=native",
            uri(token(BlockchainType.Ton, TokenType.TonW5Native)),
        )
        assertEquals(
            uri(token(BlockchainType.Ton, TokenType.Native)),
            uri(token(BlockchainType.Ton, TokenType.TonW5Native)),
        )
    }

    @Test
    fun refreshUri_tonW5Jetton_equalsV4r2JettonUri() {
        assertEquals(
            "toncoin:UQaddress?amount=1&blockchain_uid=the-open-network&token_uid=the-open-network:EQmaster",
            uri(token(BlockchainType.Ton, TokenType.TonW5Jetton("EQmaster"))),
        )
    }

    @Test
    fun refreshUri_bitcoinDerivation_omitsTokenUid() {
        val uri = uri(token(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84)))

        assertFalse(uri.contains("token_uid"))
    }

    @Test
    fun refreshUri_fiftySats_amountWithoutExponent() {
        val bitcoin = token(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84))

        val uri = uri(bitcoin, BigDecimal("0.00000050").stripTrailingZeros())

        assertTrue(uri, uri.contains("amount=0.0000005&"))
    }

    private fun uri(token: Token, amount: BigDecimal = BigDecimal.ONE): String {
        val service = AddressUriService(token)
        service.setAddress("UQaddress")
        service.setAmount(amount)
        return service.stateFlow.value.uri
    }

    private fun token(blockchainType: BlockchainType, type: TokenType) = Token(
        coin = Coin(uid = "coin", name = "Coin", code = "COIN"),
        blockchain = Blockchain(blockchainType, blockchainType.uid, null),
        type = type,
        decimals = 9,
    )

    @Test
    fun refreshUri_zcashAddressSpecs_omitTokenUidButKeepAmountAndBlockchain() {
        listOf(TokenType.AddressSpecType.PostQuantum, TokenType.AddressSpecType.Unified).forEach { spec ->
            val uri = uri(token(BlockchainType.Zcash, TokenType.AddressSpecTyped(spec)))

            assertFalse(uri, uri.contains("token_uid"))
            assertTrue(uri, uri.contains("amount=1"))
            assertTrue(uri, uri.contains("blockchain_uid=zcash"))
        }
    }

}

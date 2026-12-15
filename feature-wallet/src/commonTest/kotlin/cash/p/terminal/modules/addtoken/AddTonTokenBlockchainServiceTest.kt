package cash.p.terminal.modules.addtoken

import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.tonkit.Address
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddTonTokenBlockchainServiceTest {

    private val service = AddTonTokenBlockchainService(
        blockchain = Blockchain(BlockchainType.Ton, "TON", null),
    )

    @Test
    fun isValid_supportedTonFormats_returnsTrue() {
        val nonBounceable = Address.parse(BOUNCEABLE_MASTER).toUserFriendly(bounceable = false)

        assertTrue(service.isValid(BOUNCEABLE_MASTER))
        assertTrue(service.isValid(nonBounceable))
        assertTrue(service.isValid(RAW_MASTER))
    }

    @Test
    fun isValid_invalidAddress_returnsFalse() {
        assertFalse(service.isValid(""))
        assertFalse(service.isValid("not-a-ton-address"))
        assertFalse(service.isValid("0:1234"))
    }

    @Test
    fun tokenQuery_bounceableAddress_preservesCanonicalAddress() {
        assertEquals(
            TokenQuery(BlockchainType.Ton, TokenType.Jetton(BOUNCEABLE_MASTER)),
            service.tokenQuery(BOUNCEABLE_MASTER),
        )
    }

    @Test
    fun tokenQuery_rawAddress_normalizesToBounceableUserFriendly() {
        assertEquals(
            TokenQuery(BlockchainType.Ton, TokenType.Jetton(BOUNCEABLE_MASTER)),
            service.tokenQuery(RAW_MASTER),
        )
    }

    @Test
    fun tokenQuery_nonBounceableAddress_normalizesToBounceableUserFriendly() {
        val nonBounceable = Address.parse(BOUNCEABLE_MASTER).toUserFriendly(bounceable = false)
        assertTrue(nonBounceable.startsWith("UQ"))

        assertEquals(
            TokenQuery(BlockchainType.Ton, TokenType.Jetton(BOUNCEABLE_MASTER)),
            service.tokenQuery(nonBounceable),
        )
    }

    @Test
    fun tokenQuery_invalidAddress_fallsBackToOriginalReference() {
        assertEquals(
            TokenQuery(BlockchainType.Ton, TokenType.Jetton("invalid-reference")),
            service.tokenQuery("invalid-reference"),
        )
    }

    private companion object {
        const val BOUNCEABLE_MASTER = "EQCxE6mUtQJKFnGfaROTKOt1lZbDiiX1kCixRv7Nw2Id_sDs"
        const val RAW_MASTER = "0:b113a994b5024a16719f69139328eb759596c38a25f59028b146fecdc3621dfe"
    }
}

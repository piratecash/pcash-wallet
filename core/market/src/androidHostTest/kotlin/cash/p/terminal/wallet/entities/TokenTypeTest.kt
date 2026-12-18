package cash.p.terminal.wallet.entities

import org.junit.Assert.assertEquals
import org.junit.Test

class TokenTypeTest {

    @Test
    fun fromId_everyAddressSpecTypeAndDerivation_restoresTheSameType() {
        val types = TokenType.AddressSpecType.entries.map(TokenType::AddressSpecTyped) +
            TokenType.Derivation.entries.map(TokenType::Derived)

        types.forEach { assertEquals(it, TokenType.fromId(it.id)) }
    }
}

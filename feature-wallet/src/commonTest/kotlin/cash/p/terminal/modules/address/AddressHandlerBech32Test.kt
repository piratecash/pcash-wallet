package cash.p.terminal.modules.address

import cash.p.terminal.entities.BitcoinAddress
import io.horizontalsystems.bitcoincore.transactions.scripts.ScriptType
import io.horizontalsystems.bitcoinkit.MainNet
import io.horizontalsystems.core.entities.BlockchainType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AddressHandlerBech32Test {

    private val handler = AddressHandlerBech32(MainNet(), BlockchainType.Bitcoin)

    @Test
    fun isSupported_p2mrAddress_returnsFalse() {
        assertFalse(handler.isSupported("bc1zc5jhzjnlf8pg4mdmhfuvqpvnr2quyd9j7mye5uly6psg9twghu4ssr0v9k"))
    }

    @Test
    fun isSupported_v1WithBech32Checksum_returnsFalse() {
        assertFalse(handler.isSupported("bc1p0xlxvlhemja6c4dqv22uapctqupfhlxm9h8z3k2e72q4k9hcz7vqh2y7hd"))
    }

    @Test
    fun parseAddress_taproot_returnsP2trBitcoinAddress() {
        val taproot = "bc1p0xlxvlhemja6c4dqv22uapctqupfhlxm9h8z3k2e72q4k9hcz7vqzk5jj0"

        val address = handler.parseAddress(taproot) as BitcoinAddress

        assertEquals(ScriptType.P2TR, address.scriptType)
    }
}

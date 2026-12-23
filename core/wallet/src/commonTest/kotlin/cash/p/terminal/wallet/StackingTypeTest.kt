package cash.p.terminal.wallet

import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StackingTypeTest {

    @Test
    fun pcash_maxHoursUntilFirstAccrual_returns9() {
        assertEquals(9, StackingType.PCASH.maxHoursUntilFirstAccrual)
    }

    @Test
    fun cosanta_maxHoursUntilFirstAccrual_returns36() {
        assertEquals(36, StackingType.COSANTA.maxHoursUntilFirstAccrual)
    }

    @Test
    fun wdash_maxHoursUntilFirstAccrual_isNull() {
        assertNull(StackingType.WDASH.maxHoursUntilFirstAccrual)
    }

    @Test
    fun stackingType_eachCoinContractOnBsc_returnsItsType() {
        StackingType.entries.forEach { type ->
            assertEquals(type, walletOf(type.contract, BlockchainType.BinanceSmartChain).stackingType())
        }
    }

    @Test
    fun stackingType_upperCaseWdashContract_returnsWdash() {
        val upperCase = "0x" + StackingType.WDASH.contract.removePrefix("0x").uppercase()

        assertEquals(StackingType.WDASH, walletOf(upperCase, BlockchainType.BinanceSmartChain).stackingType())
    }

    @Test
    fun stackingType_wdashContractOnAnotherChain_returnsNull() {
        assertNull(walletOf(StackingType.WDASH.contract, BlockchainType.Ethereum).stackingType())
    }

    @Test
    fun stackingType_otherBscToken_returnsNull() {
        val wallet = walletOf("0x0000000000000000000000000000000000000001", BlockchainType.BinanceSmartChain)

        assertNull(wallet.stackingType())
    }

    @Test
    fun ofCoin_eachCoinUid_returnsItsType() {
        StackingType.entries.forEach { type -> assertEquals(type, StackingType.ofCoin(type.coinUid)) }
    }

    @Test
    fun ofCoin_coinWithoutStaking_isNull() {
        assertNull(StackingType.ofCoin("bitcoin"))
    }

    private fun walletOf(contract: String, blockchain: BlockchainType) = mockk<Wallet> {
        every { token } returns mockk {
            every { type } returns TokenType.Eip20(contract)
            every { blockchainType } returns blockchain
        }
    }
}

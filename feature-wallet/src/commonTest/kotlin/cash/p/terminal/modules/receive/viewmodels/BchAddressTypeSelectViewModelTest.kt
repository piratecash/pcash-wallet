package cash.p.terminal.modules.receive.viewmodels

import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

class BchAddressTypeSelectViewModelTest {

    @Test
    fun items_zcashSpecs_subtitlesAreTheBadges() {
        val walletManager = mockk<IWalletManager> {
            every { activeWallets } returns listOf(
                zcashWallet(TokenType.AddressSpecType.Unified),
                zcashWallet(TokenType.AddressSpecType.PostQuantum),
            )
        }

        val items = BchAddressTypeSelectViewModel("zcash", walletManager).items

        assertEquals(listOf("UNIFIED", "PQ"), items.map { it.subtitle })
    }

    private fun zcashWallet(spec: TokenType.AddressSpecType) = mockk<Wallet> {
        every { coin } returns Coin(uid = "zcash", name = "Zcash", code = "ZEC")
        every { token } returns Token(
            coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC"),
            blockchain = Blockchain(BlockchainType.Zcash, "Zcash", null),
            type = TokenType.AddressSpecTyped(spec),
            decimals = 8,
        )
    }
}

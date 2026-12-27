package cash.p.terminal.shared.desktop

import cash.p.terminal.core.managers.EvmBlockchains
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopPlatformChainSupportTest {

    @Test
    fun isSupported_everyEvmChain_returnsTrue() {
        assertEquals(11, EvmBlockchains.blockchainTypes.size)
        EvmBlockchains.blockchainTypes.forEach { type ->
            assertTrue(DesktopPlatformChainSupport.isSupported(wallet(type)), type.uid)
        }
    }

    @Test
    fun isSupported_everyNonEvmChain_returnsTrue() {
        listOf(
            BlockchainType.Bitcoin, BlockchainType.Litecoin, BlockchainType.BitcoinCash, BlockchainType.Dogecoin,
            BlockchainType.Dash, BlockchainType.ECash, BlockchainType.Cosanta, BlockchainType.PirateCash,
            BlockchainType.Zcash, BlockchainType.Monero, BlockchainType.Beam, BlockchainType.Ton,
            BlockchainType.Solana, BlockchainType.Tron, BlockchainType.Stellar, BlockchainType.Thorchain,
            BlockchainType.Mayachain,
        ).forEach { type ->
            assertTrue(DesktopPlatformChainSupport.isSupported(wallet(type)), type.uid)
        }
    }

    @Test
    fun isSupported_trezorAccount_returnsTrue() {
        assertTrue(DesktopPlatformChainSupport.isSupported(account(TREZOR)))
    }

    @Test
    fun isSupported_ledgerAccount_returnsTrue() {
        val ledger = account(AccountType.LedgerDevice("ledger", "nanoSP", "key"))
        assertTrue(DesktopPlatformChainSupport.isSupported(ledger))
    }

    @Test
    fun isSupported_cardAccount_returnsFalse() {
        assertFalse(DesktopPlatformChainSupport.isSupported(account(AccountType.HardwareCard("card", 0, "pub", 0))))
    }

    private fun wallet(type: BlockchainType): Wallet = mockk {
        every { token.blockchainType } returns type
        every { account } returns account(AccountType.Mnemonic(listOf("word"), "", MnemonicScheme.Standard))
    }

    private fun account(type: AccountType) =
        Account(id = "id", name = "name", type = type, origin = AccountOrigin.Restored, level = 0)

    private companion object {
        val TREZOR = AccountType.TrezorDevice("trezor", "T3T1", "2.8.10", "wallet-key")
    }
}

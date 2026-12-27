package cash.p.terminal.shared.desktop

import cash.p.terminal.core.managers.BtcBlockchainManager
import cash.p.terminal.core.policy.CompositeHardwareWalletTokenPolicy
import cash.p.terminal.ledger.di.ledgerAppKeyFetchers
import cash.p.terminal.ledger.domain.LedgerHardwareWalletTokenPolicy
import cash.p.terminal.modules.send.offline.OfflineBroadcastTokenResolver
import cash.p.terminal.trezor.domain.policy.TrezorHardwareWalletTokenPolicy
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopHardwareWalletPolicyTest {

    // As bound on desktop: Trezor and Ledger are supported hardware wallets.
    private val policy = CompositeHardwareWalletTokenPolicy(
        mapOf(
            AccountType.TrezorDevice::class to TrezorHardwareWalletTokenPolicy(),
            AccountType.LedgerDevice::class to LedgerHardwareWalletTokenPolicy(ledgerAppKeyFetchers),
        ),
    )

    @Test
    fun resolveTokenToEnable_mnemonicOnDogecoin_returnsToken() {
        val marketKit = mockk<MarketKitWrapper> {
            every { token(any()) } answers { firstArg<TokenQuery>().let { token(it.blockchainType, it.tokenType) } }
        }
        val btcBlockchainManager = mockk<BtcBlockchainManager> {
            every { blockchainTypes } returns listOf(BlockchainType.Dogecoin)
        }
        val resolver = OfflineBroadcastTokenResolver(marketKit, btcBlockchainManager, mockk(), policy)

        val mnemonic = account(AccountType.Mnemonic(listOf("word"), "", MnemonicScheme.Standard))
        val token = resolver.resolveTokenToEnable(BlockchainType.Dogecoin, mnemonic)

        assertEquals(BlockchainType.Dogecoin, token?.blockchainType)
    }

    @Test
    fun isSupported_noAccount_returnsTrue() {
        assertTrue(policy.isSupported(BlockchainType.Solana, TokenType.Native))
    }

    @Test
    fun isSupported_safe5SolanaToken_returnsTrue() {
        val safe5 = account(AccountType.TrezorDevice("trezor", "T3T1", "2.8.10", "wallet-key"))

        assertTrue(policy.isSupported(safe5, token(BlockchainType.Solana, TokenType.Native)))
    }

    @Test
    fun isSupported_ledgerAccount_returnsTrueForSupportedTokens() {
        val ledger = account(AccountType.LedgerDevice("ledger", "nanoSP", "key"))

        assertTrue(policy.isSupported(ledger, token(BlockchainType.Ethereum, TokenType.Native)))
        assertTrue(
            policy.isSupported(
                ledger,
                token(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84)),
            ),
        )
    }

    @Test
    fun isSupported_cardAccount_returnsFalse() {
        val bitcoin = token(BlockchainType.Bitcoin, TokenType.Native)

        assertFalse(policy.isSupported(account(AccountType.HardwareCard("card", 0, "pub", 0)), bitcoin))
    }

    private fun account(type: AccountType) =
        Account(id = "id", name = "name", type = type, origin = AccountOrigin.Restored, level = 0)

    private fun token(blockchainType: BlockchainType, tokenType: TokenType) = Token(
        coin = Coin(uid = blockchainType.uid, name = blockchainType.uid, code = blockchainType.uid),
        blockchain = Blockchain(blockchainType, blockchainType.uid, null),
        type = tokenType,
        decimals = 8,
    )
}

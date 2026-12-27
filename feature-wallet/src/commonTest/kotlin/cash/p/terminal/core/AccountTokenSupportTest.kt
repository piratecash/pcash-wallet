package cash.p.terminal.core

import cash.p.terminal.core.policy.CompositeHardwareWalletTokenPolicy
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import cash.p.terminal.wallet.policy.PlatformChainSupport
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

internal fun testAccountTokenSupport(): AccountTokenSupport {
    val platformChainSupport = object : PlatformChainSupport {
        override fun isSupported(blockchainType: BlockchainType): Boolean = true
        override fun isSupported(account: Account): Boolean = true
    }
    val tangemPolicy = object : HardwareWalletTokenPolicy {
        override fun isSupported(blockchainType: BlockchainType, tokenType: TokenType): Boolean =
            !(blockchainType == BlockchainType.Bitcoin && tokenType == TokenType.Derived(TokenType.Derivation.Bip86))
    }
    val allowAllLedgerPolicy = object : HardwareWalletTokenPolicy {
        override fun isSupported(blockchainType: BlockchainType, tokenType: TokenType): Boolean = true
    }
    return AccountTokenSupport(
        platformChainSupport = platformChainSupport,
        hardwareWalletTokenPolicy = CompositeHardwareWalletTokenPolicy(
            mapOf(
                AccountType.HardwareCard::class to tangemPolicy,
                AccountType.LedgerDevice::class to allowAllLedgerPolicy,
            ),
        ),
    )
}

internal fun testAccount(type: AccountType) = Account(
    id = "account-id",
    name = "Test",
    type = type,
    origin = AccountOrigin.Created,
    level = 0,
)

internal fun testBtc(derivation: TokenType.Derivation) = Token(
    coin = Coin(uid = "bitcoin", name = "Bitcoin", code = "BTC"),
    blockchain = Blockchain(BlockchainType.Bitcoin, "Bitcoin", null),
    type = TokenType.Derived(derivation),
    decimals = 8,
)

internal fun testZec(type: TokenType.AddressSpecType) = Token(
    coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC"),
    blockchain = Blockchain(BlockchainType.Zcash, "Zcash", null),
    type = TokenType.AddressSpecTyped(type),
    decimals = 8,
)

internal fun testTon(type: TokenType) = Token(
    coin = Coin(uid = "the-open-network", name = "Toncoin", code = "GRAM"),
    blockchain = Blockchain(BlockchainType.Ton, "Ton", null),
    type = type,
    decimals = 9,
)

class AccountTokenSupportTest {

    private val support = testAccountTokenSupport()

    @Test
    fun supportsAccount_hardwareCard_dispatchesAccountAwarePolicy() {
        val tangemAccount = testAccount(AccountType.HardwareCard("card-id", 0, "pub", 0))
        val btcBip84 = testBtc(TokenType.Derivation.Bip84)
        val btcBip86 = testBtc(TokenType.Derivation.Bip86)

        assertTrue(support.supportsAccount(btcBip84, tangemAccount))
        assertFalse(support.supportsAccount(btcBip86, tangemAccount))
    }

    @Test
    fun supportsAccount_evmPrivateKey_rejectsBitcoin() {
        val evmAccount = testAccount(AccountType.EvmPrivateKey(BigInteger.ONE))

        assertFalse(support.supportsAccount(testBtc(TokenType.Derivation.Bip84), evmAccount))
    }

    @Test
    fun supportsAccount_mnemonic_allowsBitcoinDerivations() {
        val mnemonicAccount = testAccount(AccountType.Mnemonic(List(12) { "word" }, "", MnemonicScheme.Standard))

        assertTrue(support.supportsAccount(testBtc(TokenType.Derivation.Bip86), mnemonicAccount))
    }

    @Test
    fun supportsAccount_ledgerDevice_allowsThorchainAndRejectsMayachain() {
        val ledgerAccount = testAccount(AccountType.LedgerDevice("device-id", "Nano X", "pub"))
        val rune = Token(
            coin = Coin(uid = "thorchain", name = "THORChain", code = "RUNE"),
            blockchain = Blockchain(BlockchainType.Thorchain, "THORChain", null),
            type = TokenType.Native,
            decimals = 8,
        )
        val cacao = Token(
            coin = Coin(uid = "mayachain", name = "Maya Protocol", code = "CACAO"),
            blockchain = Blockchain(BlockchainType.Mayachain, "Maya", null),
            type = TokenType.Native,
            decimals = 10,
        )

        assertTrue(support.supportsAccount(testBtc(TokenType.Derivation.Bip84), ledgerAccount))
        assertTrue(support.supportsAccount(rune, ledgerAccount))
        assertFalse(support.supportsAccount(cacao, ledgerAccount))
    }
}

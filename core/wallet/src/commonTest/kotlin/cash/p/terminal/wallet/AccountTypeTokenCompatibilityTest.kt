package cash.p.terminal.wallet

import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import org.junit.Test
import java.math.BigInteger
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountTypeTokenCompatibilityTest {

    private val nonMnemonicAccountTypes: List<AccountType> = listOf(
        AccountType.EvmAddress("0x0000000000000000000000000000000000000000"),
        AccountType.SolanaAddress("solana-address"),
        AccountType.TronAddress("tron-address"),
        AccountType.TonAddress("ton-address"),
        AccountType.StellarAddress("stellar-address"),
        AccountType.BitcoinAddress("bc1address", BlockchainType.Bitcoin, TokenType.Native),
        AccountType.StellarSecretKey("secret-key"),
        AccountType.MnemonicMonero(listOf("word"), "", 0L, "wallet"),
        AccountType.EvmPrivateKey(BigInteger.ONE),
        AccountType.HdExtendedKey("serialized-key"),
        AccountType.ZCashUfvKey("ufvk"),
        AccountType.HardwareCard("card-id", 0, "public-key", 0),
        AccountType.TrezorDevice("device-id", "model", "1.0.0", "public-key"),
    )

    private val thorchainMayachain = listOf(BlockchainType.Thorchain, BlockchainType.Mayachain)

    @Test
    fun isCompatibleWith_nonMnemonicAccountTypes_returnsFalseForThorchainAndMayachain() {
        for (blockchainType in thorchainMayachain) {
            for (accountType in nonMnemonicAccountTypes) {
                assertFalse(
                    accountType.isCompatibleWith(blockchainType, TokenType.Native),
                    "$accountType should not be compatible with $blockchainType",
                )
            }
        }
    }

    @Test
    fun isCompatibleWith_mnemonicAccountType_returnsTrueForThorchainAndMayachain() {
        val mnemonic = AccountType.Mnemonic(listOf("word"), "", MnemonicScheme.Standard)

        for (blockchainType in thorchainMayachain) {
            assertTrue(mnemonic.isCompatibleWith(blockchainType, TokenType.Native))
        }
    }

    @Test
    fun isCompatibleWith_ledgerDevice_supportsThorchainAndRejectsMayachain() {
        val ledger = AccountType.LedgerDevice("device-id", "NanoX", "public-key")

        assertTrue(ledger.isCompatibleWith(BlockchainType.Thorchain, TokenType.Native))
        assertTrue(ledger.isCompatibleWith(BlockchainType.Thorchain, TokenType.ThorchainAsset("tcy")))
        assertFalse(ledger.isCompatibleWith(BlockchainType.Mayachain, TokenType.Native))
        assertFalse(ledger.isCompatibleWith(BlockchainType.Mayachain, TokenType.ThorchainAsset("maya")))
    }

    @Test
    fun isCompatibleWith_slip39_supportsSeedChainsExceptZcashAndBeam() {
        val slip39 = AccountType.Slip39(listOf("word"), "", ByteArray(16))

        assertTrue(slip39.isCompatibleWith(BlockchainType.Thorchain, TokenType.Native))
        assertTrue(slip39.isCompatibleWith(BlockchainType.Mayachain, TokenType.Native))
        assertTrue(slip39.isCompatibleWith(BlockchainType.Monero, TokenType.Native))
        assertTrue(slip39.isCompatibleWith(BlockchainType.Litecoin, TokenType.Mweb))
        assertFalse(slip39.isCompatibleWith(BlockchainType.Bitcoin, TokenType.Mweb))
        assertFalse(slip39.isCompatibleWith(BlockchainType.Zcash, TokenType.Native))
        assertFalse(slip39.isCompatibleWith(BlockchainType.Beam, TokenType.Native))
    }

    @Test
    fun isCompatibleWith_mnemonic_keepsZcashBeamAndLitecoinMweb() {
        val mnemonic = AccountType.Mnemonic(listOf("word"), "", MnemonicScheme.Standard)

        assertTrue(mnemonic.isCompatibleWith(BlockchainType.Zcash, TokenType.Native))
        assertTrue(mnemonic.isCompatibleWith(BlockchainType.Beam, TokenType.Native))
        assertTrue(mnemonic.isCompatibleWith(BlockchainType.Litecoin, TokenType.Mweb))
        assertFalse(mnemonic.isCompatibleWith(BlockchainType.Bitcoin, TokenType.Mweb))
    }

    private val thorchainAddress = AccountType.ThorchainAddress("thor-address")
    private val mayachainAddress = AccountType.MayachainAddress("maya-address")

    private val foreignNetworks = listOf(
        BlockchainType.Stellar,
        BlockchainType.Bitcoin,
        BlockchainType.Ethereum,
        BlockchainType.Solana,
        BlockchainType.Ton,
    )

    @Test
    fun isCompatibleWith_thorchainAddress_returnsTrueForThorchainTokensOnly() {
        assertTrue(thorchainAddress.isCompatibleWith(BlockchainType.Thorchain, TokenType.Native))
        assertTrue(thorchainAddress.isCompatibleWith(BlockchainType.Thorchain, TokenType.ThorchainAsset("tcy")))
        assertFalse(thorchainAddress.isCompatibleWith(BlockchainType.Mayachain, TokenType.Native))
    }

    @Test
    fun isCompatibleWith_mayachainAddress_returnsTrueForMayachainTokensOnly() {
        assertTrue(mayachainAddress.isCompatibleWith(BlockchainType.Mayachain, TokenType.Native))
        assertTrue(mayachainAddress.isCompatibleWith(BlockchainType.Mayachain, TokenType.ThorchainAsset("maya")))
        assertFalse(mayachainAddress.isCompatibleWith(BlockchainType.Thorchain, TokenType.Native))
    }

    @Test
    fun isCompatibleWith_thorchainAndMayachainAddressOnForeignNetwork_returnsFalse() {
        for (accountType in listOf(thorchainAddress, mayachainAddress)) {
            for (blockchainType in foreignNetworks) {
                assertFalse(
                    accountType.isCompatibleWith(blockchainType, TokenType.Native),
                    "$accountType should not be compatible with $blockchainType",
                )
            }
        }
    }

    @Test
    fun isCompatibleWith_tonAddress_onlyV4R2Assets() {
        val tonAddress = AccountType.TonAddress("ton-address")

        assertTrue(tonAddress.isCompatibleWith(BlockchainType.Ton, TokenType.Native))
        assertTrue(tonAddress.isCompatibleWith(BlockchainType.Ton, TokenType.Jetton("master")))
        assertFalse(tonAddress.isCompatibleWith(BlockchainType.Ton, TokenType.TonW5Native))
        assertFalse(tonAddress.isCompatibleWith(BlockchainType.Ton, TokenType.TonW5Jetton("master")))
    }

    @Test
    fun isCompatibleWith_mnemonicAndHardwareCard_allowTonW5() {
        val accountTypes = listOf(
            AccountType.Mnemonic(listOf("word"), "", MnemonicScheme.Standard),
            AccountType.HardwareCard("card-id", 0, "public-key", 0),
        )

        for (accountType in accountTypes) {
            assertTrue(accountType.isCompatibleWith(BlockchainType.Ton, TokenType.TonW5Native))
            assertTrue(accountType.isCompatibleWith(BlockchainType.Ton, TokenType.TonW5Jetton("master")))
        }
    }
}

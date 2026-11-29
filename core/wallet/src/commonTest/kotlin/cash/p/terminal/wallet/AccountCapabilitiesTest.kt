package cash.p.terminal.wallet

import cash.p.terminal.wallet.AccountType.EvmAddress
import cash.p.terminal.wallet.AccountType.EvmPrivateKey
import cash.p.terminal.wallet.AccountType.HardwareCard
import cash.p.terminal.wallet.AccountType.Mnemonic
import cash.p.terminal.wallet.AccountType.MnemonicMonero
import cash.p.terminal.wallet.AccountType.Slip39
import cash.p.terminal.wallet.AccountType.StellarAddress
import cash.p.terminal.wallet.AccountType.TonAddress
import cash.p.terminal.wallet.AccountType.ZCashSaplingKey
import cash.p.terminal.wallet.AccountType.ZCashUfvKey
import cash.p.terminal.network.pirate.domain.enity.PremiumAccountEligibility
import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountCapabilitiesTest {

    @Test
    fun supportsWalletConnect_filtersAccountTypes() {
        val supported = listOf(mnemonicType(), hardwareType(), evmPrivateKeyType())
        val unsupported = listOf(
            EvmAddress("0x01"),
            TonAddress("ton1"),
            StellarAddress("stellar1"),
            ZCashUfvKey("ufvk"),
            saplingSpendingKey,
            saplingViewingKey,
        )

        supported.forEach { type ->
            assertTrue(type.supportsWalletConnect, "${type::class.simpleName} should support WalletConnect")
        }
        unsupported.forEach { type ->
            assertFalse(type.supportsWalletConnect, "${type::class.simpleName} should not support WalletConnect")
        }
    }

    @Test
    fun canBeDuplicated_respectsPhraseOnlyPolicy() {
        assertTrue(accountOf(mnemonicType()).canBeDuplicated())
        assertTrue(accountOf(Slip39(List(20) { "academic" }, passphrase = "", seed = ByteArray(16))).canBeDuplicated())
        assertTrue(accountOf(moneroMnemonicType()).canBeDuplicated())
        assertFalse(accountOf(hardwareType()).canBeDuplicated())
        assertFalse(accountOf(EvmAddress("0x02")).canBeDuplicated())
    }

    @Test
    fun supportsTonConnect_allowsHardwareAndMnemonic() {
        assertTrue(accountOf(mnemonicType()).supportsTonConnect())
        assertTrue(accountOf(hardwareType()).supportsTonConnect())
        assertFalse(accountOf(evmPrivateKeyType()).supportsTonConnect())
        assertFalse(accountOf(TonAddress("ton1")).supportsTonConnect())
    }

    @Test
    fun requiresBackupForActions_notBackedUpMnemonic_true() {
        assertTrue(accountOf(mnemonicType()).requiresBackupForActions())
    }

    @Test
    fun requiresBackupForActions_phraseBackedUpMnemonic_false() {
        assertFalse(accountOf(mnemonicType(), isBackedUp = true).requiresBackupForActions())
    }

    @Test
    fun requiresBackupForActions_fileBackedUpMnemonic_false() {
        assertFalse(accountOf(mnemonicType(), isFileBackedUp = true).requiresBackupForActions())
    }

    @Test
    fun requiresBackupForActions_watchAccount_false() {
        assertFalse(accountOf(TonAddress("ton1")).requiresBackupForActions())
    }

    @Test
    fun requiresBackupForActions_hardwareAccount_false() {
        assertFalse(accountOf(hardwareType()).requiresBackupForActions())
    }

    @Test
    fun requiresBackupForActions_notBackedUpMonero_true() {
        assertTrue(accountOf(moneroMnemonicType()).requiresBackupForActions())
    }

    @Test
    fun requiresBackupForActions_backedUpMonero_false() {
        assertFalse(accountOf(moneroMnemonicType(), isBackedUp = true).requiresBackupForActions())
    }

    @Test
    fun isWatchAccountType_zcashSaplingKey_followsTheKeyHrp() {
        assertFalse(saplingSpendingKey.isWatchAccountType)
        assertTrue(saplingViewingKey.isWatchAccountType)
    }

    @Test
    fun description_zcashSaplingKey_namesTheSubtype() {
        assertEquals("ZCash Sapling Key", saplingSpendingKey.description)
        assertEquals("ZCash Sapling Viewing Key", saplingViewingKey.description)
    }

    @Test
    fun zcashSaplingKey_addsNoTokensAndNoDerivations() {
        listOf(saplingSpendingKey, saplingViewingKey).forEach { type ->
            assertFalse(type.canAddTokens, "$type should not add tokens")
            assertEquals(emptyList(), type.supportedDerivations, "$type should have no derivations")
        }
    }

    @Test
    fun hardwareDevice_trezorAndLedger_shareHardwareCapabilities() {
        listOf(
            AccountType.TrezorDevice("trezor", "T3T1", "2.8.1", "key"),
            AccountType.LedgerDevice("ledger", "nanoSP", "key"),
        ).forEach { type ->
            val account = accountOf(type)
            val name = type::class.simpleName
            assertTrue(account.isHardwareWalletAccount, "$name should be a hardware wallet")
            assertFalse(account.supportsBackup, "$name should not support backup")
            assertTrue(type.canAddTokens, "$name should add tokens")
            assertTrue(type.supportsWalletConnect, "$name should support WalletConnect")
            assertEquals(PremiumAccountEligibility.ELIGIBLE, account.premiumEligibility(), "$name premium")
            assertFalse(account.supportsTonConnect(), "$name should not support TON Connect")
            assertFalse(account.canBeDuplicated(), "$name should not be duplicated")
        }
    }

    @Test
    fun description_ledgerDevice_namesTheVendor() {
        assertEquals("Ledger Device", AccountType.LedgerDevice("ledger", "nanoSP", "key").description)
    }

    private fun accountOf(
        type: AccountType,
        isBackedUp: Boolean = false,
        isFileBackedUp: Boolean = false,
    ) = Account(
        id = type::class.simpleName ?: "account",
        name = "Account",
        type = type,
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = isBackedUp,
        isFileBackedUp = isFileBackedUp,
    )

    private fun mnemonicType() = Mnemonic(validMnemonicWords, passphrase = "", scheme = MnemonicScheme.Standard)

    private fun moneroMnemonicType() = MnemonicMonero(
        words = validMnemonicWords,
        password = "",
        height = 0,
        walletInnerName = "wallet"
    )

    private fun hardwareType() = HardwareCard(
        cardId = "card",
        backupCardsCount = 1,
        walletPublicKey = "pubKey",
        signedHashes = 0
    )

    private fun evmPrivateKeyType() = EvmPrivateKey(BigInteger.ONE)

    private val saplingSpendingKey = ZCashSaplingKey("secret-extended-key-main1qsaplingspendingkey")

    private val saplingViewingKey = ZCashSaplingKey("zxviews1qsaplingviewingkey")

    private val validMnemonicWords = listOf(
        "abandon",
        "abandon",
        "abandon",
        "abandon",
        "abandon",
        "abandon",
        "abandon",
        "abandon",
        "abandon",
        "abandon",
        "abandon",
        "about"
    )
}

package cash.p.terminal.modules.backuplocal

import cash.p.terminal.core.managers.MoneroKitManager
import cash.p.terminal.core.usecase.MoneroWalletUseCase
import io.mockk.coEvery
import io.mockk.mockk
import cash.p.terminal.core.hexToByteArray
import cash.p.terminal.modules.restoreaccount.restoreshamir.Slip39TestShares
import cash.p.terminal.core.managers.WordsManager
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import io.horizontalsystems.hdwalletkit.Mnemonic
import com.google.gson.GsonBuilder
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.ethereumkit.core.signer.Signer
import io.horizontalsystems.thorchainkit.ThorchainKit
import io.horizontalsystems.thorchainkit.network.Network
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.math.BigInteger

class BackupLocalModuleTest {

    private val gson = GsonBuilder()
        .disableHtmlEscaping()
        .enableComplexMapKeySerialization()
        .create()

    private val validMnemonicWords = listOf(
        "abandon", "abandon", "abandon", "abandon", "abandon", "abandon",
        "abandon", "abandon", "abandon", "abandon", "abandon", "about"
    )

    // region Account Type String Mapping

    @Test
    fun `getAccountTypeString returns correct type for Mnemonic`() {
        val accountType = AccountType.Mnemonic(validMnemonicWords, "", MnemonicScheme.Standard)
        assertEquals("mnemonic", BackupLocalModule.getAccountTypeString(accountType))
    }

    @Test
    fun getAccountTypeString_ledgerMnemonic_returnsLedgerType() {
        val accountType = AccountType.Mnemonic(validMnemonicWords, "", MnemonicScheme.Ledger)
        assertEquals("mnemonic_ledger", BackupLocalModule.getAccountTypeString(accountType))
    }

    @Test
    fun getAccountTypeFromData_ledgerMnemonic_roundTripsWithLedgerScheme() = withWordsManager {
        val original = AccountType.Mnemonic(validMnemonicWords, "pass", MnemonicScheme.Ledger)
        val data = requireNotNull(BackupLocalModule.getDataForEncryption(original))

        assertEquals(original, BackupLocalModule.getAccountTypeFromData("mnemonic_ledger", data))
    }

    @Test
    fun getAccountTypeFromData_ledgerMnemonicWithBadChecksum_returnsNull() = withWordsManager {
        val words = validMnemonicWords.dropLast(1) + "abandon"
        val data = words.joinToString(" ").toByteArray()

        assertNull(BackupLocalModule.getAccountTypeFromData("mnemonic_ledger", data))
    }

    @Test
    fun `getAccountTypeString returns correct type for EvmPrivateKey`() {
        val accountType = AccountType.EvmPrivateKey(BigInteger.ONE)
        assertEquals("private_key", BackupLocalModule.getAccountTypeString(accountType))
    }

    @Test
    fun `getAccountTypeString returns correct type for HardwareCard`() {
        val accountType = AccountType.HardwareCard(
            cardId = "card123",
            backupCardsCount = 2,
            walletPublicKey = "pubKey",
            signedHashes = 5
        )
        assertEquals("hardware_card", BackupLocalModule.getAccountTypeString(accountType))
    }

    @Test
    fun `getAccountTypeString returns correct type for EvmAddress`() {
        val accountType = AccountType.EvmAddress("0x1234567890abcdef")
        assertEquals("evm_address", BackupLocalModule.getAccountTypeString(accountType))
    }

    // endregion

    // region Mnemonic Encoding/Decoding

    @Test
    fun `getDataForEncryption encodes mnemonic without passphrase correctly`() {
        val accountType = AccountType.Mnemonic(validMnemonicWords, "", MnemonicScheme.Standard)
        val data = BackupLocalModule.getDataForEncryption(accountType)
        val expected = validMnemonicWords.joinToString(" ")
        assertEquals(expected, String(data!!, Charsets.UTF_8))
    }

    @Test
    fun `getDataForEncryption encodes mnemonic with passphrase correctly`() {
        val passphrase = "myPassphrase"
        val accountType = AccountType.Mnemonic(validMnemonicWords, passphrase, MnemonicScheme.Standard)
        val data = BackupLocalModule.getDataForEncryption(accountType)
        val expected = validMnemonicWords.joinToString(" ") + "@$passphrase"
        assertEquals(expected, String(data!!, Charsets.UTF_8))
    }

    @Test
    fun `getAccountTypeFromData decodes mnemonic without passphrase`() = runBlockingSuspend {
        val words = validMnemonicWords.joinToString(" ")
        val data = words.toByteArray(Charsets.UTF_8)

        val result = BackupLocalModule.getAccountTypeFromData("mnemonic", data)

        assertTrue(result is AccountType.Mnemonic)
        val mnemonic = result as AccountType.Mnemonic
        assertEquals(validMnemonicWords, mnemonic.words)
        assertEquals("", mnemonic.passphrase)
    }

    @Test
    fun `getAccountTypeFromData decodes mnemonic with passphrase`() = runBlockingSuspend {
        val passphrase = "testPass"
        val dataString = validMnemonicWords.joinToString(" ") + "@$passphrase"
        val data = dataString.toByteArray(Charsets.UTF_8)

        val result = BackupLocalModule.getAccountTypeFromData("mnemonic", data)

        assertTrue(result is AccountType.Mnemonic)
        val mnemonic = result as AccountType.Mnemonic
        assertEquals(validMnemonicWords, mnemonic.words)
        assertEquals(passphrase, mnemonic.passphrase)
    }

    // endregion

    // region HardwareCard Encoding/Decoding

    @Test
    fun `getDataForEncryption returns null for HardwareCard`() {
        val accountType = AccountType.HardwareCard(
            cardId = "card123",
            backupCardsCount = 2,
            walletPublicKey = "pubKeyABC",
            signedHashes = 10
        )
        val data = BackupLocalModule.getDataForEncryption(accountType)
        // Hardware wallets cannot be backed up
        assertNull(data)
    }

    @Test
    fun `getAccountTypeFromData returns null for HardwareCard`() = runBlockingSuspend {
        // Hardware wallets cannot be restored from backup (private keys are on hardware)
        // getAccountTypeFromData returns null so restore flow skips them
        val dataString = "card123@pubKeyABC@2@10"
        val data = dataString.toByteArray(Charsets.UTF_8)

        val result = BackupLocalModule.getAccountTypeFromData("hardware_card", data)

        assertNull("HardwareCard should return null (cannot restore)", result)
    }

    // endregion

    // region EvmPrivateKey Encoding/Decoding

    private val evmKeyHexes = listOf(HIGH_BIT_KEY, LEADING_ZERO_KEY, REGULAR_KEY)

    @Test
    fun getDataForEncryption_evmPrivateKey_writesRaw32Bytes() {
        for (hex in evmKeyHexes) {
            val data = BackupLocalModule.getDataForEncryption(AccountType.EvmPrivateKey(BigInteger(hex, 16)))

            assertArrayEquals(hex, hex.hexToByteArray(), data)
        }
    }

    @Test
    fun getAccountTypeFromData_evmPrivateKey_roundTrips() = runBlockingSuspend {
        for (hex in evmKeyHexes) {
            assertRoundTrip(AccountType.EvmPrivateKey(BigInteger(hex, 16)), "private_key")
        }
    }

    @Test
    fun getDataForEncryption_evmPrivateKeyWiderThan256Bits_keepsSameAddress() = runBlockingSuspend {
        // Signer.address needs the kit's Keccak provider, registered at app startup.
        EthereumKit.init()
        val key = BigInteger.ONE.shiftLeft(256).add(BigInteger.ONE)

        val data = requireNotNull(BackupLocalModule.getDataForEncryption(AccountType.EvmPrivateKey(key)))
        val restored = BackupLocalModule.getAccountTypeFromData("private_key", data) as AccountType.EvmPrivateKey

        assertEquals(32, data.size)
        assertEquals(Signer.address(key), Signer.address(restored.key))
    }

    @Test
    fun getAccountTypeFromData_legacyEvmPrivateKeyBackup_restoresSameKey() = runBlockingSuspend {
        for (hex in evmKeyHexes) {
            val key = BigInteger(hex, 16)

            val restored = BackupLocalModule.getAccountTypeFromData("private_key", key.toByteArray())

            assertEquals(AccountType.EvmPrivateKey(key), restored)
        }
    }

    // endregion

    // region Address Types Encoding/Decoding

    @Test
    fun `getDataForEncryption encodes EvmAddress correctly`() {
        val address = "0x1234567890abcdef1234567890abcdef12345678"
        val accountType = AccountType.EvmAddress(address)
        val data = BackupLocalModule.getDataForEncryption(accountType)
        assertEquals(address, String(data!!, Charsets.UTF_8))
    }

    @Test
    fun `getAccountTypeFromData decodes EvmAddress correctly`() = runBlockingSuspend {
        val address = "0x1234567890abcdef1234567890abcdef12345678"
        val data = address.toByteArray(Charsets.UTF_8)

        val result = BackupLocalModule.getAccountTypeFromData("evm_address", data)

        assertTrue(result is AccountType.EvmAddress)
        assertEquals(address, (result as AccountType.EvmAddress).address)
    }

    @Test
    fun `getDataForEncryption encodes SolanaAddress correctly`() {
        val address = "SolanaAddress123"
        val accountType = AccountType.SolanaAddress(address)
        val data = BackupLocalModule.getDataForEncryption(accountType)
        assertEquals(address, String(data!!, Charsets.UTF_8))
    }

    @Test
    fun `getAccountTypeFromData decodes SolanaAddress correctly`() = runBlockingSuspend {
        val address = "SolanaAddress123"
        val data = address.toByteArray(Charsets.UTF_8)

        val result = BackupLocalModule.getAccountTypeFromData("solana_address", data)

        assertTrue(result is AccountType.SolanaAddress)
        assertEquals(address, (result as AccountType.SolanaAddress).address)
    }

    @Test
    fun `getDataForEncryption encodes TronAddress correctly`() {
        val address = "TronAddress123"
        val accountType = AccountType.TronAddress(address)
        val data = BackupLocalModule.getDataForEncryption(accountType)
        assertEquals(address, String(data!!, Charsets.UTF_8))
    }

    @Test
    fun `getAccountTypeFromData decodes TronAddress correctly`() = runBlockingSuspend {
        val address = "TronAddress123"
        val data = address.toByteArray(Charsets.UTF_8)

        val result = BackupLocalModule.getAccountTypeFromData("tron_address", data)

        assertTrue(result is AccountType.TronAddress)
        assertEquals(address, (result as AccountType.TronAddress).address)
    }

    @Test
    fun `getDataForEncryption encodes TonAddress correctly`() {
        val address = "TonAddress123"
        val accountType = AccountType.TonAddress(address)
        val data = BackupLocalModule.getDataForEncryption(accountType)
        assertEquals(address, String(data!!, Charsets.UTF_8))
    }

    @Test
    fun `getAccountTypeFromData decodes TonAddress correctly`() = runBlockingSuspend {
        val address = "TonAddress123"
        val data = address.toByteArray(Charsets.UTF_8)

        val result = BackupLocalModule.getAccountTypeFromData("ton_address", data)

        assertTrue(result is AccountType.TonAddress)
        assertEquals(address, (result as AccountType.TonAddress).address)
    }

    // endregion

    // region Version Constant

    @Test
    fun `BACKUP_VERSION is 3`() {
        assertEquals(3, BackupLocalModule.BACKUP_VERSION)
    }

    // endregion

    // region Round-trip Tests

    @Test
    fun `mnemonic encode and decode round-trip without passphrase`() = runBlockingSuspend {
        assertMnemonicRoundTrip("")
    }

    @Test
    fun `mnemonic encode and decode round-trip with passphrase`() = runBlockingSuspend {
        assertMnemonicRoundTrip("secretPass123")
    }

    @Test
    fun backup_mnemonicWithBlankPassphrase_dropsTheBlankPassphrase() = runBlockingSuspend {
        assertMnemonicRoundTrip(passphrase = "  ", expectedPassphrase = "")
    }

    private suspend fun assertMnemonicRoundTrip(
        passphrase: String,
        expectedPassphrase: String = passphrase
    ) {
        val original = AccountType.Mnemonic(validMnemonicWords, passphrase, MnemonicScheme.Standard)
        val typeString = BackupLocalModule.getAccountTypeString(original)
        val data = requireNotNull(BackupLocalModule.getDataForEncryption(original))
        val decoded = BackupLocalModule.getAccountTypeFromData(typeString, data)

        assertTrue(decoded is AccountType.Mnemonic)
        val decodedMnemonic = decoded as AccountType.Mnemonic
        assertEquals(original.words, decodedMnemonic.words)
        assertEquals(expectedPassphrase, decodedMnemonic.passphrase)
    }

    @Test
    fun `EvmAddress encode and decode round-trip`() = runBlockingSuspend {
        val original = AccountType.EvmAddress("0xABCDEF123456")
        val typeString = BackupLocalModule.getAccountTypeString(original)
        val data = BackupLocalModule.getDataForEncryption(original)
        val decoded = BackupLocalModule.getAccountTypeFromData(typeString, data!!)

        assertTrue(decoded is AccountType.EvmAddress)
        assertEquals(original.address, (decoded as AccountType.EvmAddress).address)
    }

    @Test
    fun backup_zcashSaplingSpendingKey_roundTripsBackToTheSameType() = runBlockingSuspend {
        assertSaplingKeyRoundTrip("secret-extended-key-main1qsaplingspendingkey")
    }

    @Test
    fun backup_zcashSaplingViewingKey_roundTripsBackToTheSameType() = runBlockingSuspend {
        assertSaplingKeyRoundTrip("zxviews1qsaplingviewingkey")
    }

    private suspend fun assertSaplingKeyRoundTrip(key: String) {
        val original = AccountType.ZCashSaplingKey(key)
        val typeString = BackupLocalModule.getAccountTypeString(original)
        val data = BackupLocalModule.getDataForEncryption(original)

        assertEquals("zcash_sapling_key", typeString)
        assertEquals(original, BackupLocalModule.getAccountTypeFromData(typeString, data!!))
    }

    // endregion

    // region THORChain/Maya watch addresses

    private val bip39TestVectorSeed = AccountType.Mnemonic(validMnemonicWords, "", MnemonicScheme.Standard).seed
    private val thorAddress = ThorchainKit.getAddress(bip39TestVectorSeed, Network.Mainnet).toString()
    private val mayaAddress = ThorchainKit.getAddress(bip39TestVectorSeed, Network.MayaMainnet).toString()

    @Test
    fun getAccountTypeFromData_thorchainAddressRoundTrip_restoresSameAccountType() = runBlockingSuspend {
        assertRoundTrip(AccountType.ThorchainAddress(thorAddress), "thorchain_address")
    }

    @Test
    fun getAccountTypeFromData_mayachainAddressRoundTrip_restoresSameAccountType() = runBlockingSuspend {
        assertRoundTrip(AccountType.MayachainAddress(mayaAddress), "mayachain_address")
    }

    @Test
    fun getAccountTypeFromData_malformedAddress_returnsNull() = runBlockingSuspend {
        for (type in listOf("thorchain_address", "mayachain_address")) {
            for (malformed in listOf("not-an-address", thorAddress.dropLast(1), mayaAddress.dropLast(1))) {
                assertNull(decodeAddress(type, malformed))
            }
        }
    }

    @Test
    fun getAccountTypeFromData_mayaAddressUnderThorchainType_returnsNull() = runBlockingSuspend {
        assertNull(decodeAddress("thorchain_address", mayaAddress))
    }

    @Test
    fun getAccountTypeFromData_thorAddressUnderMayachainType_returnsNull() = runBlockingSuspend {
        assertNull(decodeAddress("mayachain_address", thorAddress))
    }

    private suspend fun decodeAddress(type: String, address: String) =
        BackupLocalModule.getAccountTypeFromData(type, address.toByteArray(Charsets.UTF_8))

    private suspend fun assertRoundTrip(original: AccountType, expectedTypeString: String) {
        val typeString = BackupLocalModule.getAccountTypeString(original)
        val data = requireNotNull(BackupLocalModule.getDataForEncryption(original))

        assertEquals(expectedTypeString, typeString)
        assertEquals(original, BackupLocalModule.getAccountTypeFromData(typeString, data))
    }

    // endregion

    // region SLIP-39

    @Test
    fun getAccountTypeFromData_slip39RoundTrip_restoresSameShareAndSeed() = withSlip39Factory {
        val original = Slip39TestShares.slip39Type(passphrase = "TREZOR")

        assertRoundTrip(original, "slip39")
    }

    @Test
    fun getAccountTypeFromData_slip39SpacesOnlyPassphrase_restoresSamePassphraseAndSeed() = withSlip39Factory {
        val original = Slip39TestShares.slip39Type(passphrase = "   ")

        assertRoundTrip(original, "slip39")
    }

    @Test
    fun getAccountTypeFromData_slip39ShareOfLargerSet_returnsNull()= withSlip39Factory {
        val data = Slip39TestShares.BASIC_20_3OF6[0].toByteArray(Charsets.UTF_8)

        assertNull(BackupLocalModule.getAccountTypeFromData("slip39", data))
    }

    @Test
    fun getAccountTypeFromData_slip39InvalidShare_returnsNull() = withSlip39Factory {
        val data = Slip39TestShares.BASIC_20_3OF6_CANONICAL.reversed().joinToString(" ").toByteArray(Charsets.UTF_8)

        assertNull(BackupLocalModule.getAccountTypeFromData("slip39", data))
    }

    @Test
    fun getAccountTypeFromData_unknownType_returnsNull() = runBlockingSuspend {
        assertNull(BackupLocalModule.getAccountTypeFromData("future_type", "payload".toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun getAccountTypeFromData_monero_restoresInsideNativeWalletReplacement() {
        val words = List(25) { "word" }
        val restored = AccountType.MnemonicMonero(words, "password", 5L, "wallet")
        var replacing = false
        val useCase = mockk<MoneroWalletUseCase> {
            coEvery { restore(words, 5L) } coAnswers { restored.takeIf { replacing } }
        }
        val manager = mockk<MoneroKitManager> {
            coEvery { replaceNativeWallet<AccountType.MnemonicMonero>(any()) } coAnswers {
                replacing = true
                firstArg<suspend () -> AccountType.MnemonicMonero?>().invoke()
            }
        }
        startKoin { modules(module { single { useCase }; single { manager } }) }
        try {
            val data = "${words.joinToString(" ")}@5".toByteArray(Charsets.UTF_8)
            val type = runBlockingSuspend { BackupLocalModule.getAccountTypeFromData("mnemonic_monero", data) }
            assertEquals(restored, type)
        } finally {
            stopKoin()
        }
    }

    private fun withSlip39Factory(block: suspend () -> Unit) {
        startKoin { modules(module { single { Slip39TestShares.slip39Factory() } }) }
        try {
            runBlockingSuspend(block)
        } finally {
            stopKoin()
        }
    }

    // endregion

    private fun withWordsManager(block: suspend () -> Unit) {
        startKoin { modules(module { factory { WordsManager(Mnemonic()) } }) }
        try {
            runBlockingSuspend(block)
        } finally {
            stopKoin()
        }
    }

    private fun <T> runBlockingSuspend(block: suspend () -> T): T {
        return kotlinx.coroutines.runBlocking { block() }
    }

    // region Real Backup File Tests

    @Test
    fun `decode v2 wallet backup file structure`() {
        val json = loadResourceFile("backup/wallet_backup_v2_sample.json")

        val walletBackup = gson.fromJson(json, BackupLocalModule.WalletBackup::class.java)

        assertNotNull(walletBackup)
        assertEquals(2, walletBackup.version)
        assertEquals("mnemonic", walletBackup.type)
        assertTrue(walletBackup.fileBackup)

        // Verify crypto structure
        assertNotNull(walletBackup.crypto)
        assertEquals("aes-128-ctr", walletBackup.crypto.cipher)
        assertEquals("scrypt", walletBackup.crypto.kdf)
        assertNotNull(walletBackup.crypto.cipherparams.iv)
        assertNotNull(walletBackup.crypto.ciphertext)
        assertNotNull(walletBackup.crypto.mac)

        // Verify KDF params
        assertEquals(32, walletBackup.crypto.kdfparams.dklen)
        assertEquals(16384, walletBackup.crypto.kdfparams.n)
        assertEquals(4, walletBackup.crypto.kdfparams.p)
        assertEquals(8, walletBackup.crypto.kdfparams.r)
        assertEquals("pcash", walletBackup.crypto.kdfparams.salt)
    }

    @Test
    fun `decode v2 wallet backup with 5 enabled wallets`() {
        val json = loadResourceFile("backup/wallet_backup_v2_sample.json")
        val walletBackup = gson.fromJson(json, BackupLocalModule.WalletBackup::class.java)

        // Verify 5 wallets present
        assertNotNull(walletBackup.enabledWallets)
        assertEquals(5, walletBackup.enabledWallets!!.size)

        val wallets = walletBackup.enabledWallets!!

        // BTC bip84
        val btcWallet = wallets.find { it.tokenQueryId == "bitcoin|derived:bip84" }
        assertNotNull("BTC bip84 wallet should exist", btcWallet)
        assertEquals("BTC", btcWallet!!.coinCode)
        assertEquals("Bitcoin", btcWallet.coinName)
        assertEquals(8, btcWallet.decimals)

        // ETH
        val ethWallet = wallets.find { it.tokenQueryId == "ethereum|native" }
        assertNotNull("ETH wallet should exist", ethWallet)
        assertEquals("ETH", ethWallet!!.coinCode)
        assertEquals("Ethereum", ethWallet.coinName)
        assertEquals(18, ethWallet.decimals)

        // Monero
        val xmrWallet = wallets.find { it.tokenQueryId == "monero|native" }
        assertNotNull("Monero wallet should exist", xmrWallet)
        assertEquals("XMR", xmrWallet!!.coinCode)
        assertEquals("Monero", xmrWallet.coinName)
        assertEquals(12, xmrWallet.decimals)
        assertNotNull("Monero should have birthday_height setting", xmrWallet.settings)

        // ZEC shielded
        val zecShieldedWallet = wallets.find { it.tokenQueryId == "zcash|address_spec_type:shielded" }
        assertNotNull("ZEC shielded wallet should exist", zecShieldedWallet)
        assertEquals("ZEC", zecShieldedWallet!!.coinCode)
        assertEquals("Zcash", zecShieldedWallet.coinName)
        assertEquals(8, zecShieldedWallet.decimals)
        assertNotNull("ZEC shielded should have birthday_height setting", zecShieldedWallet.settings)

        // ZEC BEP20
        val zecBep20Wallet = wallets.find {
            it.tokenQueryId.contains("binance-smart-chain") && it.coinCode == "ZEC"
        }
        assertNotNull("ZEC BEP20 wallet should exist", zecBep20Wallet)
        assertEquals("ZEC", zecBep20Wallet!!.coinCode)
        assertEquals("Zcash", zecBep20Wallet.coinName)
        assertEquals(18, zecBep20Wallet.decimals)
    }

    @Test
    fun `decode v2 full backup with 3 wallets`() {
        val json = loadResourceFile("backup/full_backup_v2_sample.json")
        val fullBackup = gson.fromJson(json, cash.p.terminal.modules.backuplocal.fullbackup.FullBackup::class.java)

        // Verify structure
        assertNotNull(fullBackup)
        assertEquals(2, fullBackup.version)
        assertNotNull(fullBackup.wallets)
        assertEquals(3, fullBackup.wallets!!.size)

        // Wallet 1: Watch Wallet (evm_address) - 7 assets
        val watchWallet = fullBackup.wallets!!.find { it.name == "Watch Wallet 1" }
        assertNotNull("Watch Wallet 1 should exist", watchWallet)
        assertEquals("evm_address", watchWallet!!.backup.type)
        assertEquals(7, watchWallet.backup.enabledWallets!!.size)

        // Wallet 2: Wallet 4 (mnemonic) - 5 assets
        val wallet4 = fullBackup.wallets!!.find { it.name == "Wallet 4" }
        assertNotNull("Wallet 4 should exist", wallet4)
        assertEquals("mnemonic", wallet4!!.backup.type)
        assertEquals(5, wallet4.backup.enabledWallets!!.size)

        // Wallet 3: Wallet 5 (mnemonic_monero) - 1 asset (Monero)
        val wallet5 = fullBackup.wallets!!.find { it.name == "Wallet 5" }
        assertNotNull("Wallet 5 should exist", wallet5)
        assertEquals("mnemonic_monero", wallet5!!.backup.type)
        assertEquals(1, wallet5.backup.enabledWallets!!.size)
        assertEquals("XMR", wallet5.backup.enabledWallets!![0].coinCode)
        assertEquals("monero|native", wallet5.backup.enabledWallets!![0].tokenQueryId)
    }

    private fun loadResourceFile(path: String): String {
        return javaClass.classLoader!!.getResourceAsStream(path)!!
            .bufferedReader()
            .use { it.readText() }
    }

    // endregion

    private companion object {
        const val HIGH_BIT_KEY = "f1e2d3c4b5a69788796a5b4c3d2e1f00112233445566778899aabbccddeeff01"
        const val LEADING_ZERO_KEY = "00123456789abcdef0112233445566778899aabbccddeeff0011223344556677"
        const val REGULAR_KEY = "4c0883a69102937d6231471b5dbb6204fe5129617082792ae468d01a3f362318"
    }
}

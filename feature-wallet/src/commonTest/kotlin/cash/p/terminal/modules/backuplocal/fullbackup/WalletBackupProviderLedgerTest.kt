package cash.p.terminal.modules.backuplocal.fullbackup

import cash.p.terminal.core.IAccountFactory
import cash.p.terminal.core.managers.EncryptDecryptManager
import cash.p.terminal.core.managers.WordsManager
import cash.p.terminal.modules.backuplocal.BackupLocalModule
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

class WalletBackupProviderLedgerTest {

    private val accountFactory = mockk<IAccountFactory> {
        every { getUniqueName(any(), any()) } answers { firstArg() }
        every { account(any(), any(), any(), any(), any()) } answers {
            Account(firstArg<String>(), firstArg<String>(), secondArg<AccountType>(), AccountOrigin.Restored, 0)
        }
    }
    private val provider = WalletBackupProvider(
        walletStorage = mockk(relaxed = true),
        settingsManager = mockk(relaxed = true),
        accountManager = mockk(relaxed = true),
        accountFactory = accountFactory,
        walletManager = mockk(relaxed = true),
        restoreSettingsManager = mockk(relaxed = true),
        marketFavoritesManager = mockk(relaxed = true),
        appSettingsBackup = mockk(relaxed = true),
    )
    private val key = requireNotNull(EncryptDecryptManager.getKey(PASSWORD, BackupLocalModule.kdfDefault))

    @Before
    fun setUp() {
        // The backup MAC hashes with ETH-KECCAK-256, which EthereumKit registers at runtime.
        EthereumKit.init()
        startKoin { modules(module { factory { WordsManager(Mnemonic()) } }) }
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun decryptedFullBackup_ledgerEntryFailingStrictBip39_skipsOnlyThatEntry() = runBlocking {
        val backup = fullBackup(
            "bad checksum" to ledgerEntry(LEDGER_WORDS.dropLast(1) + "abandon"),
            "comma" to ledgerEntry(LEDGER_WORDS.dropLast(1) + "skin,skin"),
            "ampersand" to ledgerEntry(LEDGER_WORDS.dropLast(1) + "skin&skin"),
            "valid" to entry(AccountType.Mnemonic(STANDARD_WORDS, "", MnemonicScheme.Standard)),
        )

        val restored = decrypt(backup, BackupSource.Authenticated)

        assertEquals(listOf(AccountType.Mnemonic(STANDARD_WORDS, "", MnemonicScheme.Standard)), restored)
    }

    @Test
    fun decryptedFullBackup_authenticatedLedgerEntry_restoresLedgerScheme() = runBlocking {
        val ledger = AccountType.Mnemonic(LEDGER_WORDS, "pass", MnemonicScheme.Ledger)

        val restored = decrypt(fullBackup("ledger" to entry(ledger)), BackupSource.Authenticated)

        assertEquals(listOf(ledger), restored)
    }

    @Test
    fun decryptedFullBackup_legacyLedgerEntry_isSkipped() = runBlocking {
        val backup = fullBackup(
            "ledger" to ledgerEntry(LEDGER_WORDS),
            "standard" to entry(AccountType.Mnemonic(STANDARD_WORDS, "", MnemonicScheme.Standard)),
        )

        val restored = decrypt(backup, BackupSource.Legacy)

        assertEquals(listOf(AccountType.Mnemonic(STANDARD_WORDS, "", MnemonicScheme.Standard)), restored)
    }

    private suspend fun decrypt(backup: FullBackup, source: BackupSource): List<AccountType> =
        provider.decryptedFullBackupWithKey(backup, key, BackupLocalModule.kdfDefault, PASSWORD, source)
            .wallets.map { it.account.type }

    private fun ledgerEntry(words: List<String>) = entry(AccountType.Mnemonic(words, "", MnemonicScheme.Ledger))

    private fun entry(type: AccountType) = BackupLocalModule.WalletBackup(
        crypto = encryptedBackupCrypto(requireNotNull(BackupLocalModule.getDataForEncryption(type)), key, PASSWORD),
        id = "id",
        type = BackupLocalModule.getAccountTypeString(type),
        enabledWallets = emptyList(),
        manualBackup = true,
        fileBackup = true,
        timestamp = 0,
        version = 2,
    )

    private fun fullBackup(vararg wallets: Pair<String, BackupLocalModule.WalletBackup>) = FullBackup(
        wallets = wallets.map { (name, backup) -> WalletBackup2(name, backup) },
        watchlist = null,
        settings = null,
        contacts = null,
        timestamp = 0,
        version = 2,
        id = "id",
    )

    private companion object {
        const val PASSWORD = "password"
        val LEDGER_WORDS = ("glory promote mansion idle axis finger extra february uncover one trip resource " +
            "lawn turtle enact monster seven myth punch hobby comfort wild raise skin").split(" ")
        val STANDARD_WORDS = ("abandon abandon abandon abandon abandon abandon " +
            "abandon abandon abandon abandon abandon about").split(" ")
    }
}

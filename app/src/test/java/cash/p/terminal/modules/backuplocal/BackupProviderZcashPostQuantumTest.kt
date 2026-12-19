package cash.p.terminal.modules.backuplocal

import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IDeletedWalletChecker
import cash.p.terminal.wallet.IEnabledWalletStorage
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.WalletStorage
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.EnabledWallet
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.useCases.GetHardwarePublicKeyForWalletUseCase
import cash.p.terminal.wallet.zcashAddressSpecTokenQueries
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.hdwalletkit.Language
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

internal class BackupProviderZcashPostQuantumTest : BackupProviderRestoreTestFixture() {

    private val postQuantumQueryId =
        TokenQuery(BlockchainType.Zcash, TokenType.AddressSpecTyped(TokenType.AddressSpecType.PostQuantum)).id
    private val allZcashQueryIds = zcashAddressSpecTokenQueries.map { it.id }

    @Test
    fun restoreFromV4BinaryBackup_fullBackupWithZcashPostQuantum_restoresIt() = runTest {
        val accountToBackup = freshSeedAccount("backup-account-id", AccountOrigin.Created)
        every { accountManager.accounts } returns listOf(accountToBackup)
        every { walletStorage.enabledWallets(accountToBackup.id) } returns
            allZcashQueryIds.map { zcashRow(it, accountToBackup.id) }

        val binary = backupProvider.createFullBackupV4Binary(listOf(accountToBackup.id), PASSPHRASE, null, null)

        every { accountFactory.account(any(), any(), any(), any(), any()) } returns
            freshSeedAccount("restored-zcash-account", AccountOrigin.Restored)
        curateZcash()
        val saved = captureRestoredWallets()
        val decrypted = requireNotNull(backupProvider.restoreFromV4BinaryBackup(binary, PASSPHRASE))
        backupProvider.restoreFullBackup(decrypted, PASSPHRASE)

        assertEquals(allZcashQueryIds.toSet(), saved.captured.map { it.tokenQueryId }.toSet())
    }

    @Test
    fun restoreSingleWalletBackup_oldSeedBackupWithoutPostQuantum_loadsZcashPostQuantum() = runTest {
        val account = freshSeedAccount("restored-zcash-account", AccountOrigin.Restored)
        curateZcash()
        val saved = captureRestoredWallets()
        val oldBackupQueryIds = allZcashQueryIds - postQuantumQueryId

        backupProvider.restoreSingleWalletBackup(
            walletBackupItem(
                enabledWallets = oldBackupQueryIds.map { backedUpWallet(it, decimals = 8) },
                account = account,
            )
        )

        assertFalse(postQuantumQueryId in saved.captured.map { it.tokenQueryId })
        val loaded = loadedWallets(saved.captured, account)
        assertEquals(allZcashQueryIds.toSet(), loaded.map { it.token.tokenQuery.id }.toSet())
    }

    private fun freshSeedAccount(id: String, origin: AccountOrigin) = Account(
        id = id,
        name = id,
        type = AccountType.Mnemonic(
            words = Mnemonic().generate(Mnemonic.EntropyStrength.Default, Language.English),
            passphrase = "",
            scheme = MnemonicScheme.Standard,
        ),
        origin = origin,
        level = 0,
    )

    private suspend fun loadedWallets(rows: List<EnabledWallet>, account: Account) = WalletStorage(
        marketKit = marketKit,
        storage = mockk<IEnabledWalletStorage> { every { enabledWallets(account.id) } returns rows },
        getHardwarePublicKeyForWalletUseCase = GetHardwarePublicKeyForWalletUseCase(mockk()),
        walletFactory = WalletFactory(mockk(relaxed = true)),
        deletedWalletChecker = mockk<IDeletedWalletChecker> {
            coEvery { getDeletedTokenQueryIds(account.id) } returns emptySet()
        },
    ).wallets(account)

    private fun curateZcash() {
        val zcash = Blockchain(BlockchainType.Zcash, "Zcash", null)
        val coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC")
        every { marketKit.tokens(any<List<TokenQuery>>()) } answers {
            firstArg<List<TokenQuery>>().filter { it.id in allZcashQueryIds }.map { query ->
                Token(coin = coin, blockchain = zcash, type = query.tokenType, decimals = 8)
            }
        }
        every { marketKit.blockchains(any<List<String>>()) } returns listOf(zcash)
    }

    private fun zcashRow(tokenQueryId: String, accountId: String) = EnabledWallet(
        tokenQueryId = tokenQueryId,
        accountId = accountId,
        coinName = "Zcash",
        coinCode = "ZEC",
        coinDecimals = 8,
        coinImage = null,
    )

    private companion object {
        const val PASSPHRASE = "correct horse battery staple"
    }
}

package cash.p.terminal.modules.manageaccount

import cash.p.terminal.core.utils.MoneroGoldenSeeds
import cash.p.terminal.modules.manageaccount.ManageAccountModule.BackupItem
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IWalletManager
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.math.BigInteger
import cash.p.terminal.wallet.MnemonicScheme

@OptIn(ExperimentalCoroutinesApi::class)
class ManageAccountViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private val accountManager = mockk<IAccountManager>(relaxed = true) {
        every { accountsFlow } returns MutableSharedFlow()
    }

    // Seed accounts with a backup look up enabled wallets for the Monero row.
    private val walletManager = mockk<IWalletManager> { coEvery { getWallets(any()) } returns emptyList() }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        startKoin { modules(module { single { walletManager } }) }
    }

    @After
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
    }

    @Test
    fun getMoneroSpendKey_moneroAccount_returnsKeyDerivedFromThatAccount() {
        val first = createViewModel(moneroAccount("first", MoneroGoldenSeeds.SEED_0))
        val second = createViewModel(moneroAccount("second", MoneroGoldenSeeds.SEED_1))

        assertEquals(MoneroGoldenSeeds.SPEND_KEY_0, first.getMoneroSpendKey())
        assertEquals(MoneroGoldenSeeds.VIEW_KEY_0, first.getMoneroViewKey())
        assertEquals(MoneroGoldenSeeds.SPEND_KEY_1, second.getMoneroSpendKey())
        assertEquals(MoneroGoldenSeeds.VIEW_KEY_1, second.getMoneroViewKey())
    }

    @Test
    fun getKeyActions_moneroAccountWithValidWords_showsViewAndSpendKey() = runTest(dispatcher) {
        val viewModel = createViewModel(moneroAccount("first", MoneroGoldenSeeds.SEED_0))
        advanceUntilIdle()

        assertEquals(
            listOf(
                ManageAccountModule.KeyAction.RecoveryPhrase,
                ManageAccountModule.KeyAction.ViewKey,
                ManageAccountModule.KeyAction.SpendKey
            ),
            viewModel.viewState.keyActions
        )
    }

    @Test
    fun getKeyActions_moneroAccountWithUnderivableWords_hidesViewAndSpendKey() = runTest(dispatcher) {
        val viewModel = createViewModel(moneroAccount("first", words = emptyList()))
        advanceUntilIdle()

        assertEquals(
            listOf(ManageAccountModule.KeyAction.RecoveryPhrase),
            viewModel.viewState.keyActions
        )
    }

    @Test
    fun getMoneroViewKey_underivableWords_returnsNull() {
        val viewModel = createViewModel(moneroAccount("first", words = emptyList()))

        assertNull(viewModel.getMoneroViewKey())
        assertNull(viewModel.getMoneroSpendKey())
    }

    @Test
    fun getMoneroViewKey_nonMoneroAccount_returnsNull() {
        val viewModel = createViewModel(
            account("evm", AccountType.EvmPrivateKey(BigInteger.ONE))
        )

        assertNull(viewModel.getMoneroViewKey())
        assertNull(viewModel.getMoneroSpendKey())
    }

    @Test
    fun getBackupItems_zcashSpendingKey_offersLocalBackupOnly() {
        val viewModel = createViewModel(
            account("zec", AccountType.ZCashSaplingKey(ZCASH_SPENDING_KEY), isBackedUp = false)
        )

        val backupItem = viewModel.viewState.backupActions.single() as BackupItem.LocalBackup
        assertFalse(backupItem.showAttention)
    }

    @Test
    fun getBackupItems_mnemonicWithoutBackup_offersManualBackup() {
        val viewModel = createViewModel(
            account("mnemonic", AccountType.Mnemonic(MNEMONIC_WORDS, "", MnemonicScheme.Standard), isBackedUp = false)
        )

        assertTrue(viewModel.viewState.backupActions.any { it is BackupItem.ManualBackup })
    }

    @Test
    fun getBackupItems_slip39WithoutBackup_offersManualShamirAndLocalBackupWithAttention() {
        val viewModel = createViewModel(account("slip39", SLIP39, isBackedUp = false))

        val items = viewModel.viewState.backupActions
        assertEquals(
            listOf(
                BackupItem.ManualBackup::class,
                BackupItem.ShamirBackup::class,
                BackupItem.LocalBackup::class,
                BackupItem.InfoText::class
            ),
            items.map { it::class }
        )
        assertTrue(items.filterIsInstance<BackupItem.ShamirBackup>().single().showAttention)
    }

    @Test
    fun getBackupItems_slip39BackedUp_completesManualAndClearsShamirAttention() {
        val viewModel = createViewModel(account("slip39", SLIP39, isBackedUp = true))

        val items = viewModel.viewState.backupActions
        assertTrue(items.filterIsInstance<BackupItem.ManualBackup>().single().completed)
        assertFalse(items.filterIsInstance<BackupItem.ShamirBackup>().single().showAttention)
    }

    @Test
    fun getBackupItems_mnemonic_offersNoShamirBackup() {
        val viewModel = createViewModel(
            account("mnemonic", AccountType.Mnemonic(MNEMONIC_WORDS, "", MnemonicScheme.Standard), isBackedUp = false)
        )

        assertEquals(
            listOf(BackupItem.ManualBackup::class, BackupItem.LocalBackup::class, BackupItem.InfoText::class),
            viewModel.viewState.backupActions.map { it::class }
        )
    }

    @Test
    fun getKeyActions_slip39WithoutMonero_showsPhraseAndKeys() = runTest(dispatcher) {
        val viewModel = createViewModel(account("slip39", SLIP39))
        advanceUntilIdle()

        assertEquals(
            listOf(
                ManageAccountModule.KeyAction.RecoveryPhrase,
                ManageAccountModule.KeyAction.PrivateKeys,
                ManageAccountModule.KeyAction.PublicKeys
            ),
            viewModel.viewState.keyActions
        )
    }

    @Test
    fun getBackupItems_hardwareCard_offersNoBackup() {
        val viewModel = createViewModel(
            account("card", AccountType.HardwareCard("card", 0, "key", 0), isBackedUp = false)
        )

        assertEquals(emptyList<BackupItem>(), viewModel.viewState.backupActions)
    }

    @Test
    fun viewState_mnemonicAccount_offersEmergencyTransfer() {
        val viewModel = createViewModel(account("mnemonic", AccountType.Mnemonic(
            MNEMONIC_WORDS,
            "",
            MnemonicScheme.Standard,
        )))

        assertTrue(viewModel.viewState.canEmergencyTransfer)
    }

    @Test
    fun viewState_watchAccount_hidesEmergencyTransfer() {
        val viewModel = createViewModel(account("watch", AccountType.EvmAddress(EVM_ADDRESS)))

        assertFalse(viewModel.viewState.canEmergencyTransfer)
    }

    @Test
    fun viewState_hardwareCard_hidesEmergencyTransfer() {
        val viewModel = createViewModel(account("card", AccountType.HardwareCard("card", 0, "key", 0)))

        assertFalse(viewModel.viewState.canEmergencyTransfer)
    }

    @Test
    fun viewState_eligibleBackedUpMnemonic_showsAndEnablesTangemImport() {
        val viewModel = createViewModel(
            account("mnemonic", AccountType.Mnemonic(MNEMONIC_WORDS, "", MnemonicScheme.Standard), isBackedUp = true)
        )

        assertTrue(viewModel.viewState.canShowTransferToTangem)
        assertTrue(viewModel.viewState.canTransferToTangem)
    }

    @Test
    fun viewState_eligibleUnbackedUpMnemonic_showsAndDisablesTangemImport() {
        val viewModel = createViewModel(
            account("mnemonic", AccountType.Mnemonic(MNEMONIC_WORDS, "", MnemonicScheme.Standard), isBackedUp = false)
        )

        assertTrue(viewModel.viewState.canShowTransferToTangem)
        assertFalse(viewModel.viewState.canTransferToTangem)
    }

    @Test
    fun viewState_eligibleMnemonicBecomesBackedUp_enablesTangemImport() = runTest(dispatcher) {
        val accountsFlow = MutableSharedFlow<List<Account>>()
        every { accountManager.accountsFlow } returns accountsFlow
        val unbacked = account(
            "mnemonic",
            AccountType.Mnemonic(MNEMONIC_WORDS, "", MnemonicScheme.Standard),
            isBackedUp = false,
        )
        val viewModel = createViewModel(unbacked)
        assertFalse(viewModel.viewState.canTransferToTangem)

        accountsFlow.emit(listOf(unbacked.copy(isBackedUp = true)))
        advanceUntilIdle()

        assertTrue(viewModel.viewState.canShowTransferToTangem)
        assertTrue(viewModel.viewState.canTransferToTangem)
    }

    @Test
    fun viewState_nonStandardMnemonic_hidesTangemImport() {
        val invalidChecksum = List(12) { "abandon" }
        val viewModel = createViewModel(
            account("nonstandard", AccountType.Mnemonic(invalidChecksum, "", MnemonicScheme.Standard))
        )

        assertFalse(viewModel.viewState.canShowTransferToTangem)
        assertFalse(viewModel.viewState.canTransferToTangem)
    }

    @Test
    fun viewState_nonEnglishMnemonic_hidesTangemImport() {
        val viewModel = createViewModel(
            account("spanish", AccountType.Mnemonic(SPANISH_WORDS, "", MnemonicScheme.Standard))
        )

        assertFalse(viewModel.viewState.canShowTransferToTangem)
        assertFalse(viewModel.viewState.canTransferToTangem)
    }

    @Test
    fun viewState_ledgerMnemonic_hidesTangemImport() {
        val viewModel = createViewModel(
            account("ledger", AccountType.Mnemonic(MNEMONIC_WORDS, "", MnemonicScheme.Ledger))
        )

        assertFalse(viewModel.viewState.canShowTransferToTangem)
        assertFalse(viewModel.viewState.canTransferToTangem)
    }

    @Test
    fun viewState_hardwareWatchAndShamirAccounts_hideTangemImport() {
        val accounts = listOf(
            account("card", AccountType.HardwareCard("card", 0, "key", 0)),
            account("watch", AccountType.EvmAddress(EVM_ADDRESS)),
            account("slip39", SLIP39),
        )

        accounts.forEach { acc ->
            val viewModel = createViewModel(acc)
            assertFalse(viewModel.viewState.canShowTransferToTangem)
            assertFalse(viewModel.viewState.canTransferToTangem)
        }
    }

    private fun createViewModel(account: Account) = ManageAccountViewModel(account, accountManager)

    private fun moneroAccount(id: String, words: List<String>) = account(
        id = id,
        type = AccountType.MnemonicMonero(
            words = words,
            password = "password",
            height = 1,
            walletInnerName = "wallet-$id"
        )
    )

    private fun account(id: String, type: AccountType, isBackedUp: Boolean = true) = Account(
        id = id,
        name = "Account $id",
        type = type,
        origin = AccountOrigin.Restored,
        level = 0,
        isBackedUp = isBackedUp
    )

    private companion object {
        const val ZCASH_SPENDING_KEY = "secret-extended-key-main1qsaplingspendingkey"
        const val EVM_ADDRESS = "0x0000000000000000000000000000000000000001"
        val MNEMONIC_WORDS = List(11) { "abandon" } + "about"
        val SPANISH_WORDS = List(11) { "a\u0301baco" } + "abierto"
        val SLIP39 = AccountType.Slip39(List(20) { "academic" }, passphrase = "", seed = ByteArray(16))
    }
}

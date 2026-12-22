package cash.p.terminal.modules.manageaccounts

import android.content.SharedPreferences
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.storage.PendingTangemImportStoreImpl
import cash.p.terminal.tangem.domain.usecase.IClearPendingTangemImportUseCase
import cash.p.terminal.tangem.domain.usecase.INfcStatusProvider
import cash.p.terminal.tangem.domain.usecase.IPendingTangemImportStore
import cash.p.terminal.tangem.domain.usecase.PendingTangemImport
import cash.p.terminal.tangem.domain.usecase.PendingTangemImportLookup
import cash.p.terminal.tangem.domain.usecase.TangemImportStage
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MnemonicScheme
import io.horizontalsystems.core.IEncryptionManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import java.security.GeneralSecurityException

@OptIn(ExperimentalCoroutinesApi::class)
class PendingTangemImportViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val accountsFlow = MutableSharedFlow<List<Account>>() // replay = 0, matches AccountManager
    private val pendingMapFlow = MutableStateFlow<Map<String, PendingTangemImport>>(emptyMap())
    private var visibleAccounts: List<Account> = emptyList()
    private var hasNfcHardware: Boolean = true

    private val accountManager = mockk<IAccountManager> {
        every { accountsFlow } returns this@PendingTangemImportViewModelTest.accountsFlow
        every { accounts } answers { this@PendingTangemImportViewModelTest.visibleAccounts }
    }
    private val nfcStatusProvider = mockk<INfcStatusProvider> {
        every { hasNfcHardware() } answers { hasNfcHardware }
    }
    private val pendingStore = mockk<IPendingTangemImportStore> {
        every { pendingMapFlow } returns this@PendingTangemImportViewModelTest.pendingMapFlow
        coEvery { refresh() } returns Unit
    }
    private val clearPendingTangemImportUseCase = mockk<IClearPendingTangemImportUseCase>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun uiState_replayZeroAccountsFlow_emitsImmediatelyFromAccountManagerCache() {
        val eligible = eligibleAccount("acc-1", "Wallet 1")
        visibleAccounts = listOf(eligible)
        pendingMapFlow.value = mapOf("acc-1" to pending("acc-1", TangemImportStage.AWAITING_BACKUP))

        val viewModel = createViewModel()

        assertEquals(
            PendingTangemImportBannerState(
                accountId = "acc-1",
                accountName = "Wallet 1",
                stage = TangemImportStage.AWAITING_BACKUP,
            ),
            viewModel.uiState.value,
        )
    }

    @Test
    fun uiState_partialImportSubsetEmission_preservesFullVisibleAccounts() = runTest(dispatcher) {
        val pendingAccount = eligibleAccount("acc-1", "Wallet 1")
        val importedOther = eligibleAccount("acc-2", "Imported")
        visibleAccounts = listOf(pendingAccount, importedOther)
        pendingMapFlow.value = mapOf("acc-1" to pending("acc-1", TangemImportStage.FINALIZING_BACKUP))

        val viewModel = createViewModel()
        // AccountManager.import() emits only the newly imported account, not the full cache.
        accountsFlow.emit(listOf(importedOther))

        assertEquals(
            PendingTangemImportBannerState(
                accountId = "acc-1",
                accountName = "Wallet 1",
                stage = TangemImportStage.FINALIZING_BACKUP,
            ),
            viewModel.uiState.value,
        )
    }

    @Test
    fun uiState_hiddenDuressAccount_returnsNullUntilAccountBecomesVisible() = runTest(dispatcher) {
        val hiddenAccount = eligibleAccount("hidden-1", "Hidden")
        visibleAccounts = listOf(eligibleAccount("acc-0", "Main"))
        pendingMapFlow.value = mapOf("hidden-1" to pending("hidden-1", TangemImportStage.AWAITING_BACKUP))

        val viewModel = createViewModel()
        assertNull(viewModel.uiState.value)

        visibleAccounts = listOf(hiddenAccount)
        accountsFlow.emit(visibleAccounts)

        assertEquals(
            PendingTangemImportBannerState(
                accountId = "hidden-1",
                accountName = "Hidden",
                stage = TangemImportStage.AWAITING_BACKUP,
            ),
            viewModel.uiState.value,
        )
    }

    @Test
    fun uiState_noNfcHardware_returnsNull() {
        hasNfcHardware = false
        visibleAccounts = listOf(eligibleAccount("acc-1", "Wallet 1"))
        pendingMapFlow.value = mapOf("acc-1" to pending("acc-1", TangemImportStage.AWAITING_BACKUP))

        val viewModel = createViewModel()

        assertNull(viewModel.uiState.value)
    }

    @Test
    fun uiState_unbackedUpOrIneligibleAccount_returnsNull() {
        val unbacked = eligibleAccount("acc-1", "Unbacked", isBackedUp = false)
        val ledger = Account(
            id = "acc-2",
            name = "Ledger",
            type = AccountType.Mnemonic(MNEMONIC_WORDS, "", MnemonicScheme.Ledger),
            origin = AccountOrigin.Restored,
            level = 0,
            isBackedUp = true,
        )
        visibleAccounts = listOf(unbacked, ledger)
        pendingMapFlow.value = mapOf(
            "acc-1" to pending("acc-1", TangemImportStage.AWAITING_BACKUP),
            "acc-2" to pending("acc-2", TangemImportStage.AWAITING_BACKUP),
        )

        val viewModel = createViewModel()

        assertNull(viewModel.uiState.value)
    }

    @Test
    fun uiState_backupCompletedStage_surfacesBackupCompletedStage() {
        visibleAccounts = listOf(eligibleAccount("acc-1", "Wallet 1"))
        pendingMapFlow.value = mapOf("acc-1" to pending("acc-1", TangemImportStage.BACKUP_COMPLETED))

        val viewModel = createViewModel()

        assertEquals(
            PendingTangemImportBannerState(
                accountId = "acc-1",
                accountName = "Wallet 1",
                stage = TangemImportStage.BACKUP_COMPLETED,
            ),
            viewModel.uiState.value,
        )
    }

    @Test
    fun onDismiss_hidesCurrentStageWithoutClearingAndReshowsOnNextStage() {
        visibleAccounts = listOf(eligibleAccount("acc-1", "Wallet 1"))
        pendingMapFlow.value = mapOf("acc-1" to pending("acc-1", TangemImportStage.AWAITING_BACKUP))
        val viewModel = createViewModel()

        viewModel.onDismiss("acc-1", TangemImportStage.AWAITING_BACKUP)

        assertNull(viewModel.uiState.value)
        coVerify(exactly = 0) { clearPendingTangemImportUseCase.clear(any()) }

        pendingMapFlow.value = mapOf("acc-1" to pending("acc-1", TangemImportStage.BACKUP_COMPLETED))
        assertEquals(
            TangemImportStage.BACKUP_COMPLETED,
            viewModel.uiState.value?.stage,
        )
    }

    @Test
    fun onCancelTransfer_delegatesToClearPendingTangemImportUseCase() = runTest(dispatcher) {
        visibleAccounts = listOf(eligibleAccount("acc-1", "Wallet 1"))
        pendingMapFlow.value = mapOf("acc-1" to pending("acc-1", TangemImportStage.AWAITING_BACKUP))
        val viewModel = createViewModel()

        viewModel.onCancelTransfer("acc-1")

        coVerify(exactly = 1) { clearPendingTangemImportUseCase.clear("acc-1") }
    }

    @Test
    fun store_saveReturnsFalseWhenEncryptionFails_andRefreshRecoversTransientDecryptFailure() = runTest(dispatcher) {
        val backing = linkedMapOf<String, String>()
        val editor = mockk<SharedPreferences.Editor>(relaxed = true) {
            every { putString(any(), any()) } answers {
                backing[firstArg()] = secondArg()
                this@mockk
            }
            every { remove(any()) } answers {
                backing.remove(firstArg())
                this@mockk
            }
            every { clear() } answers {
                backing.clear()
                this@mockk
            }
            every { commit() } returns true
        }
        val prefs = mockk<SharedPreferences>(relaxed = true) {
            every { all } answers { backing.toMap() }
            every { contains(any()) } answers { backing.containsKey(firstArg()) }
            every { edit() } returns editor
        }
        var failEncrypt = true
        var failSecondDecrypt = true
        val encryptionManager = object : IEncryptionManager {
            override fun encrypt(data: String): String {
                if (failEncrypt) throw GeneralSecurityException("keystore locked")
                return "enc:$data"
            }

            override fun decrypt(data: String): String {
                if (failSecondDecrypt && data.contains("\"acc-2\"")) {
                    throw GeneralSecurityException("transient unlock failure")
                }
                return data.removePrefix("enc:")
            }
        }
        val store = PendingTangemImportStoreImpl(
            prefs = prefs,
            encryptionManager = encryptionManager,
            dispatcherProvider = TestDispatcherProvider(dispatcher, backgroundScope),
        )

        assertFalse(store.save(pending("acc-1", TangemImportStage.AWAITING_BACKUP)))
        assertTrue(store.pendingMapFlow.value.isEmpty())

        failEncrypt = false
        assertTrue(store.save(pending("acc-1", TangemImportStage.AWAITING_BACKUP)))
        assertTrue(store.save(pending("acc-2", TangemImportStage.FINALIZING_BACKUP)))

        // Simulate fresh process restart where acc-1 decrypts and acc-2 transiently fails.
        val restartedStore = PendingTangemImportStoreImpl(
            prefs = prefs,
            encryptionManager = encryptionManager,
            dispatcherProvider = TestDispatcherProvider(dispatcher, backgroundScope),
        )
        restartedStore.refresh()
        assertEquals(setOf("acc-1"), restartedStore.pendingMapFlow.value.keys)
        assertEquals(PendingTangemImportLookup.Unreadable, restartedStore.lookupPending("acc-2"))

        // Once Keystore recovers, a subsequent refresh() loads the previously undecrypted acc-2 entry.
        failSecondDecrypt = false
        restartedStore.refresh()
        assertEquals(setOf("acc-1", "acc-2"), restartedStore.pendingMapFlow.value.keys)
        assertTrue(restartedStore.lookupPending("acc-2") is PendingTangemImportLookup.Found)
    }

    private fun createViewModel() = PendingTangemImportViewModel(
        accountManager = accountManager,
        nfcStatusProvider = nfcStatusProvider,
        pendingStore = pendingStore,
        clearPendingTangemImportUseCase = clearPendingTangemImportUseCase,
    )

    private fun eligibleAccount(id: String, name: String, isBackedUp: Boolean = true) = Account(
        id = id,
        name = name,
        type = AccountType.Mnemonic(MNEMONIC_WORDS, "", MnemonicScheme.Standard),
        origin = AccountOrigin.Restored,
        level = 0,
        isBackedUp = isBackedUp,
    )

    private fun pending(accountId: String, stage: TangemImportStage) = PendingTangemImport(
        sourceAccountId = accountId,
        primaryCardId = "CB79000000000001",
        primaryWalletPublicKeys = setOf("02aa"),
        backupCardIds = listOf("CB79000000000002"),
        linkedBackupCount = 1,
        stage = stage,
    )

    private companion object {
        val MNEMONIC_WORDS = List(11) { "abandon" } + "about"
    }
}

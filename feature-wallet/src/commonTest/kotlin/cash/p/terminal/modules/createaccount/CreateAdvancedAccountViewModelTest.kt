package cash.p.terminal.modules.createaccount

import cash.p.terminal.core.managers.MoneroKitManager
import cash.p.terminal.core.usecase.MoneroWalletUseCase
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import cash.p.terminal.core.IAccountFactory
import cash.p.terminal.core.WalletOnboardingStorage
import cash.p.terminal.core.managers.RestoreSettingsManager
import cash.p.terminal.core.managers.WalletActivator
import cash.p.terminal.core.managers.WordsManager
import cash.p.terminal.core.providers.PredefinedBlockchainSettingsProvider
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.PassphraseValidator
import cash.p.terminal.wallet.data.MnemonicKind
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.slip39.Slip39AccountTypeFactory
import cash.p.terminal.wallet.slip39.Slip39SecretSize
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.hdwalletkit.Language
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.mockk.Runs
import io.mockk.andThenJust
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CreateAdvancedAccountViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val accountFactory = mockk<IAccountFactory>()
    private val wordsManager = mockk<WordsManager>()
    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val walletActivator = mockk<WalletActivator>()
    private val passphraseValidator = PassphraseValidator()
    private val predefinedBlockchainSettingsProvider =
        mockk<PredefinedBlockchainSettingsProvider>(relaxed = true)
    private val restoreSettingsManager = mockk<RestoreSettingsManager>(relaxed = true)
    private val localStorage = mockk<WalletOnboardingStorage>()
    private val slip39AccountTypeFactory = mockk<Slip39AccountTypeFactory>()
    private val slip39Type = AccountType.Slip39(List(20) { "academic" }, PASSPHRASE, ByteArray(16))
    private var createdAccounts = 0

    @Before
    fun setUp() {
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } returns "translated"
        Dispatchers.setMain(dispatcher)
        every { accountFactory.getNextAccountName() } returns "Wallet 1"
        every { accountFactory.account(any(), any(), any(), any(), any()) } answers {
            account(secondArg())
        }
        every { localStorage.passphraseTermsAgreed } returns false
        coEvery { walletActivator.activateWalletsSuspended(any(), any()) } just Runs
    }

    @After
    fun tearDown() {
        unmockkObject(Translator)
        Dispatchers.resetMain()
    }

    @Test
    fun createMnemonicAccount_spanishLanguage_generatesSeedWithSelectedLanguage() =
        runTest(dispatcher) {
            val words = listOf(
                "fresa",
                "miope",
                "triste",
                "bozal",
                "etica",
                "risa",
                "virgo",
                "nariz",
                "grafico",
                "regla",
                "selva",
                "uva"
            )
            every { wordsManager.generateWords(12, Language.Spanish) } returns words
            val viewModel = createViewModel()

            viewModel.setMnemonicLanguage(Language.Spanish)
            viewModel.createMnemonicAccount()
            advanceUntilIdle()

            val mnemonic = assertIs<AccountType.Mnemonic>(viewModel.success)
            assertEquals(words, mnemonic.words)
            verify(exactly = 1) { wordsManager.generateWords(12, Language.Spanish) }
        }

    @Test
    fun shouldConfirmNonEnglishMnemonic_englishLanguage_returnsFalse() {
        val viewModel = createViewModel()

        assertFalse(viewModel.shouldConfirmNonEnglishMnemonic())
    }

    @Test
    fun setKind_moneroKindDisplaysEnglish_preservesSelectedLanguage() {
        val viewModel = createViewModel()

        viewModel.setMnemonicLanguage(Language.Japanese)
        assertTrue(viewModel.shouldConfirmNonEnglishMnemonic())

        viewModel.setKind(MONERO)

        assertEquals(Language.Japanese, viewModel.selectedLanguage)
        assertEquals(Language.English, viewModel.displayedLanguage)
        assertFalse(viewModel.languageSelectionEnabled)
        assertFalse(viewModel.shouldConfirmNonEnglishMnemonic())
    }

    @Test
    fun setKind_moneroThenBip39_restoresSelectedLanguage() {
        val viewModel = createViewModel()

        viewModel.setMnemonicLanguage(Language.Spanish)
        viewModel.setKind(MONERO)
        viewModel.setKind(WalletKind.Mnemonic(MnemonicKind.Mnemonic12))

        assertEquals(Language.Spanish, viewModel.selectedLanguage)
        assertEquals(Language.Spanish, viewModel.displayedLanguage)
        assertTrue(viewModel.shouldConfirmNonEnglishMnemonic())
    }

    @Test
    fun setMnemonicLanguage_moneroKind_ignoresLanguageChange() {
        val viewModel = createViewModel()

        viewModel.setKind(MONERO)
        viewModel.setMnemonicLanguage(Language.Spanish)

        assertEquals(Language.English, viewModel.selectedLanguage)
        assertEquals(Language.English, viewModel.displayedLanguage)
    }

    @Test
    fun createMnemonicAccount_bip39_preparesZcashSettingsBeforeActivatingWallets() =
        runTest(dispatcher) {
            every { wordsManager.generateWords(12, Language.English) } returns List(12) { "word" }
            val viewModel = createViewModel()

            viewModel.createMnemonicAccount()
            advanceUntilIdle()

            coVerifyOrder {
                predefinedBlockchainSettingsProvider.prepareNew(any(), BlockchainType.Zcash)
                walletActivator.activateWalletsSuspended(any(), any())
            }
        }

    @Test
    fun createMnemonicAccount_bip39_activatesAllDefaultTokens() = runTest(dispatcher) {
        every { wordsManager.generateWords(12, Language.English) } returns List(12) { "word" }
        val viewModel = createViewModel()

        viewModel.createMnemonicAccount()
        advanceUntilIdle()

        assertEquals(TokenQuery.defaultTokenQueries, activatedQueries())
    }

    @Test
    fun createMnemonicAccount_shamir20_savesSlip39FromFactory() = runTest(dispatcher) {
        val viewModel = createShamirViewModel()
        viewModel.enterPassphrase(PASSPHRASE)

        viewModel.createMnemonicAccount()
        advanceUntilIdle()

        coVerify(exactly = 1) { slip39AccountTypeFactory.createNew(Slip39SecretSize.Bits128, PASSPHRASE) }
        verify(exactly = 1) {
            accountFactory.account(any(), slip39Type, AccountOrigin.Created, backedUp = false, fileBackedUp = false)
        }
        verify(exactly = 1) { accountManager.save(any(), any()) }
        assertSame(slip39Type, viewModel.success)
    }

    @Test
    fun createMnemonicAccount_shamir_activatesDefaultTokensExceptZcash() = runTest(dispatcher) {
        val viewModel = createShamirViewModel()

        viewModel.createMnemonicAccount()
        advanceUntilIdle()

        assertEquals(TokenQuery.defaultTokenQueries - TokenQuery.ZcashUnified, activatedQueries())
    }

    @Test
    fun createMnemonicAccount_shamir_preparesMoneroButNotZcash() = runTest(dispatcher) {
        val viewModel = createShamirViewModel()

        viewModel.createMnemonicAccount()
        advanceUntilIdle()

        verify(exactly = 1) { predefinedBlockchainSettingsProvider.prepareNew(any(), BlockchainType.Monero) }
        verify(exactly = 0) { predefinedBlockchainSettingsProvider.prepareNew(any(), BlockchainType.Zcash) }
    }

    @Test
    fun createMnemonicAccount_monero_createsInsideNativeWalletReplacement() = runTest(dispatcher) {
        val created = AccountType.MnemonicMonero(List(25) { "word" }, "password", 5L, "wallet")
        var replacing = false
        val useCase = mockk<MoneroWalletUseCase> {
            coEvery { createNew() } coAnswers { created.takeIf { replacing } }
        }
        val manager = mockk<MoneroKitManager> {
            coEvery { replaceNativeWallet<AccountType>(any()) } coAnswers {
                replacing = true
                firstArg<suspend () -> AccountType?>().invoke()
            }
        }
        startKoin { modules(module { single { useCase }; single { manager } }) }
        try {
            val viewModel = createViewModel()
            viewModel.setKind(MONERO)

            viewModel.createMnemonicAccount()
            advanceUntilIdle()

            assertEquals(created, viewModel.success)
        } finally {
            stopKoin()
        }
    }

    @Test
    fun setKind_shamir_forcesEnglishAndKeepsPassphraseBlock() {
        val viewModel = createViewModel()

        viewModel.setMnemonicLanguage(Language.Spanish)
        viewModel.setKind(SHAMIR_20)

        assertTrue(viewModel.isShamir)
        assertFalse(viewModel.languageSelectionEnabled)
        assertEquals(Language.English, viewModel.displayedLanguage)
        assertFalse(viewModel.shouldConfirmNonEnglishMnemonic())
        assertTrue(viewModel.showPassphraseBlock)
    }

    @Test
    fun createMnemonicAccount_shamirFactoryThrows_reportsError() = runTest(dispatcher) {
        coEvery { slip39AccountTypeFactory.createNew(any(), any()) } throws IllegalStateException()
        val viewModel = createViewModel()
        viewModel.setKind(SHAMIR_20)

        viewModel.createMnemonicAccount()
        advanceUntilIdle()

        verify(exactly = 0) { accountManager.save(any(), any()) }
        assertNull(viewModel.success)
        assertEquals("translated", viewModel.error)
        assertFalse(viewModel.loading)
    }

    @Test
    fun onChangePassphrase_shamirDotlessI_setsError() {
        val viewModel = createViewModel()
        viewModel.setKind(SHAMIR_20)
        viewModel.setPassphraseEnabledState(true)

        viewModel.onChangePassphrase(DOTLESS_I)

        assertNotNull(viewModel.passphraseState)
    }

    @Test
    fun onChangePassphrase_bip39DotlessI_accepted() {
        val viewModel = createViewModel()
        viewModel.setPassphraseEnabledState(true)

        viewModel.onChangePassphrase(DOTLESS_I)

        assertNull(viewModel.passphraseState)
    }

    @Test
    fun createMnemonicAccount_bip39PassphraseThenShamir_nonAsciiRejectedNoAccount() = runTest(dispatcher) {
        val viewModel = createShamirViewModel()
        viewModel.setKind(WalletKind.Mnemonic(MnemonicKind.Mnemonic12))
        viewModel.enterPassphrase(DOTLESS_I)
        viewModel.setKind(SHAMIR_20)

        viewModel.createMnemonicAccount()
        advanceUntilIdle()

        assertNotNull(viewModel.passphraseState)
        coVerify(exactly = 0) { slip39AccountTypeFactory.createNew(any(), any()) }
        verify(exactly = 0) { accountManager.save(any(), any()) }
        assertNull(viewModel.success)
    }

    @Test
    fun createMnemonicAccount_shamirRejectedThenBackToBip39_createsAccount() = runTest(dispatcher) {
        every { wordsManager.generateWords(12, Language.English) } returns List(12) { "word" }
        val viewModel = createShamirViewModel()
        viewModel.setKind(WalletKind.Mnemonic(MnemonicKind.Mnemonic12))
        viewModel.enterPassphrase(DOTLESS_I)
        viewModel.setKind(SHAMIR_20)
        viewModel.createMnemonicAccount()
        advanceUntilIdle()

        viewModel.setKind(WalletKind.Mnemonic(MnemonicKind.Mnemonic12))
        viewModel.createMnemonicAccount()
        advanceUntilIdle()

        assertNull(viewModel.passphraseState)
        verify(exactly = 1) { accountManager.save(any(), any()) }
        assertNotNull(viewModel.success)
    }

    @Test
    fun createMnemonicAccount_validThenForbiddenTyped_noAccountWithStalePassphrase() = runTest(dispatcher) {
        val viewModel = createShamirViewModel()
        viewModel.enterPassphrase(PASSPHRASE)
        viewModel.onChangePassphrase(PASSPHRASE + DOTLESS_I)

        viewModel.createMnemonicAccount()
        advanceUntilIdle()

        assertNotNull(viewModel.passphraseState)
        coVerify(exactly = 0) { slip39AccountTypeFactory.createNew(any(), any()) }
    }

    @Test
    fun createMnemonicAccount_passphraseThenMoneroThenBack_createsWithoutHiddenPassphrase() = runTest(dispatcher) {
        every { wordsManager.generateWords(12, Language.English) } returns List(12) { "word" }
        val viewModel = createViewModel()
        viewModel.enterPassphrase(PASSPHRASE)
        viewModel.setKind(MONERO)
        viewModel.setKind(WalletKind.Mnemonic(MnemonicKind.Mnemonic12))

        viewModel.createMnemonicAccount()
        advanceUntilIdle()

        assertFalse(viewModel.passphraseEnabled)
        assertEquals("", assertIs<AccountType.Mnemonic>(viewModel.success).passphrase)
    }

    @Test
    fun advancedDraft_beginMutateAndCommit_updatesCommittedStateAndClearsDraft() {
        val viewModel = createViewModel()

        viewModel.onAdvancedAction(AdvancedDraftAction.Begin)
        viewModel.onAdvancedAction(AdvancedDraftAction.SetName("Entropy Wallet"))
        viewModel.onAdvancedAction(AdvancedDraftAction.SetKind(WalletKind.Mnemonic(MnemonicKind.Mnemonic24)))
        viewModel.onAdvancedAction(AdvancedDraftAction.SetLanguage(Language.Spanish))
        viewModel.onAdvancedAction(AdvancedDraftAction.SetPassphraseEnabled(true))
        viewModel.onAdvancedAction(AdvancedDraftAction.SetPassphrase(PASSPHRASE))
        viewModel.onAdvancedAction(AdvancedDraftAction.SetPassphraseConfirmation(PASSPHRASE))

        assertEquals("Wallet 1", viewModel.accountName)
        assertEquals(WalletKind.Mnemonic(MnemonicKind.Mnemonic12), viewModel.selectedKind)
        assertEquals(Language.English, viewModel.selectedLanguage)
        assertFalse(viewModel.passphraseEnabled)
        assertEquals(Mnemonic.EntropyStrength.Default, viewModel.entropyStrength)
        assertTrue(assertNotNull(viewModel.advancedDraft).canEnterHumanEntropy)

        assertTrue(viewModel.commitAdvancedDraft())
        assertNull(viewModel.advancedDraft)
        assertEquals("Entropy Wallet", viewModel.accountName)
        assertEquals(WalletKind.Mnemonic(MnemonicKind.Mnemonic24), viewModel.selectedKind)
        assertEquals(Language.Spanish, viewModel.selectedLanguage)
        assertTrue(viewModel.passphraseEnabled)
        assertEquals(Mnemonic.EntropyStrength.VeryHigh, viewModel.entropyStrength)

        viewModel.onAdvancedAction(AdvancedDraftAction.Begin)
        val reopened = assertNotNull(viewModel.advancedDraft)
        assertEquals(PASSPHRASE, reopened.passphrase)
        assertEquals(PASSPHRASE, reopened.passphraseConfirmation)
        assertTrue(reopened.isPassphraseValid)
    }

    @Test
    fun advancedDraft_passphraseTermsAcceptedThenDiscard_leavesCommittedUnchanged() {
        val viewModel = createViewModel()

        viewModel.onAdvancedAction(AdvancedDraftAction.Begin)
        viewModel.onAdvancedAction(AdvancedDraftAction.SetName("Unsaved"))
        viewModel.onAdvancedAction(AdvancedDraftAction.SetPassphraseEnabled(true))
        viewModel.onAdvancedAction(AdvancedDraftAction.SetPassphrase(PASSPHRASE))
        viewModel.onAdvancedAction(AdvancedDraftAction.SetPassphraseConfirmation(PASSPHRASE))
        viewModel.onAdvancedAction(AdvancedDraftAction.Discard)

        assertNull(viewModel.advancedDraft)
        assertEquals("Wallet 1", viewModel.accountName)
        assertFalse(viewModel.passphraseEnabled)
    }

    @Test
    fun advancedDraft_switchBip39ToShamir_updatesDraftAndValidatesPassphraseRules() {
        val viewModel = createViewModel()

        viewModel.onAdvancedAction(AdvancedDraftAction.Begin)
        viewModel.onAdvancedAction(AdvancedDraftAction.SetPassphraseEnabled(true))
        assertFalse(assertNotNull(viewModel.advancedDraft).isPassphraseValid)
        assertNotNull(assertNotNull(viewModel.advancedDraft).passphraseState)

        viewModel.onAdvancedAction(AdvancedDraftAction.SetPassphrase(DOTLESS_I))
        viewModel.onAdvancedAction(AdvancedDraftAction.SetPassphraseConfirmation("other"))
        assertNotNull(assertNotNull(viewModel.advancedDraft).passphraseConfirmState)
        assertFalse(viewModel.commitAdvancedDraft())

        viewModel.onAdvancedAction(AdvancedDraftAction.SetPassphraseConfirmation(DOTLESS_I))
        assertTrue(assertNotNull(viewModel.advancedDraft).isPassphraseValid)

        viewModel.onAdvancedAction(AdvancedDraftAction.SetKind(SHAMIR_20))
        val shamirDraft = assertNotNull(viewModel.advancedDraft)
        assertTrue(shamirDraft.isShamir)
        assertFalse(shamirDraft.isBip39)
        assertFalse(shamirDraft.canEnterHumanEntropy)
        assertFalse(shamirDraft.isPassphraseValid)
        assertNotNull(shamirDraft.passphraseState)
        assertFalse(viewModel.isShamir)

        viewModel.onAdvancedAction(AdvancedDraftAction.SetKind(MONERO))
        val moneroDraft = assertNotNull(viewModel.advancedDraft)
        assertFalse(moneroDraft.isBip39)
        assertFalse(moneroDraft.showPassphraseBlock)
        assertFalse(moneroDraft.canEnterHumanEntropy)
        assertTrue(moneroDraft.isPassphraseValid)
    }

    @Test
    fun createAccountFromEntropy_validEntropy_createsAccountPreparesSettingsAndZeroesBuffer() =
        runTest(dispatcher) {
            val expectedWords = List(12) { "palabra$it" }
            val capturedEntropy = ByteArray(16)
            every { wordsManager.generateWords(any<ByteArray>(), Language.Spanish) } answers {
                firstArg<ByteArray>().copyInto(capturedEntropy)
                expectedWords
            }
            val viewModel = createViewModel()
            viewModel.onAdvancedAction(AdvancedDraftAction.Begin)
            viewModel.onAdvancedAction(AdvancedDraftAction.SetLanguage(Language.Spanish))
            viewModel.onAdvancedAction(AdvancedDraftAction.SetPassphraseEnabled(true))
            viewModel.onAdvancedAction(AdvancedDraftAction.SetPassphrase(PASSPHRASE))
            viewModel.onAdvancedAction(AdvancedDraftAction.SetPassphraseConfirmation(PASSPHRASE))
            assertTrue(viewModel.commitAdvancedDraft())

            val entropy = ByteArray(16) { (it + 1).toByte() }
            val created = viewModel.createAccountFromEntropy(entropy)

            assertTrue(created)
            assertContentEquals(ByteArray(16) { (it + 1).toByte() }, capturedEntropy)
            assertTrue(entropy.all { it == 0.toByte() })
            val mnemonic = assertIs<AccountType.Mnemonic>(viewModel.success)
            assertEquals(expectedWords, mnemonic.words)
            assertEquals(PASSPHRASE, mnemonic.passphrase)
            coVerifyOrder {
                accountManager.save(any(), any())
                predefinedBlockchainSettingsProvider.prepareNew(any(), BlockchainType.Zcash)
                predefinedBlockchainSettingsProvider.prepareNew(any(), BlockchainType.Monero)
                walletActivator.activateWalletsSuspended(any(), TokenQuery.defaultTokenQueries)
                accountManager.setActiveAccountId("account-1")
            }

            val secondEntropy = ByteArray(16) { 0x5A }
            assertFalse(viewModel.createAccountFromEntropy(secondEntropy))
            assertTrue(secondEntropy.all { it == 0.toByte() })
        }

    @Test
    fun createAccountFromEntropy_persistenceThrows_resetsLoadingSetsErrorAndReturnsFalse() =
        runTest(dispatcher) {
            every { wordsManager.generateWords(any<ByteArray>(), Language.English) } returns List(12) { "word" }
            coEvery { walletActivator.activateWalletsSuspended(any(), any()) } throws IllegalStateException("db")
            val viewModel = createViewModel()
            val entropy = ByteArray(16) { 0x7F }

            val created = viewModel.createAccountFromEntropy(entropy)

            assertFalse(created)
            assertFalse(viewModel.loading)
            assertNull(viewModel.success)
            assertEquals("translated", viewModel.error)
            assertTrue(entropy.all { it == 0.toByte() })

            every { accountManager.save(any(), any()) } throws IllegalStateException("save")
            viewModel.onErrorShown()
            assertFalse(viewModel.createAccountFromEntropy(ByteArray(16) { 0x11 }))
            assertFalse(viewModel.loading)
            assertEquals("translated", viewModel.error)
        }

    @Test
    fun createAccountFromEntropy_activationThrowsThenRetry_rollsBackFirstAccountAndCreatesOne() =
        runTest(dispatcher) {
            every { wordsManager.generateWords(any<ByteArray>(), Language.English) } returns List(12) { "word" }
            coEvery { walletActivator.activateWalletsSuspended(any(), any()) } throws
                IllegalStateException("db") andThenJust Runs
            val viewModel = createViewModel()

            assertFalse(viewModel.createAccountFromEntropy(ByteArray(16) { 0x7F }))
            coVerify(exactly = 1) { accountManager.delete("account-1") }

            viewModel.onErrorShown()
            assertTrue(viewModel.createAccountFromEntropy(ByteArray(16) { 0x7F }))
            verify(exactly = 2) { accountManager.save(any(), false) }
            coVerify(exactly = 1) { accountManager.delete(any()) }
            verify(exactly = 0) { accountManager.setActiveAccountId("account-1") }
            verify(exactly = 1) { accountManager.setActiveAccountId("account-2") }
            assertNotNull(viewModel.success)
        }

    @Test
    fun onChangeAccountName_clearingCustomName_keepsEmptyInputAndFallsBackAccountName() {
        val viewModel = createViewModel()

        viewModel.onChangeAccountName("Savings")
        assertEquals("Savings", viewModel.accountNameInput)
        assertEquals("Savings", viewModel.accountName)

        viewModel.onChangeAccountName("")
        assertEquals("", viewModel.accountNameInput)
        assertEquals("Wallet 1", viewModel.accountName)
    }

    private fun createShamirViewModel(): CreateAdvancedAccountViewModel {
        coEvery { slip39AccountTypeFactory.createNew(Slip39SecretSize.Bits128, any()) } returns slip39Type
        return createViewModel().apply { setKind(SHAMIR_20) }
    }

    private fun CreateAdvancedAccountViewModel.enterPassphrase(passphrase: String) {
        setPassphraseEnabledState(true)
        onChangePassphrase(passphrase)
        onChangePassphraseConfirmation(passphrase)
    }

    private fun activatedQueries(): List<TokenQuery> {
        val queries = slot<List<TokenQuery>>()
        coVerify(exactly = 1) { walletActivator.activateWalletsSuspended(any(), capture(queries)) }
        return queries.captured
    }

    private fun createViewModel() = CreateAdvancedAccountViewModel(
        accountFactory = accountFactory,
        createAccountUseCase = CreateMnemonicAccountUseCase(
            accountFactory = accountFactory,
            wordsManager = wordsManager,
            accountManager = accountManager,
            predefinedBlockchainSettingsProvider = predefinedBlockchainSettingsProvider,
            restoreSettingsManager = restoreSettingsManager,
        ),
        accountManager = accountManager,
        walletActivator = walletActivator,
        passphraseValidator = passphraseValidator,
        localStorage = localStorage,
        slip39AccountTypeFactory = slip39AccountTypeFactory,
    )

    private fun account(type: AccountType): Account {
        val id = "account-${++createdAccounts}"
        return mockk {
            every { this@mockk.type } returns type
            every { this@mockk.id } returns id
        }
    }

    private companion object {
        const val PASSPHRASE = "TREZOR"
        const val DOTLESS_I = "\u0131"
        val MONERO = WalletKind.Mnemonic(MnemonicKind.Mnemonic25)
        val SHAMIR_20 = WalletKind.Shamir(Slip39SecretSize.Bits128)
    }
}

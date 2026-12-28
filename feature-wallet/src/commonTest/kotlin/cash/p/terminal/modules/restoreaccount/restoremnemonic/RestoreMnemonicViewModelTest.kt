package cash.p.terminal.modules.restoreaccount.restoremnemonic

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.verify
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.Account
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runCurrent
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.monero_restore_error
import cash.p.terminal.resources.invalid_height_format
import cash.p.terminal.resources.restore_error_ledger_phrase
import cash.p.terminal.resources.restore_error_standard_phrase
import cash.p.terminal.core.IAccountFactory
import cash.p.terminal.core.managers.SeedPhraseQrCrypto
import cash.p.terminal.core.managers.WalletActivator
import cash.p.terminal.core.utils.Bip39LanguageDetector
import cash.p.terminal.core.managers.MoneroKitManager
import cash.p.terminal.core.usecase.MoneroWalletUseCase
import cash.p.terminal.core.usecase.ValidateMoneroHeightUseCase
import cash.p.terminal.core.usecase.ValidateMoneroMnemonicUseCase
import io.horizontalsystems.core.Translator
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MnemonicScheme
import io.horizontalsystems.core.IThirdKeyboard
import io.horizontalsystems.hdwalletkit.Language
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RestoreMnemonicViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val validateMoneroMnemonicUseCase = mockk<ValidateMoneroMnemonicUseCase>()
    private val validateMoneroHeightUseCase = mockk<ValidateMoneroHeightUseCase>()
    private val moneroWalletUseCase = mockk<MoneroWalletUseCase>()
    private val moneroKitManager = mockk<MoneroKitManager>()
    private val accountManager = mockk<IAccountManager>()
    private val walletActivator = mockk<WalletActivator>()
    private val seedPhraseQrCrypto = mockk<SeedPhraseQrCrypto>()
    private val accountFactory = mockk<IAccountFactory>()
    private val thirdKeyboardStorage = mockk<IThirdKeyboard>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        startKoin { modules(module { single { moneroKitManager } }) }
        every { validateMoneroMnemonicUseCase(any(), false) } just Runs
        every { accountFactory.getNextAccountName() } returns "Wallet 1"
        every { thirdKeyboardStorage.isThirdPartyKeyboardAllowed } returns false
    }

    @After
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
    }

    @Test
    fun onToggleMoneroMnemonic_enabledThenDisabled_preservesBip39Language() =
        runTest(dispatcher) {
            val viewModel = createViewModel()

            viewModel.setMnemonicLanguage(Language.Spanish)
            advanceUntilIdle()
            assertEquals(Language.Spanish, viewModel.uiState.language)

            viewModel.onToggleMoneroMnemonic(true)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.isMoneroMnemonic)
            assertEquals(Language.English, viewModel.uiState.language)

            viewModel.onToggleMoneroMnemonic(false)
            advanceUntilIdle()
            assertFalse(viewModel.uiState.isMoneroMnemonic)
            assertEquals(Language.Spanish, viewModel.uiState.language)
        }

    @Test
    fun setMnemonicLanguage_moneroMode_ignoresLanguageChange() =
        runTest(dispatcher) {
            val viewModel = createViewModel()

            viewModel.onToggleMoneroMnemonic(true)
            viewModel.setMnemonicLanguage(Language.Japanese)
            advanceUntilIdle()

            assertEquals(Language.English, viewModel.uiState.language)

            viewModel.onToggleMoneroMnemonic(false)
            advanceUntilIdle()
            assertEquals(Language.English, viewModel.uiState.language)
        }

    @Test
    fun applyMnemonicPhrase_moneroWords_preservesBip39Language() =
        runTest(dispatcher) {
            val viewModel = createViewModel()

            viewModel.setMnemonicLanguage(Language.French)
            viewModel.applyMnemonicPhrase(
                words = List(25) { "word$it" },
                passphrase = "",
                moneroHeight = 123L,
                language = null,
                scheme = null
            )
            advanceUntilIdle()

            assertTrue(viewModel.uiState.isMoneroMnemonic)
            assertEquals(Language.English, viewModel.uiState.language)
            assertEquals("123", viewModel.uiState.height)

            viewModel.onToggleMoneroMnemonic(false)
            advanceUntilIdle()
            assertEquals(Language.French, viewModel.uiState.language)
        }

    // ==================== Language autodetect on user input (#6) ====================

    private val spanishSeed12 = List(11) { "ábaco" } + "abierto"
    private val japaneseSeed12 = List(11) { "あいこくしん" } + "あおぞら"
    private val simplifiedChineseSeed12 = List(11) { "的" } + "在"

    @Test
    fun onEnterMnemonicPhrase_pastesSpanishWords_autoSwitchesLanguage() =
        runTest(dispatcher) {
            val viewModel = createViewModel()

            val text = spanishSeed12.joinToString(" ")
            viewModel.onEnterMnemonicPhrase(text, text.length)
            advanceUntilIdle()

            assertEquals(
                Language.Spanish,
                viewModel.uiState.language,
                "Pasting full Spanish mnemonic must switch language"
            )
            assertTrue(
                viewModel.uiState.invalidWordRanges.isEmpty(),
                "All Spanish words must validate as a side-effect of the switch"
            )
        }

    @Test
    fun onEnterMnemonicPhrase_pastesJapaneseWords_autoSwitchesLanguage() =
        runTest(dispatcher) {
            val viewModel = createViewModel()

            val text = japaneseSeed12.joinToString(" ")
            viewModel.onEnterMnemonicPhrase(text, text.length)
            advanceUntilIdle()

            assertEquals(Language.Japanese, viewModel.uiState.language)
            assertTrue(viewModel.uiState.invalidWordRanges.isEmpty())
        }

    @Test
    fun onEnterMnemonicPhrase_pastesChineseWords_autoSwitchesLanguage() =
        runTest(dispatcher) {
            val viewModel = createViewModel()

            val text = simplifiedChineseSeed12.joinToString(" ")
            viewModel.onEnterMnemonicPhrase(text, text.length)
            advanceUntilIdle()

            assertEquals(Language.SimplifiedChinese, viewModel.uiState.language)
            assertTrue(viewModel.uiState.invalidWordRanges.isEmpty())
        }

    @Test
    fun onEnterMnemonicPhrase_pastesEnglishWords_keepsEnglishLanguage() =
        runTest(dispatcher) {
            val viewModel = createViewModel()

            val text = "abandon abandon abandon abandon abandon abandon " +
                    "abandon abandon abandon abandon abandon about"
            viewModel.onEnterMnemonicPhrase(text, text.length)
            advanceUntilIdle()

            assertEquals(Language.English, viewModel.uiState.language)
        }

    @Test
    fun onEnterMnemonicPhrase_singleWordOnly_doesNotChangeLanguage() =
        runTest(dispatcher) {
            // One word may be ambiguous across multiple wordlists — don't flip on partial input.
            val viewModel = createViewModel()
            viewModel.setMnemonicLanguage(Language.French)
            advanceUntilIdle()

            viewModel.onEnterMnemonicPhrase("ábaco", 5)
            advanceUntilIdle()

            assertEquals(
                Language.French,
                viewModel.uiState.language,
                "Single-word input must not auto-switch language"
            )
        }

    // ==================== Language hint from QR scan (#3) ====================

    @Test
    fun applyMnemonicPhrase_v2WithLanguage_setsBip39Language() =
        runTest(dispatcher) {
            val viewModel = createViewModel()

            viewModel.applyMnemonicPhrase(
                words = spanishSeed12,
                passphrase = "",
                moneroHeight = null,
                language = Language.Spanish,
                scheme = null
            )
            advanceUntilIdle()

            assertEquals(Language.Spanish, viewModel.uiState.language)
            assertTrue(viewModel.uiState.invalidWordRanges.isEmpty())
        }

    @Test
    fun applyMnemonicPhrase_languageHintOverridesAutodetect_setsHintLanguage() =
        runTest(dispatcher) {
            val viewModel = createViewModel()

            assertEquals(
                Language.SimplifiedChinese,
                Bip39LanguageDetector.detectExact(simplifiedChineseSeed12).firstOrNull()
            )

            viewModel.applyMnemonicPhrase(
                words = simplifiedChineseSeed12,
                passphrase = "",
                moneroHeight = null,
                language = Language.TraditionalChinese,
                scheme = null
            )
            advanceUntilIdle()

            assertEquals(Language.TraditionalChinese, viewModel.uiState.language)
            assertTrue(viewModel.uiState.invalidWordRanges.isEmpty())
        }

    @Test
    fun handleScannedQrData_decryptedHasLanguage_forwardsLanguageInResult() {
        val viewModel = createViewModel()

        every { seedPhraseQrCrypto.decrypt("seed:abc") } returns Result.success(
            SeedPhraseQrCrypto.DecryptedSeed(
                words = spanishSeed12,
                passphrase = "",
                height = null,
                language = Language.Spanish
            )
        )

        val result = viewModel.handleScannedQrData("seed:abc")
            as RestoreMnemonicModule.QrScanResult.Success

        assertEquals(
            Language.Spanish,
            result.language,
            "Consumer must forward decrypted.language; null breaks the JSON v2 hint contract"
        )
    }

    @Test
    fun handleScannedQrData_legacyDecryptedNullLanguage_returnsNullLanguage() {
        val viewModel = createViewModel()

        every { seedPhraseQrCrypto.decrypt("seed:legacy") } returns Result.success(
            SeedPhraseQrCrypto.DecryptedSeed(
                words = japaneseSeed12,
                passphrase = "",
                height = null,
                language = null
            )
        )

        val result = viewModel.handleScannedQrData("seed:legacy")
            as RestoreMnemonicModule.QrScanResult.Success

        assertEquals(null, result.language)
    }

    @Test
    fun applyMnemonicPhrase_legacyWithoutLanguage_fallsBackToAutodetect() =
        runTest(dispatcher) {
            // Legacy QR (no language field) must still produce correct UI by autodetecting
            // from the words themselves.
            val viewModel = createViewModel()

            viewModel.applyMnemonicPhrase(
                words = japaneseSeed12,
                passphrase = "",
                moneroHeight = null,
                language = null,
                scheme = null
            )
            advanceUntilIdle()

            assertEquals(Language.Japanese, viewModel.uiState.language)
            assertTrue(viewModel.uiState.invalidWordRanges.isEmpty())
        }

    // ==================== Restore height from picked date ====================

    @Test
    fun onDatePicked_validDate_updatesHeightState() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            val date = LocalDate.of(2020, 1, 1)
            every { validateMoneroHeightUseCase.getHeight(date) } returns 111_222L

            viewModel.onDatePicked(date)
            advanceUntilIdle()

            assertEquals("111222", viewModel.uiState.height)
            assertNull(viewModel.uiState.errorHeight)
        }

    @Test
    fun onDatePicked_useCaseReturnsInvalidHeight_setsErrorHeight() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            val date = LocalDate.of(2020, 1, 1)
            every { validateMoneroHeightUseCase.getHeight(date) } returns -1L

            viewModel.onDatePicked(date)
            advanceUntilIdle()

            assertEquals(
                Translator.getString(Res.string.invalid_height_format),
                viewModel.uiState.errorHeight
            )
        }

    @Test
    fun onEnterMnemonicPhrase_japaneseWordsJoinedWithIdeographicSpace_marksOnlyInvalidWordAtSourceRange() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            viewModel.setMnemonicLanguage(Language.Japanese)
            advanceUntilIdle()

            // ざぶとん is absent from the BIP39 list and carries a dakuten, so NFKD would
            // lengthen it — the range below only holds if the source text is tokenized.
            val invalidWord = "ざぶとん"
            val text = (List(11) { "あいこくしん" } + invalidWord).joinToString("　")

            viewModel.onEnterMnemonicPhrase(text, cursorPosition = 0)
            advanceUntilIdle()

            val start = text.length - invalidWord.length
            assertEquals(listOf(start..text.lastIndex), viewModel.uiState.invalidWordRanges)
        }

    // ==================== Ledger scheme and the QR-scheme check ====================

    @Test
    fun onProceed_ledgerTaggedWordsSubmittedAsStandard_refusesWithLedgerMessage() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            viewModel.applyQrPhrase(ledgerPhrase, MnemonicScheme.Ledger)

            viewModel.onProceed(MnemonicScheme.Standard)
            advanceUntilIdle()

            assertNull(viewModel.uiState.accountType)
            assertEquals(Translator.getString(Res.string.restore_error_ledger_phrase), viewModel.uiState.error)
        }

    @Test
    fun onProceed_ledgerTagThenSameWordsReappliedWithoutScheme_stillRefusesStandard() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            viewModel.applyQrPhrase(ledgerPhrase, MnemonicScheme.Ledger)
            viewModel.applyQrPhrase(ledgerPhrase, scheme = null)

            viewModel.onProceed(MnemonicScheme.Standard)
            advanceUntilIdle()

            assertNull(viewModel.uiState.accountType)
            assertEquals(Translator.getString(Res.string.restore_error_ledger_phrase), viewModel.uiState.error)
        }

    @Test
    fun onProceed_standardTaggedWordsSubmittedAsLedger_refusesWithStandardMessage() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            viewModel.applyQrPhrase(ledgerPhrase, MnemonicScheme.Standard)

            viewModel.onProceed(MnemonicScheme.Ledger)
            advanceUntilIdle()

            assertNull(viewModel.uiState.accountType)
            assertEquals(Translator.getString(Res.string.restore_error_standard_phrase), viewModel.uiState.error)
        }

    @Test
    fun onProceed_ledgerTaggedWordsSubmittedAsLedger_yieldsLedgerMnemonic() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            viewModel.applyQrPhrase(ledgerPhrase, MnemonicScheme.Ledger)

            viewModel.onProceed(MnemonicScheme.Ledger)
            advanceUntilIdle()

            assertEquals(AccountType.Mnemonic(ledgerPhrase, "", MnemonicScheme.Ledger), viewModel.uiState.accountType)
        }

    @Test
    fun onProceed_taggedWordsEditedAfterScan_skipsSchemeCheck() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            viewModel.applyQrPhrase(ledgerPhrase, MnemonicScheme.Ledger)
            val edited = englishPhrase.joinToString(" ")
            viewModel.onEnterMnemonicPhrase(edited, edited.length)

            viewModel.onProceed(MnemonicScheme.Standard)
            advanceUntilIdle()

            assertEquals(
                AccountType.Mnemonic(englishPhrase, "", MnemonicScheme.Standard),
                viewModel.uiState.accountType,
            )
        }

    @Test
    fun onProceed_plainWordsWithoutScheme_acceptsEitherScheme() =
        runTest(dispatcher) {
            MnemonicScheme.entries.forEach { scheme ->
                val viewModel = createViewModel()
                viewModel.applyQrPhrase(ledgerPhrase, scheme = null)

                viewModel.onProceed(scheme)
                advanceUntilIdle()

                assertEquals(AccountType.Mnemonic(ledgerPhrase, "", scheme), viewModel.uiState.accountType)
            }
        }

    @Test
    fun onProceed_ledgerWithStaleMoneroFlag_takesBip39Branch() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            viewModel.onToggleMoneroMnemonic(true)
            val text = ledgerPhrase.joinToString(" ")
            viewModel.onEnterMnemonicPhrase(text, text.length)

            viewModel.onProceed(MnemonicScheme.Ledger)
            advanceUntilIdle()

            assertEquals(AccountType.Mnemonic(ledgerPhrase, "", MnemonicScheme.Ledger), viewModel.uiState.accountType)
        }

    @Test
    fun onProceed_tappedAgainWhileMoneroWalletRestores_restoresOnce() = runTest(dispatcher) {
        val restored = AccountType.MnemonicMonero(moneroPhrase, "password", 5L, "wallet")
        val lock = CompletableDeferred<Unit>()
        val account = mockk<Account>()
        every { accountFactory.account(any(), restored, AccountOrigin.Restored, true, false) } returns account
        every { accountManager.save(account) } just Runs
        coEvery { walletActivator.activateWalletsSuspended(account, any<List<TokenQuery>>()) } just Runs
        val viewModel = moneroViewModel { lock.await(); restored }

        viewModel.onProceed(MnemonicScheme.Standard)
        runCurrent()
        assertTrue(viewModel.uiState.restoring)
        viewModel.onProceed(MnemonicScheme.Standard)
        lock.complete(Unit)
        advanceUntilIdle()

        assertEquals(restored, viewModel.uiState.accountType)
        assertNull(viewModel.uiState.error)
        assertFalse(viewModel.uiState.restoring)
        coVerify(exactly = 1) { moneroKitManager.replaceNativeWallet<AccountType.MnemonicMonero>(any()) }
        coVerify(exactly = 1) { moneroWalletUseCase.restore(moneroPhrase, 5L) }
        verify(exactly = 1) { accountManager.save(account) }
        coVerify(exactly = 1) { walletActivator.activateWalletsSuspended(account, any<List<TokenQuery>>()) }
    }

    @Test
    fun onProceed_moneroRestoreFails_showsErrorAndAllowsRetry() = runTest(dispatcher) {
        val viewModel = moneroViewModel { error("disk full") }

        viewModel.onProceed(MnemonicScheme.Standard)
        advanceUntilIdle()

        assertNull(viewModel.uiState.accountType)
        assertEquals(Translator.getString(Res.string.monero_restore_error), viewModel.uiState.error)
        assertFalse(viewModel.uiState.restoring)
    }

    private fun moneroViewModel(restore: suspend () -> AccountType.MnemonicMonero?): RestoreMnemonicViewModel {
        every { validateMoneroMnemonicUseCase(moneroPhrase, true) } just Runs
        every { validateMoneroHeightUseCase(any()) } returns 5L
        coEvery { moneroWalletUseCase.restore(moneroPhrase, 5L) } coAnswers { restore() }
        coEvery { moneroKitManager.replaceNativeWallet<AccountType.MnemonicMonero>(any()) } coAnswers {
            firstArg<suspend () -> AccountType.MnemonicMonero?>().invoke()
        }
        return createViewModel().apply {
            onToggleMoneroMnemonic(true)
            val text = moneroPhrase.joinToString(" ")
            onEnterMnemonicPhrase(text, text.length)
        }
    }

    @Test
    fun applyPrefill_reappliedAfterEdit_keepsEditedPhrase() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            val prefill = ledgerPhrase.joinToString(" ")
            viewModel.applyPrefillPhrase(ledgerPhrase, MnemonicScheme.Standard)
            val edited = englishPhrase.joinToString(" ")
            viewModel.onEnterMnemonicPhrase(edited, edited.length)

            viewModel.applyPrefillPhrase(ledgerPhrase, MnemonicScheme.Standard)
            viewModel.onProceed(MnemonicScheme.Standard)
            advanceUntilIdle()

            assertEquals(edited, viewModel.displayedPhrase(prefill))
            assertEquals(
                AccountType.Mnemonic(englishPhrase, "", MnemonicScheme.Standard),
                viewModel.uiState.accountType,
            )
        }

    @Test
    fun onProceed_standardPrefillThenLedgerScanThenPrefillReapplied_refusesStandard() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            viewModel.applyPrefillPhrase(ledgerPhrase, MnemonicScheme.Standard)
            viewModel.applyQrPhrase(ledgerPhrase, MnemonicScheme.Ledger)

            viewModel.applyPrefillPhrase(ledgerPhrase, MnemonicScheme.Standard)
            viewModel.onProceed(MnemonicScheme.Standard)
            advanceUntilIdle()

            assertNull(viewModel.uiState.accountType)
            assertEquals(Translator.getString(Res.string.restore_error_ledger_phrase), viewModel.uiState.error)
        }

    @Test
    fun onProceed_wordsTaggedOnAnotherPageOfFlow_refusesOtherScheme() =
        runTest(dispatcher) {
            val flowTag = QrSchemeTag()
            createViewModel(flowTag).applyQrPhrase(ledgerPhrase, MnemonicScheme.Standard)
            val advanced = createViewModel(flowTag)
            advanced.applyPrefillPhrase(ledgerPhrase, scheme = null)

            advanced.onProceed(MnemonicScheme.Ledger)
            advanceUntilIdle()

            assertNull(advanced.uiState.accountType)
            assertEquals(Translator.getString(Res.string.restore_error_standard_phrase), advanced.uiState.error)
        }

    @Test
    fun onProceed_ledgerScanThenAdvancedReopenedWithOlderStandardPrefill_refusesStandard() =
        runTest(dispatcher) {
            val flowTag = QrSchemeTag()
            createViewModel(flowTag).applyPrefillPhrase(ledgerPhrase, MnemonicScheme.Standard)
            createViewModel(flowTag).applyQrPhrase(ledgerPhrase, MnemonicScheme.Ledger)
            val reopened = createViewModel(flowTag)
            reopened.applyPrefillPhrase(ledgerPhrase, MnemonicScheme.Standard)

            reopened.onProceed(MnemonicScheme.Standard)
            advanceUntilIdle()

            assertNull(reopened.uiState.accountType)
            assertEquals(Translator.getString(Res.string.restore_error_ledger_phrase), reopened.uiState.error)
        }

    @Test
    fun onProceed_firstNavigationPrefillWithScheme_tagsTheFlow() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            viewModel.applyPrefillPhrase(ledgerPhrase, MnemonicScheme.Ledger)

            viewModel.onProceed(MnemonicScheme.Standard)
            advanceUntilIdle()

            assertNull(viewModel.uiState.accountType)
            assertEquals(Translator.getString(Res.string.restore_error_ledger_phrase), viewModel.uiState.error)
        }

    @Test
    fun onProceed_ledgerPhraseThenOtherPhraseScannedOnAnotherPage_stillRefusesStandard() =
        runTest(dispatcher) {
            val flowTag = QrSchemeTag()
            val basic = createViewModel(flowTag)
            basic.applyQrPhrase(ledgerPhrase, MnemonicScheme.Ledger)
            createViewModel(flowTag).applyQrPhrase(englishPhrase, MnemonicScheme.Standard)

            basic.onProceed(MnemonicScheme.Standard)
            advanceUntilIdle()

            assertNull(basic.uiState.accountType)
            assertEquals(Translator.getString(Res.string.restore_error_ledger_phrase), basic.uiState.error)
        }

    private fun RestoreMnemonicViewModel.applyPrefillPhrase(words: List<String>, scheme: MnemonicScheme?) =
        applyPrefill(words = words, passphrase = "", moneroHeight = null, language = null, scheme = scheme)

    private fun RestoreMnemonicViewModel.applyQrPhrase(words: List<String>, scheme: MnemonicScheme?) =
        applyMnemonicPhrase(words = words, passphrase = "", moneroHeight = null, language = null, scheme = scheme)

    private val ledgerPhrase = ("glory promote mansion idle axis finger extra february uncover one trip resource " +
            "lawn turtle enact monster seven myth punch hobby comfort wild raise skin").split(" ")
    private val moneroPhrase = List(25) { "abbey" }
    private val englishPhrase = ("abandon abandon abandon abandon abandon abandon " +
            "abandon abandon abandon abandon abandon about").split(" ")

    private fun createViewModel(qrSchemeTag: QrSchemeTag = QrSchemeTag()) = RestoreMnemonicViewModel(
        validateMoneroMnemonicUseCase = validateMoneroMnemonicUseCase,
        validateMoneroHeightUseCase = validateMoneroHeightUseCase,
        moneroWalletUseCase = moneroWalletUseCase,
        accountManager = accountManager,
        walletActivator = walletActivator,
        seedPhraseQrCrypto = seedPhraseQrCrypto,
        accountFactory = accountFactory,
        thirdKeyboardStorage = thirdKeyboardStorage,
        qrSchemeTag = qrSchemeTag
    )
}

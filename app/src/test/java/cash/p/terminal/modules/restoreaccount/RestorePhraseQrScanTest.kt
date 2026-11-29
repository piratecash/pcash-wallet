package cash.p.terminal.modules.restoreaccount

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.R
import cash.p.terminal.core.managers.SeedPhraseQrCrypto
import cash.p.terminal.core.managers.TimePasswordProvider
import cash.p.terminal.modules.main.PlainTestPage
import cash.p.terminal.modules.main.TestNav3Host
import cash.p.terminal.modules.main.ScreenTestPage
import cash.p.terminal.modules.restoreaccount.restoremenu.RestoreMenuModule.RestoreOption
import cash.p.terminal.modules.restoreaccount.restoremenu.RestoreMenuViewModel
import cash.p.terminal.modules.restoreaccount.restoremnemonic.RestoreMnemonicViewModel
import cash.p.terminal.modules.restoreaccount.restoremnemonic.RestorePhrase
import cash.p.terminal.modules.restoreaccount.restoremnemonicnonstandard.RestoreMnemonicNonStandardViewModel
import cash.p.terminal.modules.restoreaccount.restoremnemonicnonstandard.RestorePhraseNonStandard
import cash.p.terminal.modules.restoreaccount.restoreprivatekey.RestorePrivateKeyViewModel
import cash.p.terminal.navigation.AppPages
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.QrScannerResult
import cash.p.terminal.wallet.MnemonicScheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The rule's host is enough here: the lost scan was a write into a disposed composition's state, not a launch.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RestorePhraseQrScanTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val scanner = PlainTestPage()
    private val mnemonicInputs = mutableListOf<String>()
    private val qrCrypto = SeedPhraseQrCrypto(TimePasswordProvider())
    private var mnemonicViewModel: RestoreMnemonicViewModel? = null

    // Flow-scoped in production: they outlive the caller's composition.
    private val restoreMenuViewModel = RestoreMenuViewModel()
    private val restoreViewModel = RestoreViewModel()

    @Before
    fun setUp() {
        startKoin {
            modules(
                module {
                    single<AppPages> { mockk { every { qrScanner(any()) } returns scanner } }
                    viewModel { recordingMnemonicViewModel().also { mnemonicViewModel = it } }
                    viewModel { RestorePrivateKeyViewModel(mockk(relaxed = true)) }
                    viewModel {
                        RestoreMnemonicNonStandardViewModel(
                            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
                        )
                    }
                }
            )
        }
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun restorePhrase_scanResultAfterCallerCovered_showsScannedPhrase() {
        assertScannedPhraseShown(clearFirst = false) { navigation ->
            RestorePhrase(navigation, restoreMenuViewModel, restoreViewModel, {}, {}, {}, {})
        }
    }

    @Test
    fun restorePhrase_prefilledThenClearedAndScanned_viewModelKeepsScannedPhrase() {
        assertScannedPhraseShown(clearFirst = true) { navigation ->
            RestorePhrase(
                navigation, restoreMenuViewModel, restoreViewModel, {}, {}, {}, {},
                prefillWords = PREFILLED_PHRASE.split(" "),
            )
        }

        assertEquals(PHRASE, mnemonicInputs.last())
    }

    @Test
    fun restorePhraseNonStandard_scanResultAfterCallerCovered_showsScannedPhrase() {
        assertScannedPhraseShown(clearFirst = false) { navigation ->
            RestorePhraseNonStandard(navigation, restoreViewModel, {}, {})
        }
    }

    @Test
    fun restorePhraseAdvanced_prefilledPassphrase_showsPassphraseInField() {
        val caller = ScreenTestPage { navigation ->
            RestorePhrase(
                navigation, restoreMenuViewModel, restoreViewModel, {}, {}, {}, {},
                advanced = true,
                prefillWords = PHRASE.split(" "),
                prefillPassphrase = PASSPHRASE,
            )
        }
        composeRule.setContent {
            TestNav3Host(HSNavigation(NavBackStack<HSPage>(PlainTestPage(), caller)))
        }
        composeRule.waitForIdle()

        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)).assert(hasText(PASSPHRASE))
    }

    @Test
    fun restorePhrase_ledgerQrOnSimpleScreen_opensAdvancedWithLedgerPrefill() {
        var advancedOpened = false

        scanQr(ledgerQr()) { navigation ->
            RestorePhrase(
                navigation, restoreMenuViewModel, restoreViewModel, {}, {}, {}, {},
                openRestoreAdvanced = { advancedOpened = true },
            )
        }

        assertTrue(advancedOpened)
        assertEquals(RestoreOption.LedgerRecoveryPhrase, restoreMenuViewModel.restoreOption)
        assertEquals(PHRASE.split(" "), restoreViewModel.prefillWords)
        assertEquals(MnemonicScheme.Ledger, restoreViewModel.prefillScheme)
    }

    @Test
    fun restorePhraseAdvanced_ledgerQrWithStandardOption_switchesOptionToLedger() {
        scanQr(ledgerQr()) { navigation ->
            RestorePhrase(navigation, restoreMenuViewModel, restoreViewModel, {}, {}, {}, {}, advanced = true)
        }

        composeRule.onNodeWithText(PHRASE).assertExists()
        assertEquals(RestoreOption.LedgerRecoveryPhrase, restoreMenuViewModel.restoreOption)
    }

    @Test
    fun restorePhraseAdvanced_plainBip39QrWithLedgerOption_keepsLedgerOption() {
        restoreMenuViewModel.onRestoreOptionSelected(RestoreOption.LedgerRecoveryPhrase)

        scanQr(PHRASE) { navigation ->
            RestorePhrase(navigation, restoreMenuViewModel, restoreViewModel, {}, {}, {}, {}, advanced = true)
        }

        composeRule.onNodeWithText(PHRASE).assertExists()
        assertEquals(RestoreOption.LedgerRecoveryPhrase, restoreMenuViewModel.restoreOption)
    }

    @Test
    fun restoreAdvanced_standardPrefillThenLedgerScanAndMethodSwitch_refusesStandard() {
        restoreViewModel.setPrefillData(PHRASE.split(" "), "", null, null, MnemonicScheme.Standard)
        scanQr(ledgerQr(), clearFieldFirst = true) { navigation ->
            // Reads the shared prefill the way the advanced restore page does.
            AdvancedRestoreScreen(
                navigation, restoreMenuViewModel, restoreViewModel, {}, {}, {}, {},
                prefillWords = restoreViewModel.prefillWords,
                prefillPassphrase = restoreViewModel.prefillPassphrase,
                prefillMoneroHeight = restoreViewModel.prefillMoneroHeight,
                prefillMnemonicLanguage = restoreViewModel.prefillMnemonicLanguage,
                prefillScheme = restoreViewModel.prefillScheme,
            )
        }

        selectRestoreOption(RestoreOption.PrivateKey)
        selectRestoreOption(RestoreOption.RecoveryPhrase)
        // What Next does with the Recovery Phrase option selected.
        val viewModel = requireNotNull(mnemonicViewModel)
        composeRule.runOnUiThread { viewModel.onProceed(MnemonicScheme.Standard) }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(PHRASE).assertExists()
        assertNull(viewModel.uiState.accountType)
        assertNotNull(viewModel.uiState.error)
    }

    private fun selectRestoreOption(option: RestoreOption) {
        composeRule.runOnUiThread { restoreMenuViewModel.onRestoreOptionSelected(option) }
        composeRule.waitForIdle()
    }

    private fun scanQr(
        qrText: String,
        clearFieldFirst: Boolean = false,
        screen: @Composable (HSNavigation) -> Unit,
    ) {
        val navigation = HSNavigation(NavBackStack<HSPage>(PlainTestPage(), ScreenTestPage(screen)))
        composeRule.setContent {
            TestNav3Host(navigation)
        }
        // The scan button shows only while the phrase field is empty.
        if (clearFieldFirst) composeRule.onNode(hasSetTextAction() and hasText(PHRASE)).performTextClearance()
        clickScanQr()
        returnFromScanner(navigation, qrText)
    }

    private fun ledgerQr() =
        qrCrypto.encrypt(PHRASE.split(" "), passphrase = "", kind = SeedPhraseQrCrypto.KIND_LEDGER)

    private fun assertScannedPhraseShown(clearFirst: Boolean, screen: @Composable (HSNavigation) -> Unit) {
        val caller = ScreenTestPage(screen)
        val navigation = HSNavigation(NavBackStack<HSPage>(PlainTestPage(), caller))
        composeRule.setContent {
            TestNav3Host(navigation)
        }
        if (clearFirst) composeRule.onNode(hasSetTextAction() and hasText(PREFILLED_PHRASE)).performTextClearance()

        clickScanQr()
        assertFalse(caller.composed)
        returnFromScanner(navigation, PHRASE)

        composeRule.onNodeWithText(PHRASE).assertExists()
    }

    private fun returnFromScanner(navigation: HSNavigation, qrText: String) {
        assertSame(scanner, navigation.backStack.last())
        composeRule.runOnUiThread {
            navigation.setResult(scanner, QrScannerResult(qrText))
            navigation.navigateUp()
        }
        composeRule.waitForIdle()
    }

    private fun recordingMnemonicViewModel() = spyk(
        RestoreMnemonicViewModel(
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), qrCrypto, mockk(relaxed = true), mockk(relaxed = true),
            restoreViewModel.qrSchemeTag,
        )
    ) {
        every { onEnterMnemonicPhrase(any(), any()) } answers {
            mnemonicInputs += firstArg<String>()
            callOriginal()
        }
        every { applyMnemonicPhrase(any(), any(), any(), any(), any()) } answers {
            mnemonicInputs += firstArg<List<String>>().joinToString(" ")
            callOriginal()
        }
    }

    // The scan button has no label: it is the clickable laid out right before Paste.
    private fun clickScanQr() {
        val paste = hasText(composeRule.activity.getString(R.string.Send_Button_Paste))
        val clickables = composeRule.onAllNodes(hasClickAction())
        val pasteIndex = clickables.fetchSemanticsNodes().indexOfFirst { paste.matches(it) }
        // The advanced screen pushes the field below the test viewport.
        clickables[pasteIndex - 1].performScrollTo().performClick()
        // The scanner opens after the focus-clearing delay.
        composeRule.mainClock.advanceTimeBy(SCAN_OPEN_DELAY_MS)
        composeRule.waitForIdle()
    }

    private companion object {
        const val SCAN_OPEN_DELAY_MS = 200L
        const val PREFILLED_PHRASE = "zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo wrong"
        const val PASSPHRASE = "TREZOR"
        const val PHRASE = "abandon ability able about above absent absorb abstract absurd abuse access accident"
    }
}

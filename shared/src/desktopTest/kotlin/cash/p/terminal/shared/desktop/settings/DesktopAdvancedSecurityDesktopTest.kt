package cash.p.terminal.shared.desktop.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.IBackupManager
import cash.p.terminal.feature.logging.settings.LoginJournalSecrets
import cash.p.terminal.modules.contacts.DeleteContactsPinSettings
import cash.p.terminal.modules.settings.advancedsecurity.securereset.SecureResetTermsScreen
import cash.p.terminal.modules.settings.advancedsecurity.securereset.SecureResetTermsUiState
import cash.p.terminal.modules.settings.advancedsecurity.securereset.SecureResetTermsViewModel
import cash.p.terminal.modules.settings.advancedsecurity.terms.DeleteContactsTermsViewModel
import cash.p.terminal.modules.settings.security.autolock.AutoLockInterval
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.shared.TestWindowHost
import cash.p.terminal.shared.desktop.connectedWithoutTorModule
import cash.p.terminal.shared.desktop.journal.ConfirmJournalSecretPage
import cash.p.terminal.shared.desktop.journal.DesktopDeleteContactsPinSettings
import cash.p.terminal.shared.desktop.journal.DesktopDeleteContactsTermsPage
import cash.p.terminal.shared.desktop.journal.JournalFixture
import cash.p.terminal.shared.desktop.journal.JournalSecretCheckViewModel
import cash.p.terminal.shared.desktop.journal.JournalSecretKind
import cash.p.terminal.shared.desktop.journal.JournalSecretOutcome
import cash.p.terminal.shared.desktop.journal.JournalSecretPasswordViewModel
import cash.p.terminal.shared.desktop.journal.SetJournalSecretPage
import cash.p.terminal.shared.desktop.journal.journalScenario
import cash.p.terminal.shared.desktop.journal.password
import cash.p.terminal.shared.desktop.lock.BlankPage
import cash.p.terminal.shared.desktop.lock.ChangePasswordPage
import cash.p.terminal.shared.desktop.lock.ChangePasswordViewModel
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.shared.main.DesktopHudMessenger
import cash.p.terminal.shared.main.DesktopNavHost
import cash.p.terminal.shared.main.ScreenCaptureProtection
import cash.p.terminal.ui_compose.components.UrlOpener
import cash.p.terminal.ui_compose.entities.TermItem
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.PassphraseValidator
import cash.p.terminal.wallet.managers.TransactionDisplayLevel
import cash.p.terminal.wallet.managers.TransactionHiddenState
import io.horizontalsystems.core.ICurrentDateProvider
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.koin.core.context.loadKoinModules
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class DesktopAdvancedSecurityDesktopTest {

    private val systemLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() {
        Locale.setDefault(systemLocale)
    }

    @Test
    fun advancedSecurityContent_rendered_showsTheHiddenWalletRowAndBothSwitches() = runDesktopComposeUiTest {
        setContent {
            TestWindowHost {
                ComposeAppTheme {
                    DesktopAdvancedSecurityContent(DesktopAdvancedSecurityUiState(), {}, {}, {}, {})
                }
            }
        }

        onNodeWithText("Create Hidden Wallet").assertExists()
        onNodeWithText("Secure Reset").assertExists()
        onNodeWithText("Delete All Contacts").assertExists()
    }

    @Test
    fun securityContent_rendered_hasNoHiddenWalletRow() = runDesktopComposeUiTest {
        setContent {
            TestWindowHost {
                ComposeAppTheme {
                    DesktopSecurityContent(
                        uiState = DesktopSecurityUiState(
                            autoLockInterval = AutoLockInterval.AFTER_1_MIN,
                            balanceAutoHideEnabled = false,
                            transferPasswordEnabled = false,
                            transactionHidden = TransactionHiddenState(
                                transactionHidden = false,
                                transactionHideEnabled = false,
                                transactionDisplayLevel = TransactionDisplayLevel.NOTHING,
                                transactionAutoHidePinExists = false,
                            ),
                            passwordEmpty = false,
                        ),
                        duressState = DuressSectionUiState(available = true, set = false),
                        actions = DesktopSecurityActions(
                            {}, TransactionsHideActions({}, {}, {}, {}), {}, {}, {}, {}, {}, {},
                        ),
                        torSection = {},
                        onBack = {},
                    )
                }
            }
        }

        onNodeWithText("Lock now").assertExists()
        onAllNodesWithText("Create Hidden Wallet").assertCountEquals(0)
    }

    @Test
    fun secureResetTerms_notEverythingBackedUp_termCannotBeCheckedAndAgreeStaysDisabled() = runDesktopComposeUiTest {
        val viewModel = showSecureResetTerms(allBackedUp = false)

        onNodeWithText(TERM).performClick()
        waitForIdle()

        onNodeWithText("To use this feature, please backup all wallets.").assertExists()
        assertFalse(viewModel.uiState.terms.single().checked)
        onNodeWithText("I Agree").assertIsNotEnabled()
    }

    @Test
    fun secureResetTerms_everythingBackedUp_agreeEnabledOnlyOnceTheTermIsChecked() = runDesktopComposeUiTest {
        showSecureResetTerms(allBackedUp = true)
        onNodeWithText("I Agree").assertIsNotEnabled()

        onNodeWithText(TERM).performClick()
        waitForIdle()

        onNodeWithText("I Agree").assertIsEnabled()
    }

    @Test
    fun secureResetTerms_allCheckedButNotBackedUp_agreeStaysDisabled() = runDesktopComposeUiTest {
        setContent {
            TestWindowHost {
                ComposeAppTheme {
                    SecureResetTermsScreen(
                        uiState = SecureResetTermsUiState(
                            terms = listOf(TermItem(id = 0, title = TERM, checked = true)),
                            agreeEnabled = true,
                            allBackedUp = false,
                        ),
                        onCheckboxToggle = {},
                        onAgreeClick = {},
                        onNavigateBack = {},
                    )
                }
            }
        }

        onNodeWithText("I Agree").assertIsNotEnabled()
    }

    private fun ComposeUiTest.showSecureResetTerms(allBackedUp: Boolean): SecureResetTermsViewModel {
        val backupManager = mockk<IBackupManager> { every { this@mockk.allBackedUp } returns allBackedUp }
        val viewModel = SecureResetTermsViewModel(arrayOf(TERM), backupManager)
        setContent {
            TestWindowHost {
                ComposeAppTheme {
                    SecureResetTermsScreen(
                        uiState = viewModel.uiState,
                        onCheckboxToggle = viewModel::toggleCheckbox,
                        onAgreeClick = {},
                        onNavigateBack = {},
                    )
                }
            }
        }
        return viewModel
    }

    private companion object {
        const val TERM = "Risk"
    }
}

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class DesktopDeleteContactsSettingsDesktopTest {

    private val systemLocale: Locale = Locale.getDefault()
    private val navigation = HSNavigation(NavBackStack<HSPage>(BlankPage()))
    private val changeEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var secretSet = false
    private val passwordEmpty = MutableStateFlow(false)
    private val vault = mockk<DesktopVault>(relaxed = true) {
        every { passwordEmpty } returns this@DesktopDeleteContactsSettingsDesktopTest.passwordEmpty
    }
    private val mockedSecrets = mockk<LoginJournalSecrets> {
        every { changes } returns changeEvents
        every { isDeleteContactsSecretSet() } answers { secretSet }
    }

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
        Locale.setDefault(systemLocale)
    }

    @Test
    fun section_secretNotSet_offersToSetItOnly() = runDesktopComposeUiTest {
        startMockedGraph()
        showSection(DesktopDeleteContactsPinSettings(mockedSecrets))

        onNodeWithText(SET).assertExists()
        onAllNodesWithText(EDIT).assertCountEquals(0)
        onAllNodesWithText(DISABLE).assertCountEquals(0)
    }

    @Test
    fun section_secretSetElsewhere_offersToEditAndDisableIt() = runDesktopComposeUiTest {
        startMockedGraph()
        showSection(DesktopDeleteContactsPinSettings(mockedSecrets))

        secretSet = true
        changeEvents.tryEmit(Unit)
        waitForIdle()

        onNodeWithText(EDIT).assertExists()
        onNodeWithText(DISABLE).assertExists()
        onAllNodesWithText(SET).assertCountEquals(0)
    }

    @Test
    fun enable_passwordlessVault_asksForAPasswordOnlyWhenTheTermsAreAgreed() = runDesktopComposeUiTest {
        passwordEmpty.value = true
        startMockedGraph()
        showSection(DesktopDeleteContactsPinSettings(mockedSecrets))

        onNodeWithText(SET).performClick()
        waitForIdle()
        assertIs<DesktopDeleteContactsTermsPage>(navigation.lastOrNull())
        // The terms window is capped by the scene height: its checklist scrolls.
        onAllNodesWithText("I understand", substring = true).apply {
            get(0).performScrollTo().performClick()
            get(1).performScrollTo().performClick()
        }
        onNodeWithText("I Agree").performClick()
        waitForIdle()

        assertIs<ChangePasswordPage>(navigation.lastOrNull())
    }

    @Test
    fun enable_passwordlessVault_leavingTheTermsPageLeavesTheVaultPasswordless() = runDesktopComposeUiTest {
        passwordEmpty.value = true
        startMockedGraph()
        showSection(DesktopDeleteContactsPinSettings(mockedSecrets))

        onNodeWithText(SET).performClick()
        waitForIdle()
        assertIs<DesktopDeleteContactsTermsPage>(navigation.lastOrNull())
        runOnIdle { navigation.navigateUp() }
        waitForIdle()

        assertTrue(passwordEmpty.value)
        assertTrue(navigation.backStack.none { it is ChangePasswordPage })
        coVerify(exactly = 0) { vault.changePassword(any(), any()) }
    }

    @Test
    fun edit_oldPasswordConfirmedAndNewOneSet_returnsToContactsSettingsAndTheNewPasswordDisablesIt() =
        journalScenario { fixture ->
            fixture.levels.create()
            val secrets = fixture.parts.secrets
            assertEquals(JournalSecretOutcome.SUCCESS, secrets.setDeleteContactsPassword(password(OLD)))
            loadKoinModules(listOf(connectedWithoutTorModule, realSecretsModule(fixture)))

            runDesktopComposeUiTest {
                showSection(DesktopDeleteContactsPinSettings(secrets))
                onNodeWithText(EDIT).performClick()
                assertIs<ConfirmJournalSecretPage>(navigation.lastOrNull())
                onNode(hasSetTextAction()).performTextInput(OLD)
                onNodeWithText("Confirm").performClick()
                waitUntil(timeoutMillis = WAIT_MS) { navigation.lastOrNull() is SetJournalSecretPage }
                onAllNodes(hasSetTextAction()).apply {
                    get(0).performTextInput(NEW)
                    get(1).performTextInput(NEW)
                }
                onNodeWithText("Create").performClick()
                waitUntil(timeoutMillis = WAIT_MS) { navigation.lastOrNull() is SectionHostPage }
            }

            assertEquals(JournalSecretOutcome.WRONG_PASSWORD, secrets.verifyDeleteContactsPassword(password(OLD)))
            assertEquals(JournalSecretOutcome.SUCCESS, secrets.disableDeleteContactsPassword(password(NEW)))
            assertEquals(false, secrets.isDeleteContactsSecretSet())
        }

    private fun ComposeUiTest.showSection(settings: DeleteContactsPinSettings) {
        val host = SectionHostPage(settings)
        navigation.slideFromRight(host)
        setContent {
            TestWindowHost {
                ComposeAppTheme {
                    DesktopNavHost(
                        navigation,
                        remember { DesktopHudMessenger() },
                        NoUrlOpener,
                        remember { ScreenCaptureProtection() },
                    )
                }
            }
        }
        waitForIdle()
    }

    private fun startMockedGraph() {
        startKoin {
            modules(
                connectedWithoutTorModule,
                module {
                    single { vault }
                    single<CheckPremiumUseCase> {
                        mockk { every { getPremiumType() } returns PremiumType.PIRATE }
                    }
                    single<ICurrentDateProvider> { mockk(relaxed = true) }
                    viewModel { (titles: Array<String>) -> DeleteContactsTermsViewModel(titles) }
                    viewModel { ChangePasswordViewModel(get(), PassphraseValidator(), get()) }
                }
            )
        }
    }

    private fun realSecretsModule(fixture: JournalFixture) = module {
        single<DesktopVault> { fixture.vault }
        single<ICurrentDateProvider> { fixture.dateProvider }
        single { fixture.parts.secrets }
        viewModel { (kind: JournalSecretKind) -> JournalSecretCheckViewModel(kind, get(), get(), get()) }
        viewModel { (kind: JournalSecretKind) -> JournalSecretPasswordViewModel(kind, get(), PassphraseValidator()) }
    }

    private class SectionHostPage(private val settings: DeleteContactsPinSettings) : HSPage() {
        @Composable
        override fun GetContent(navigation: HSNavigation) = settings.Section(navigation)
    }

    private object NoUrlOpener : UrlOpener {
        override fun open(url: String) = Unit
    }

    private companion object {
        const val SET = "Enable Passcode"
        const val EDIT = "Edit Passcode"
        const val DISABLE = "Disable Passcode"
        const val OLD = "Delete-old-pw1"
        const val NEW = "Delete-new-pw2"
        const val WAIT_MS = 15_000L
    }
}

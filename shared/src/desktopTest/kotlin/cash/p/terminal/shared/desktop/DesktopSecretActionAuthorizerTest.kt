package cash.p.terminal.shared.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.managers.TransactionHiddenManager
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.shared.TestMainWindow
import cash.p.terminal.shared.TestWindowHost
import cash.p.terminal.shared.desktop.lock.BlankPage
import cash.p.terminal.shared.desktop.lock.ConfirmPasswordPage
import cash.p.terminal.shared.desktop.lock.ConfirmPasswordViewModel
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.shared.desktop.vault.UnlockOutcome
import cash.p.terminal.shared.main.DesktopHudMessenger
import cash.p.terminal.shared.main.DesktopNavHost
import cash.p.terminal.ui_compose.components.UrlOpener
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.ICurrentDateProvider
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import cash.p.terminal.wallet.managers.TransactionDisplayLevel
import cash.p.terminal.wallet.managers.TransactionHiddenState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import java.util.Date
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import cash.p.terminal.shared.main.ScreenCaptureProtection
import cash.p.terminal.shared.desktop.lock.ChangePasswordPage
import cash.p.terminal.shared.desktop.lock.ChangePasswordViewModel
import cash.p.terminal.shared.desktop.lock.rememberEnsurePasswordSet
import cash.p.terminal.wallet.PassphraseValidator
import cash.p.terminal.shared.desktop.vault.ChangePasswordOutcome

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class DesktopSecretActionAuthorizerTest {

    private val navigation = HSNavigation(NavBackStack<HSPage>(BlankPage()))
    private val arguments = mutableListOf<String>()
    private var transferPasswordEnabled = false
    private val passwordEmpty = MutableStateFlow(false)
    private val authorizer = DesktopSecretActionAuthorizer(
        mockk<TransactionSettingsStorage> { every { transferPasscodeEnabled } answers { transferPasswordEnabled } },
        mockk<DesktopVault> { every { passwordEmpty } returns this@DesktopSecretActionAuthorizerTest.passwordEmpty },
    )
    private val systemLocale: Locale = Locale.getDefault()
    private val mainDispatcher = UnconfinedTestDispatcher()

    @AfterTest
    fun tearDown() {
        stopKoin()
        // A closed window's dismiss grace is a delay on Main: run it out, or the open modal leaks into later tests.
        mainDispatcher.scheduler.advanceUntilIdle()
        Dispatchers.resetMain()
        Locale.setDefault(systemLocale)
    }

    @Test
    fun rememberAuthorization_passwordAcceptedOnThePage_runsTheActionAndClosesIt() = runDesktopComposeUiTest {
        val check = submitPasswordOnThePage()

        check.complete(UnlockOutcome.Success)
        waitForIdle()

        assertEquals(listOf(ARGUMENT), arguments)
        assertIs<AuthorizationCallerPage>(navigation.lastOrNull())
    }

    @Test
    fun rememberAuthorization_cancelledWhileThePasswordIsChecked_doesNotRunTheAction() = runDesktopComposeUiTest {
        val check = submitPasswordOnThePage()

        runOnIdle { navigation.navigateUp() }
        check.complete(UnlockOutcome.Success)
        waitForIdle()

        assertEquals(emptyList(), arguments)
    }

    @Test
    fun rememberAuthorization_passwordConfirmed_runsTheActionOnceWithItsArgument() = runDesktopComposeUiTest {
        val page = rememberAuthorizationAndLaunch()

        runOnIdle {
            navigation.setResult(page, ConfirmPasswordPage.Result(success = true))
            navigation.navigateUp()
        }
        waitForIdle()

        assertEquals(listOf(ARGUMENT), arguments)
    }

    @Test
    fun rememberAuthorization_confirmationCancelled_doesNotRunTheAction() = runDesktopComposeUiTest {
        rememberAuthorizationAndLaunch()

        runOnIdle { navigation.navigateUp() }
        waitForIdle()

        assertEquals(emptyList(), arguments)
    }

    /** Hosts a caller that remembers the authorization and launches it with [ARGUMENT]. */
    private fun ComposeUiTest.rememberAuthorizationAndLaunch(kind: Kind = Kind.SECRET): ConfirmPasswordPage {
        launchAuthorization(kind)
        assertEquals(emptyList(), arguments)
        return assertIs<ConfirmPasswordPage>(navigation.lastOrNull())
    }

    private fun ComposeUiTest.launchAuthorization(
        kind: Kind,
        window: TestMainWindow? = null,
        check: CompletableDeferred<UnlockOutcome> = CompletableDeferred(),
    ) {
        startConfirmPasswordGraph(check)
        val caller = AuthorizationCallerPage(kind)
        navigation.slideFromRight(caller)
        setContent {
            TestWindowHost {
                ComposeAppTheme {
                    val host = @Composable {
                        DesktopNavHost(
                            navigation,
                            remember { DesktopHudMessenger() },
                            NoUrlOpener,
                            remember { ScreenCaptureProtection() },
                        )
                    }
                    if (window == null) host() else window.Provide(host)
                }
            }
        }
        runOnIdle { caller.authorize(ARGUMENT) }
        waitForIdle()
    }

    @Test
    fun passwordWindow_esc_closesWithoutRunningTheAction() = runDesktopComposeUiTest {
        val window = TestMainWindow()
        launchAuthorization(Kind.SECRET, window)
        onNodeWithText(CANCEL).assertExists()

        runOnIdle { window.esc.back() }
        waitForIdle()

        assertIs<AuthorizationCallerPage>(navigation.lastOrNull())
        assertEquals(emptyList(), arguments)
    }

    private enum class Kind { SECRET, TRANSFER, HIDDEN_TRANSACTIONS, ENSURE_PASSWORD }

    private inner class AuthorizationCallerPage(private val kind: Kind = Kind.SECRET) : HSPage() {
        lateinit var authorize: (String) -> Unit

        @Composable
        override fun GetContent(navigation: HSNavigation) {
            val record: (String) -> Unit = { arguments += it }
            val authorization = when (kind) {
                Kind.SECRET -> authorizer.rememberAuthorization(navigation, record)
                Kind.TRANSFER -> authorizer.rememberTransferAuthorization(navigation, record)
                Kind.HIDDEN_TRANSACTIONS -> authorizer.rememberHiddenTransactionsAuthorization(navigation) {
                    record(ARGUMENT)
                }.let { show -> { _: String -> show() } }
                Kind.ENSURE_PASSWORD -> navigation.rememberEnsurePasswordSet({ record(ARGUMENT) })
                    .let { run -> { _: String -> run() } }
            }
            SideEffect { authorize = authorization }
        }
    }

    private object NoUrlOpener : UrlOpener {
        override fun open(url: String) = Unit
    }

    @Test
    fun rememberTransferAuthorization_passwordNotRequired_runsTheActionWithoutThePasswordPage() =
        runDesktopComposeUiTest {
            launchAuthorization(Kind.TRANSFER)

            assertEquals(listOf(ARGUMENT), arguments)
            assertIs<AuthorizationCallerPage>(navigation.lastOrNull())
        }

    @Test
    fun rememberTransferAuthorization_passwordRequiredAndConfirmed_runsTheActionOnce() = runDesktopComposeUiTest {
        transferPasswordEnabled = true
        val page = rememberAuthorizationAndLaunch(Kind.TRANSFER)

        runOnIdle {
            navigation.setResult(page, ConfirmPasswordPage.Result(success = true))
            navigation.navigateUp()
        }
        waitForIdle()

        assertEquals(listOf(ARGUMENT), arguments)
    }

    @Test
    fun rememberTransferAuthorization_passwordRequiredAndCancelled_doesNotRunTheAction() = runDesktopComposeUiTest {
        transferPasswordEnabled = true
        rememberAuthorizationAndLaunch(Kind.TRANSFER)

        runOnIdle { navigation.navigateUp() }
        waitForIdle()

        assertEquals(emptyList(), arguments)
    }

    @Test
    fun rememberHiddenTransactionsAuthorization_launched_asksTheTransactionsHidePasswordAndRunsOnConfirm() =
        runDesktopComposeUiTest {
            val page = rememberAuthorizationAndLaunch(Kind.HIDDEN_TRANSACTIONS)
            onNodeWithText(TRANSACTIONS_HIDE_PROMPT).assertExists()

            runOnIdle {
                navigation.setResult(page, ConfirmPasswordPage.Result(success = true))
                navigation.navigateUp()
            }
            waitForIdle()

            assertEquals(listOf(ARGUMENT), arguments)
        }

    @Test
    fun rememberAuthorization_passwordEmpty_runsTheActionWithoutThePasswordPage() = runDesktopComposeUiTest {
        passwordEmpty.value = true
        launchAuthorization(Kind.SECRET)

        assertEquals(listOf(ARGUMENT), arguments)
        assertIs<AuthorizationCallerPage>(navigation.lastOrNull())
    }

    @Test
    fun rememberEnsurePasswordSet_passwordSet_runsTheActionAtOnce() = runDesktopComposeUiTest {
        launchAuthorization(Kind.ENSURE_PASSWORD)

        assertEquals(listOf(ARGUMENT), arguments)
        assertIs<AuthorizationCallerPage>(navigation.lastOrNull())
    }

    @Test
    fun rememberEnsurePasswordSet_passwordEmptyThenSet_runsTheActionOnce() = runDesktopComposeUiTest {
        passwordEmpty.value = true
        launchAuthorization(Kind.ENSURE_PASSWORD)
        assertIs<ChangePasswordPage>(navigation.lastOrNull())
        onNodeWithText(SET_PASSWORD_REQUIRED).assertExists()

        onAllNodes(hasSetTextAction()).apply {
            get(0).performTextInput(PASSWORD)
            get(1).performTextInput(PASSWORD)
        }
        onNodeWithText(SAVE).performClick()
        waitForIdle()

        assertEquals(listOf(ARGUMENT), arguments)
        assertIs<AuthorizationCallerPage>(navigation.lastOrNull())
    }

    @Test
    fun rememberEnsurePasswordSet_settingCancelled_doesNotRunTheAction() = runDesktopComposeUiTest {
        passwordEmpty.value = true
        launchAuthorization(Kind.ENSURE_PASSWORD)
        assertIs<ChangePasswordPage>(navigation.lastOrNull())

        runOnIdle { navigation.navigateUp() }
        waitForIdle()

        assertEquals(emptyList(), arguments)
    }

    /** Leaves the check pending until the returned deferred completes. */
    private fun ComposeUiTest.submitPasswordOnThePage(): CompletableDeferred<UnlockOutcome> {
        val check = CompletableDeferred<UnlockOutcome>()
        startConfirmPasswordGraph(check)
        val caller = AuthorizationCallerPage()
        navigation.slideFromRight(caller)
        var page by mutableStateOf<HSPage?>(null)
        // The page stays composed after its pop, as it does while animating out.
        setContent {
            TestWindowHost {
                ComposeAppTheme {
                    caller.Content(navigation)
                    page?.Content(navigation)
                }
            }
        }
        runOnIdle {
            caller.authorize(ARGUMENT)
            page = assertIs<ConfirmPasswordPage>(navigation.lastOrNull())
        }
        onNode(hasSetTextAction()).performTextInput(PASSWORD)
        onNodeWithText(CONFIRM).performClick()
        waitForIdle()
        return check
    }

    private fun startConfirmPasswordGraph(check: CompletableDeferred<UnlockOutcome>) {
        Locale.setDefault(Locale.ENGLISH)
        // The check resumes inside complete(), so waitForIdle() covers everything it triggers.
        Dispatchers.setMain(mainDispatcher)
        val vault = mockk<DesktopVault> {
            coEvery { lockedOutUntil() } returns null
            coEvery { verifyPassword(any()) } coAnswers { check.await() }
            every { passwordEmpty } returns this@DesktopSecretActionAuthorizerTest.passwordEmpty
            coEvery { changePassword(any(), any()) } returns ChangePasswordOutcome.SUCCESS
        }
        startKoin {
            modules(
                connectedWithoutTorModule,
                module {
                    single { vault }
                    single<TransactionHiddenManager> {
                        mockk(relaxed = true) {
                            every { transactionHiddenFlow } returns MutableStateFlow(
                                TransactionHiddenState(
                                    transactionHidden = false,
                                    transactionHideEnabled = false,
                                    transactionDisplayLevel = TransactionDisplayLevel.NOTHING,
                                    transactionAutoHidePinExists = false,
                                )
                            )
                        }
                    }
                    single<ICurrentDateProvider> {
                        object : ICurrentDateProvider {
                            override val currentDate: Date get() = Date()
                        }
                    }
                    viewModel { (check: ConfirmPasswordPage.Check) ->
                        ConfirmPasswordViewModel(check, get(), get(), get())
                    }
                    viewModel { ChangePasswordViewModel(get(), PassphraseValidator(), get()) }
                }
            )
        }
    }

    private companion object {
        const val PASSWORD = "Correct-horse1"
        const val CONFIRM = "Confirm"
        const val CANCEL = "Cancel"
        const val ARGUMENT = "argument"
        const val SAVE = "Save"
        const val SET_PASSWORD_REQUIRED = "Set an app password to use this feature."
        const val TRANSACTIONS_HIDE_PROMPT = "Enter the password for “Transaction Auto Hide”"
    }
}

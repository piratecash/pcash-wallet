package cash.p.terminal.shared.desktop.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavBackStack
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import cash.p.terminal.core.WalletOnboardingStorage
import cash.p.terminal.core.rememberTermsAcceptedAction
import cash.p.terminal.ledger.domain.LedgerUserOperations
import cash.p.terminal.ledger.ui.messageRes
import cash.p.terminal.ledgerkit.LedgerSession
import cash.p.terminal.modules.intro.IntroScreen
import cash.p.terminal.modules.tonconnect.TonConnectRequestEffects
import cash.p.terminal.navigation.AppPages
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.shared.PcashApp
import cash.p.terminal.shared.desktop.DesktopAppExit
import cash.p.terminal.resources.Hud_Text_Created
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ledger_confirm_opening_app
import cash.p.terminal.resources.ledger_monero_confirm_view_key
import cash.p.terminal.resources.ledger_sync_paused_open_app
import cash.p.terminal.shared.desktop.DesktopAppRestarter
import cash.p.terminal.shared.desktop.DesktopHiddenWalletEntry
import cash.p.terminal.shared.desktop.DesktopWipeCoordinator
import cash.p.terminal.shared.desktop.WalletConnectRequestEffects
import cash.p.terminal.shared.desktop.WipeProgress
import cash.p.terminal.shared.desktop.rememberDesktopDarkTheme
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.shared.main.ProvideDesktopBackNavigation
import cash.p.terminal.shared.main.ScreenCaptureProtectedEffect
import cash.p.terminal.shared.main.ScreenCaptureProtection
import cash.p.terminal.shared.desktop.vault.DesktopStorageSession
import cash.p.terminal.shared.desktop.vault.DesktopVaultState
import cash.p.terminal.shared.desktop.vault.UnlockOutcome
import cash.p.terminal.shared.main.DesktopBackNavigation
import cash.p.terminal.shared.main.DesktopHudMessenger
import cash.p.terminal.shared.main.DesktopMainPage
import cash.p.terminal.shared.main.HudMessage
import cash.p.terminal.strings.helpers.LocaleType
import cash.p.terminal.ui_compose.components.AppSnackbarVariant
import cash.p.terminal.ui_compose.components.HSCircularProgressIndicator
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.managers.UserManager
import io.horizontalsystems.core.DesktopLanguageManager
import io.horizontalsystems.core.Translator
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/**
 * The window content: the password gate or, once unlocked, the app itself — never both, so no part
 * of the app can be reached while the lock is up. Its back stack, ViewModels and saved state live
 * above the two, so unlocking returns to the screen the user left, within one storage session.
 */
@Composable
fun DesktopRoot(
    wipeFailed: Boolean,
    modifier: Modifier = Modifier,
    menu: @Composable (DesktopVaultState, HSNavigation) -> Unit = { _, _ -> },
) {
    val vault = koinInject<DesktopVault>()
    val languageManager = koinInject<DesktopLanguageManager>()
    val vaultState by vault.state.collectAsStateWithLifecycle()
    val localeTag by languageManager.localeTag.collectAsStateWithLifecycle()
    val appGeneration by koinInject<DesktopAppRestarter>().generation.collectAsStateWithLifecycle()
    val wipeProgress by koinInject<DesktopWipeCoordinator>().progress.collectAsStateWithLifecycle()
    val appExit = koinInject<DesktopAppExit>()
    val hiddenWalletEntry = koinInject<DesktopHiddenWalletEntry>()
    val enteringHiddenWallet by hiddenWalletEntry.running.collectAsStateWithLifecycle(initialValue = false)

    DesktopRootContent(
        vaultState = vaultState,
        localeTag = localeTag,
        appGeneration = appGeneration,
        levelChanges = koinInject<UserManager>().userLevelChangedFlow,
        rootPage = { DesktopMainPage() },
        appContent = { navigation ->
            OpenCreateWalletForNewHiddenWallet(navigation)
            LedgerOperationEffects()
            // Desktop has no dApp-opened session to return to, so the outcome needs no handling.
            TonConnectRequestEffects(navigation) { _, _ -> }
            WalletConnectRequestEffects(navigation)
            PcashApp(navigation)
        },
        wipeFailed = wipeFailed,
        enteringHiddenWallet = enteringHiddenWallet,
        modifier = modifier,
        menu = menu,
    )
    (wipeProgress as? WipeProgress.RestartManually)?.let {
        RestartManuallyDialog(messages = restartManuallyMessages(it.outcome), onConfirm = appExit::request)
    }
}

@Composable
internal fun DesktopRootContent(
    vaultState: DesktopVaultState,
    localeTag: String,
    appGeneration: Int,
    levelChanges: Flow<Int>,
    rootPage: () -> HSPage,
    appContent: @Composable (HSNavigation) -> Unit,
    wipeFailed: Boolean,
    modifier: Modifier = Modifier,
    enteringHiddenWallet: Boolean = false,
    menu: @Composable (DesktopVaultState, HSNavigation) -> Unit = { _, _ -> },
) {
    var vaultGeneration by remember { mutableIntStateOf(0) }
    LaunchedEffect(vaultState) {
        // A fresh storage is a fresh app: its back stack, its state and its ViewModels start over.
        if (vaultState == DesktopVaultState.NoVault) vaultGeneration++
    }
    // Only a new session starts over: a lock keeps the last one, so unlocking returns to the same screen.
    val shownSession = remember { Ref<DesktopStorageSession>() }
    (vaultState as? DesktopVaultState.Unlocked)?.let { shownSession.value = it.session }

    val backNavigation = remember { DesktopBackNavigation() }
    // Keyed by the language: a composition reads the locale of the resources when it is created.
    ProvideDesktopBackNavigation(backNavigation) {
        key(localeTag) {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirectionFor(localeTag)) {
                Box(modifier = modifier.fillMaxSize().background(ComposeAppTheme.colors.backgroundBase)) {
                    // An app restart (after a full backup restore) starts over the same way; the storage stays open.
                    key(vaultGeneration, appGeneration, shownSession.value) {
                        // Outlives the lock: the ViewModel stores of the pages hang off this owner.
                        SessionViewModelStore {
                            val root = remember { rootPage() }
                            val navigation = remember { HSNavigation(NavBackStack(root)) }
                            LaunchedEffect(navigation) {
                                // As on Android: a level change while the app is up returns to the main screen.
                                levelChanges.collect { navigation.removeLastUntil(root::class, inclusive = false) }
                            }
                            // In every vault state: one menu bar per session, never swapped on lock or unlock.
                            menu(vaultState, navigation)
                            val appState = rememberSaveableStateHolder()
                            if (vaultState is DesktopVaultState.Unlocked) {
                                appState.SaveableStateProvider(APP_STATE_KEY) { appContent(navigation) }
                            }
                        }
                    }
                    // As on Android while locked: the password screens stay out of screen capture.
                    if (vaultState !is DesktopVaultState.Unlocked) {
                        ScreenCaptureProtectedEffect(koinInject<ScreenCaptureProtection>())
                    }
                    when (vaultState) {
                        DesktopVaultState.NoVault -> LockScreen { FirstRunGate() }
                        DesktopVaultState.Locked ->
                            if (enteringHiddenWallet) EnteringWallet() else LockScreen { UnlockGate(wipeFailed) }
                        is DesktopVaultState.Unlocked -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun LedgerOperationEffects() {
    val hudMessenger = koinInject<DesktopHudMessenger>()
    val ledgerUserOperations = koinInject<LedgerUserOperations>()
    val ledgerSession = koinInject<LedgerSession>()
    LaunchedEffect(ledgerUserOperations, ledgerSession, hudMessenger) {
        fun showWarning(message: StringResource, appName: String) =
            hudMessenger.showWarning(Translator.getString(message, appName))
        try {
            coroutineScope {
                launch {
                    ledgerUserOperations.yieldedNotices.collect {
                        showWarning(Res.string.ledger_sync_paused_open_app, it)
                    }
                }
                // Collected directly (no merge/buffer) so the delivery-time filter stays valid.
                launch { ledgerUserOperations.waitNotices.collect { showWarning(it.reason.messageRes, it.appName) } }
                launch {
                    combine(
                        ledgerSession.openingApp,
                        ledgerUserOperations.awaitingViewKeyExport,
                    ) { appName, awaiting ->
                        when {
                            appName != null -> Translator.getString(Res.string.ledger_confirm_opening_app, appName)
                            awaiting -> Translator.getString(Res.string.ledger_monero_confirm_view_key)
                            else -> null
                        }
                    }.collect { hint ->
                        hudMessenger.setPersistentHint(hint?.let { HudMessage(it, AppSnackbarVariant.Warning) })
                    }
                }
            }
        } finally {
            hudMessenger.setPersistentHint(null)
        }
    }
}

/** As Android after creating a hidden wallet: the new wallet is entered and asked for its first account. */
@Composable
private fun OpenCreateWalletForNewHiddenWallet(navigation: HSNavigation) {
    val entry = koinInject<DesktopHiddenWalletEntry>()
    val vault = koinInject<DesktopVault>()
    val hudMessenger = koinInject<DesktopHudMessenger>()
    val createdMessage = stringResource(Res.string.Hud_Text_Created)
    val createAccountPage = koinInject<AppPages>().createAccount()
    val openAfterTerms = navigation.rememberTermsAcceptedAction<HSPage>(navigation::slideFromRight)
    LaunchedEffect(navigation) {
        entry.awaitEntered()
        // The lock keeps the session open: only the state says whether this screen is still the one shown.
        val unlocked = vault.state.value as? DesktopVaultState.Unlocked ?: return@LaunchedEffect
        val rootSlot = unlocked.session.rootSlot
        if (entry.consume(rootSlot)) {
            hudMessenger.showSuccess(createdMessage)
            openAfterTerms(createAccountPage)
        }
    }
}

/** Instead of the unlock form while a wallet opens on its own: a new hidden wallet, or one without a password. */
@Composable
private fun EnteringWallet() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        HSCircularProgressIndicator()
    }
}

/** The password screens: their ViewModels, and with them the typed password, end with the screen. */
@Composable
private fun LockScreen(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        // Outside the app's navigation host, and a text field's context menu is a focusable popup,
        // which requires a dispatcher owner of its own.
        LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null)
    ) {
        SessionViewModelStore(content)
    }
}

/** The intro runs before the first password, as on Android before the first main screen. */
@Composable
private fun FirstRunGate() {
    val onboardingStorage = koinInject<WalletOnboardingStorage>()
    // Read each time the gate appears: the wipe clears the flag with the other plain settings.
    var introPending by remember { mutableStateOf(!onboardingStorage.mainShowedOnce) }
    if (introPending) {
        WithLanguageSelector(enabled = true) {
            IntroScreen(nightMode = rememberDesktopDarkTheme(), onFinish = { introPending = false })
        }
    } else {
        CreatePasswordScreen()
    }
}

@Composable
private fun UnlockGate(wipeFailed: Boolean) {
    val vault = koinInject<DesktopVault>()
    // Once per lock screen: a wallet created without a password opens without it, as on Android without a PIN.
    var enteringWithoutPassword by remember { mutableStateOf(vault.passwordlessHinted) }
    if (enteringWithoutPassword) {
        LaunchedEffect(Unit) {
            enteringWithoutPassword = vault.unlock(CharArray(0), silent = true) == UnlockOutcome.Success
        }
        EnteringWallet()
        return
    }
    var unusable by remember { mutableStateOf<UnlockOutcome?>(null) }
    var forgotPassword by remember { mutableStateOf(false) }
    if (forgotPassword) {
        ForgotPasswordScreen(
            dataUnreadable = unusable == UnlockOutcome.Corrupted,
            legacyFormat = unusable == UnlockOutcome.LegacyFormat,
            onCancelClick = {
                forgotPassword = false
                unusable = null
            },
        )
    } else {
        UnlockScreen(
            wipeFailed = wipeFailed,
            onForgotPasswordClick = { forgotPassword = true },
            onStorageUnusable = {
                unusable = it
                forgotPassword = true
            },
        )
    }
}

private fun layoutDirectionFor(localeTag: String): LayoutDirection =
    if (localeTag.startsWith(LocaleType.fa.tag)) LayoutDirection.Rtl else LayoutDirection.Ltr

private const val APP_STATE_KEY = "app"

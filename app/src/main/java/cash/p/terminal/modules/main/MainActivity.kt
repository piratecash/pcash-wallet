package cash.p.terminal.modules.main

import android.app.ActivityManager
import android.content.Intent
import android.os.Bundle
import android.view.View.GONE
import android.view.View.VISIBLE
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import cash.p.terminal.R
import cash.p.terminal.core.App
import cash.p.terminal.core.BaseActivity
import cash.p.terminal.core.ILocalStorage
import cash.p.terminal.core.managers.FeatureFlagsRepository
import cash.p.terminal.core.notifications.TransactionNotificationManager
import cash.p.terminal.core.rememberTermsAcceptedAction
import cash.p.terminal.ledger.domain.LedgerUserOperations
import cash.p.terminal.ledgerkit.LedgerSession
import cash.p.terminal.modules.calculator.lockscreen.CalculatorLockScreen
import cash.p.terminal.modules.calculator.lockscreen.CalculatorLockScreenActions
import cash.p.terminal.modules.calculator.lockscreen.CalculatorLockScreenViewModel
import cash.p.terminal.modules.createaccount.CreateAccountPage
import cash.p.terminal.modules.intro.IntroActivity
import cash.p.terminal.modules.keystore.KeyStoreActivity
import cash.p.terminal.modules.pin.ui.PinUnlock
import cash.p.terminal.modules.settings.appearance.AppIconService
import cash.p.terminal.modules.softwareupdate.AppUpdateChecker
import cash.p.terminal.modules.tonconnect.TonConnectRequestEffects
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.request.WCRequestPage
import cash.p.terminal.modules.walletconnect.session.WCSessionPage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.tangem.domain.sdk.CardSdkProvider
import cash.p.terminal.ui.helpers.TextHelper
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import com.reown.walletkit.client.Wallet
import io.horizontalsystems.core.BackgroundManager
import io.horizontalsystems.core.IPinComponent
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.compose.viewmodel.koinViewModel

internal enum class CalculatorPauseProtection {
    None,
    SecureSnapshot,
    ShowCalculator,
}

internal fun calculatorPauseProtection(
    calculatorMode: Boolean,
    pinSet: Boolean,
    externalActivityLaunching: Boolean,
): CalculatorPauseProtection = when {
    !calculatorMode || !pinSet -> CalculatorPauseProtection.None
    externalActivityLaunching -> CalculatorPauseProtection.SecureSnapshot
    else -> CalculatorPauseProtection.ShowCalculator
}

internal fun shouldLockOnCreate(
    hasSavedInstanceState: Boolean,
    pinSet: Boolean,
    currentTaskId: Int,
    previouslyResumedTaskId: Int?,
): Boolean = !hasSavedInstanceState && pinSet && previouslyResumedTaskId != currentTaskId

open class MainActivity : BaseActivity() {

    val viewModel: MainActivityViewModel by viewModel()
    val navigation: HSNavigation by lazy { HSNavigation(viewModel.navBackStack) }
    private val cardSdkProvider: CardSdkProvider by inject()
    private val appIconService: AppIconService by inject()
    private val localStorage: ILocalStorage by inject()
    private val pinComponent: IPinComponent by inject()
    private val backgroundManager: BackgroundManager by inject()
    private val appUpdateChecker: AppUpdateChecker by inject()
    private val featureFlagsRepository: FeatureFlagsRepository by inject()
    private val ledgerUserOperations: LedgerUserOperations by inject()
    private val ledgerSession: LedgerSession by inject()
    private val hardwareCardVerificationManager: HardwareCardVerificationManager by inject()
    private val accountManager: IAccountManager by inject()
    private var activeAccountLoaded = false
    private var lastActiveAccountId: String? = null
    private var lastHandledWcEvent: Wallet.Model? = null
    private var deferredSessionProposal: Wallet.Model.SessionProposal? = null
    private var pinLockComposeView: ComposeView? = null
    private val pinLockScreenState = mutableStateOf(false)
    private var showPinLockScreen by pinLockScreenState
    private var externalActivitySnapshotSecured = false
    private var openCreateAccountWithTerms: () -> Unit = {}

    override fun onResume() {
        super.onResume()
        // Refresh lock state synchronously: BackgroundManager → PinComponent emits
        // EnterForeground on a different coroutine and may not have run yet, so the
        // check below would otherwise race and briefly hide the calculator overlay.
        pinComponent.willEnterForeground()
        hardwareCardVerificationManager.onWillEnterForeground()
        if (externalActivitySnapshotSecured) {
            externalActivitySnapshotSecured = false
            if (!pinComponent.isLockedFlow.value) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        if (showPinLockScreen && !pinComponent.isLockedFlow.value) {
            showPinLockScreen = false
            hardwareCardVerificationManager.setLockOverlayVisible(false)
            pinLockComposeView?.visibility = GONE
            applyLockWindowFlags(isLocked = false, calculatorMode = true)
        } else if (pinComponent.isLockedFlow.value) {
            // Locked on return: a dialog left open in the background lives in its own
            // Window and would surface above the calculator/PIN disguise. The collect in
            // observeLockState reacts asynchronously, so close synchronously here too.
            closeWindowsAboveLockScreen(navigation, cardSdkProvider)
        }
        validate()
        appUpdateChecker.checkIfNeeded()
        featureFlagsRepository.refreshIfNeeded()
    }

    override fun onPause() {
        super.onPause()
        protectCalculatorScreenOnPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) TextHelper.clearCopiedSecretIfExpired()
    }

    override fun onStop() {
        super.onStop()
        appIconService.applyPendingLauncherAliasUpdate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (cardSdkProvider.consumeNfcIntent(intent)) return
        setIntent(intent)
        if (intent.isDeepLinkOrNotificationTap()) {
            navigation.removeLastUntil(MainPage::class, inclusive = false)
        }
        viewModel.setIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        // If SQLCipher failed, BaseActivity redirected to error screen - don't continue
        if (App.sqlCipherLoadFailed) return

        if (
            shouldLockOnCreate(
                hasSavedInstanceState = savedInstanceState != null,
                pinSet = pinComponent.isPinSet,
                currentTaskId = taskId,
                previouslyResumedTaskId = backgroundManager.currentActivity?.taskId,
            )
        ) {
            pinComponent.lock()
        }

        cardSdkProvider.register(this)

        setContentView(R.layout.activity_main)

        if (hardwareCardVerificationManager.isActiveAccountLocked) {
            navigation.popWalletPages()
        }

        findViewById<ComposeView>(R.id.navHostComposeView).setContent {
            // Root-level: the hidden wallet PIN page asking for it may already be popped by the user level change.
            val openCreateAccount = navigation.rememberTermsAcceptedAction(::openCreateAccount)
            SideEffect { openCreateAccountWithTerms = openCreateAccount }
            TonConnectRequestEffects(navigation) { request, approved ->
                if (request.closeAppOnResult) {
                    // Needs a delay so the connection is established before the activity closes
                    if (approved) closeAfterDelay() else finish()
                }
            }
            Nav3Host(
                navigation,
                isLocked = pinLockScreenState,
                ledgerUserOperations = ledgerUserOperations,
                ledgerOpeningApp = ledgerSession.openingApp,
            )
        }

        viewModel.navigateToMainLiveData.observe(this) {
            if (it) {
                navigation.removeLastUntil(MainPage::class, inclusive = false)
                viewModel.onNavigatedToMain()
            }
        }

        lifecycleScope.launch {
            accountManager.activeAccountStateFlow.collect { state ->
                activeAccountLoaded = state is ActiveAccountState.ActiveAccount
                if (state is ActiveAccountState.ActiveAccount) {
                    val accountId = state.account?.id
                    if (lastActiveAccountId != null && accountId != lastActiveAccountId) {
                        deferredSessionProposal = null
                        if (viewModel.wcEvent.value != null) {
                            clearPendingWcEvent()
                        }
                    }
                    lastActiveAccountId = accountId
                    deliverPendingWcEvent()
                }
            }
        }
        lifecycleScope.launch {
            var wasUnlocked =
                hardwareCardVerificationManager.activeAccountLockStateFlow.value == HardwareCardLockState.UNLOCKED
            hardwareCardVerificationManager.activeAccountLockStateFlow.collect { lockState ->
                if (lockState == HardwareCardLockState.UNLOCKED) {
                    wasUnlocked = true
                    deliverPendingWcEvent()
                } else {
                    if (wasUnlocked) {
                        navigation.popWalletPages()
                    }
                    wasUnlocked = false
                }
            }
        }
        lifecycleScope.launch {
            hardwareCardVerificationManager.lockedFromUnlockedEvents.collect {
                navigation.popWalletPages()
            }
        }

        viewModel.wcEvent.observe(this) { wcEvent ->
            if (wcEvent == null) {
                lastHandledWcEvent = null
            } else {
                deliverPendingWcEvent()
            }
        }

        // Handle deeplink or notification tap on cold start (only on fresh launch, not on recreation)
        if (savedInstanceState == null && intent.isDeepLinkOrNotificationTap()) {
            viewModel.setIntent(intent)
        }

        val composeView = findViewById<ComposeView>(R.id.pinLockComposeView)
        pinLockComposeView = composeView
        applyLockScreenState(
            isLocked = pinComponent.isLockedFlow.value,
            calculatorMode = localStorage.isCalculatorModeEnabled,
        )
        composeView.setContent {
            ComposeAppTheme {
                val calculatorMode by localStorage.isCalculatorModeEnabledFlow
                    .collectAsStateWithLifecycle()
                if (calculatorMode) {
                    val viewModel: CalculatorLockScreenViewModel = koinViewModel()
                    val state = viewModel.uiState
                    LaunchedEffect(state.unlocked) {
                        if (state.unlocked) {
                            showPinLockScreen = false
                            viewModel.onUnlockedConsumed()
                        }
                    }
                    if (showPinLockScreen) {
                        CalculatorLockScreen(
                            uiState = state,
                            actions = CalculatorLockScreenActions(
                                onDigit = viewModel::onDigitClick,
                                onOperator = viewModel::onOperatorClick,
                                onDecimal = viewModel::onDecimalClick,
                                onParen = viewModel::onParenClick,
                                onToggleSign = viewModel::onToggleSignClick,
                                onDelete = viewModel::onDeleteClick,
                                onClear = viewModel::onClearClick,
                                onEquals = viewModel::onEqualsClick,
                            ),
                        )
                    }
                } else {
                    PinUnlock(
                        showPinLockScreen = showPinLockScreen,
                        onSuccess = {
                            showPinLockScreen = false
                        }
                    )
                }
            }
        }
        observeLockState()
    }

    private fun closeAfterDelay() {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ finish() }, 1000)
    }

    private fun validate() = try {
        viewModel.validate()
    } catch (e: MainScreenValidationError.NoSystemLock) {
        KeyStoreActivity.startForNoSystemLock(this)
        finish()
    } catch (e: MainScreenValidationError.KeyInvalidated) {
        KeyStoreActivity.startForInvalidKey(this)
        finish()
    } catch (e: MainScreenValidationError.UserAuthentication) {
        KeyStoreActivity.startForUserAuthentication(this)
        finish()
    } catch (e: MainScreenValidationError.Welcome) {
        IntroActivity.start(this)
        finish()
    } catch (e: MainScreenValidationError.KeystoreRuntimeException) {
        Toast.makeText(App.instance, "Issue with Keystore", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun observeLockState() {
        lifecycleScope.launch {
            combine(
                viewModel.isLockedFlow,
                localStorage.isCalculatorModeEnabledFlow,
            ) { locked, calculatorMode -> locked to calculatorMode }
                .collect { (isLocked, calculatorMode) ->
                    applyLockScreenState(isLocked, calculatorMode)
                }
        }
    }

    private fun applyLockScreenState(isLocked: Boolean, calculatorMode: Boolean) {
        showPinLockScreen = isLocked
        hardwareCardVerificationManager.setLockOverlayVisible(isLocked)
        pinLockComposeView?.visibility = if (isLocked) VISIBLE else GONE
        applyTaskDescription(calculatorMode)
        applyLockWindowFlags(isLocked, calculatorMode)
        if (isLocked) {
            closeWindowsAboveLockScreen(navigation, cardSdkProvider)
        } else {
            deliverPendingWcEvent()
        }
    }

    private fun deliverPendingWcEvent() {
        if (!activeAccountLoaded || pinComponent.isLockedFlow.value) return
        val wcEvent = viewModel.wcEvent.value?.takeUnless { it === lastHandledWcEvent }
        if (wcEvent != null) {
            if (hardwareCardVerificationManager.isActiveAccountLocked) {
                if (wcEvent is Wallet.Model.SessionProposal) {
                    deferredSessionProposal = wcEvent
                }
                clearPendingWcEvent(wcEvent)
                return
            }
            when (wcEvent) {
                is Wallet.Model.SessionRequest -> navigation.slideFromBottom(WCRequestPage())
                is Wallet.Model.SessionProposal -> {
                    deferredSessionProposal = null
                    navigation.slideFromBottom(WCSessionPage(null))
                }
                else -> {}
            }
            clearPendingWcEvent(wcEvent)
            return
        }
        val deferred = deferredSessionProposal ?: return
        if (hardwareCardVerificationManager.isActiveAccountLocked) return
        deferredSessionProposal = null
        if (WCDelegate.sessionProposalEvent?.first === deferred) {
            navigation.slideFromBottom(WCSessionPage(null))
        }
    }

    private fun clearPendingWcEvent(wcEvent: Wallet.Model? = viewModel.wcEvent.value) {
        lastHandledWcEvent = wcEvent
        viewModel.onWcEventHandled()
    }

    private fun protectCalculatorScreenOnPause() {
        when (
            calculatorPauseProtection(
                calculatorMode = localStorage.isCalculatorModeEnabled,
                pinSet = pinComponent.isPinSet,
                externalActivityLaunching = pinComponent.consumeExternalActivityLaunch(),
            )
        ) {
            CalculatorPauseProtection.None -> Unit
            CalculatorPauseProtection.SecureSnapshot -> {
                externalActivitySnapshotSecured = true
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            CalculatorPauseProtection.ShowCalculator -> {
                val composeView = pinLockComposeView ?: return
                showPinLockScreen = true
                hardwareCardVerificationManager.setLockOverlayVisible(true)
                composeView.visibility = VISIBLE
                applyTaskDescription(calculatorMode = true)
                applyLockWindowFlags(isLocked = true, calculatorMode = true)
            }
        }
    }

    private fun applyLockWindowFlags(isLocked: Boolean, calculatorMode: Boolean) {
        if (isLocked) {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(window.decorView.windowToken, 0)
            window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
            if (calculatorMode) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        } else {
            // FLAG_SECURE is left to Nav3Host: a page with screenshots disabled may be on screen.
            window.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
        }
    }

    @Suppress("DEPRECATION")
    private fun applyTaskDescription(calculatorMode: Boolean) {
        val labelRes = if (calculatorMode) R.string.calculator_app_name else R.string.App_Name
        setTitle(labelRes)
        setTaskDescription(ActivityManager.TaskDescription(getString(labelRes)))
    }

    fun openCreateNewWallet() {
        viewModel.selectBalanceTabOnNextLaunch()
        // Set flag to select Balance tab when returning to main screen
        // Open create wallet screen after PIN is created, clearing back stack to main screen
        openCreateAccountWithTerms()
    }

    private fun openCreateAccount() {
        navigation.slideFromRightClearingBackStack(
            page = CreateAccountPage(
                CreateAccountPage.Input(
                    popOffOnSuccess = MainPage::class,
                    popOffInclusive = false
                )
            ),
            popUpTo = MainPage::class
        )
    }
}

internal fun Intent.isDeepLinkOrNotificationTap(): Boolean =
    (data != null && action == Intent.ACTION_VIEW) ||
        hasExtra(TransactionNotificationManager.EXTRA_RECORD_UID)

// The Tangem NFC reader and bottom sheets live in their own windows, so they can render above
// the in-activity lock/calculator screen.
internal fun closeWindowsAboveLockScreen(navigation: HSNavigation, cardSdkProvider: CardSdkProvider) {
    cardSdkProvider.cancelSession()
    navigation.removeTrailingBottomSheets()
}

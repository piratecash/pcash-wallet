package cash.p.terminal.modules.createaccount.humanentropy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import cash.p.terminal.modules.createaccount.CreateAccountHudEffects
import cash.p.terminal.modules.createaccount.CreateAccountPage
import cash.p.terminal.modules.createaccount.CreateAdvancedAccountViewModel
import cash.p.terminal.modules.createaccount.NonEnglishMnemonicTermsPage
import cash.p.terminal.modules.createaccount.finishCreateAccount
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.PageResumeEffect
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.rememberResultLauncher
import cash.p.terminal.navigation.removeLastUntilSafely
import cash.p.terminal.navigation.slideFromRight
import cash.p.terminal.navigation.slideFromRightSafely
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.human_entropy_gate_checkbox
import io.horizontalsystems.hdwalletkit.Mnemonic
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

class HumanEntropyGatePage(val input: CreateAccountPage.Input?) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        koinViewModel<CreateAdvancedAccountViewModel>(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(CreateAccountPage::class),
        )
        val entropyViewModel: HumanEntropyViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(HumanEntropyGatePage::class),
        )
        val uiState = entropyViewModel.uiState

        HumanEntropyGateScreen(
            gateAccepted = uiState.gateAccepted,
            onGateCheckedChange = entropyViewModel::onGateCheckedChange,
            onReturnToGenerator = { navigation.returnToAutoCreation() },
            onProceed = {
                if (uiState.gateAccepted) {
                    navigation.slideFromRightSafely(HumanEntropyModePage(input))
                }
            },
            onBackClick = navigation::navigateUpSafely,
        )
    }
}

class HumanEntropyModePage(val input: CreateAccountPage.Input?) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        koinViewModel<CreateAdvancedAccountViewModel>(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(CreateAccountPage::class),
        )
        val entropyViewModel: HumanEntropyViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(HumanEntropyGatePage::class),
        )

        HumanEntropyModeScreen(
            onSelectMode = { mode ->
                if (navigation.slideFromRightSafely(HumanEntropyModeTermsPage(input, mode))) {
                    entropyViewModel.selectMode(mode, modeTermCount(mode))
                }
            },
            onReturnToAuto = { navigation.returnToAutoCreation() },
            onBackClick = navigation::navigateUpSafely,
        )
    }
}

class HumanEntropyModeTermsPage(
    val input: CreateAccountPage.Input?,
    val mode: HumanEntropyMode,
) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        koinViewModel<CreateAdvancedAccountViewModel>(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(CreateAccountPage::class),
        )
        val entropyViewModel: HumanEntropyViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(HumanEntropyGatePage::class),
        )
        val uiState = entropyViewModel.uiState
        val gateStatement = stringResource(Res.string.human_entropy_gate_checkbox)
        val modeStatements = modeTermStatements(mode)

        HumanEntropyModeTermsScreen(
            mode = mode,
            checkedStates = uiState.modeTermsChecked,
            allChecked = uiState.allModeTermsChecked,
            onToggleTerm = entropyViewModel::toggleModeTerm,
            onContinue = {
                entropyViewModel.confirmModeTerms(listOf(gateStatement) + modeStatements)
                val nextPage = when (mode) {
                    HumanEntropyMode.Physical -> HumanEntropySourcePage(input)
                    HumanEntropyMode.Password -> HumanEntropyPasswordPage(input)
                }
                navigation.slideFromRightSafely(nextPage)
            },
            onBackClick = navigation::navigateUpSafely,
        )
    }
}

class HumanEntropySourcePage(val input: CreateAccountPage.Input?) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val createViewModel: CreateAdvancedAccountViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(CreateAccountPage::class),
        )
        val entropyViewModel: HumanEntropyViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(HumanEntropyGatePage::class),
        )
        val strength = createViewModel.entropyStrength ?: Mnemonic.EntropyStrength.Default
        val onBackToMode: () -> Unit = {
            navigation.removeLastUntilSafely(HumanEntropyModePage::class, inclusive = false)
        }

        NavigationBackHandler(
            state = rememberNavigationEventState(NavigationEventInfo.None),
            isBackEnabled = true,
            onBackCompleted = onBackToMode,
        )

        HumanEntropySourceScreen(
            uiState = entropyViewModel.uiState,
            strength = strength,
            onAction = entropyViewModel::onSourceAction,
            onStartCollect = {
                if (entropyViewModel.uiState.canStartCollect(strength)) {
                    entropyViewModel.onSourceAction(SourceConfigAction.StartCollect)
                    navigation.slideFromRightSafely(HumanEntropyCollectPage(input))
                }
            },
            onBackClick = onBackToMode,
        )
    }
}

class HumanEntropyCollectPage(val input: CreateAccountPage.Input?) : HSPage(screenshotEnabled = false) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val createViewModel: CreateAdvancedAccountViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(CreateAccountPage::class),
        )
        val entropyViewModel: HumanEntropyViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(HumanEntropyGatePage::class),
        )
        val strength = createViewModel.entropyStrength ?: Mnemonic.EntropyStrength.Default

        HumanEntropyCollectScreen(
            uiState = entropyViewModel.uiState,
            strength = strength,
            onAction = entropyViewModel::onCollectAction,
            onReviewClick = { navigation.slideFromRightSafely(HumanEntropyReviewPage(input)) },
            onConfirmReset = {
                entropyViewModel.onCollectAction(CollectInputAction.Clear)
                navigation.navigateUpSafely()
            },
            onBackClick = navigation::navigateUpSafely,
        )
    }
}

class HumanEntropyPasswordPage(val input: CreateAccountPage.Input?) : HSPage(screenshotEnabled = false) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        koinViewModel<CreateAdvancedAccountViewModel>(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(CreateAccountPage::class),
        )
        val entropyViewModel: HumanEntropyViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(HumanEntropyGatePage::class),
        )
        val onBackToMode: () -> Unit = {
            if (navigation.removeLastUntilSafely(HumanEntropyModePage::class, inclusive = false)) {
                entropyViewModel.onPasswordAction(PasswordInputAction.ClearSecrets)
            }
        }

        HumanEntropyPasswordScreen(
            uiState = entropyViewModel.uiState,
            onAction = entropyViewModel::onPasswordAction,
            onReviewClick = {
                if (entropyViewModel.uiState.canProceedFromPassword) {
                    navigation.slideFromRightSafely(HumanEntropyReviewPage(input))
                }
            },
            onBackClick = onBackToMode,
        )
    }
}

class HumanEntropyReviewPage(val input: CreateAccountPage.Input?) : HSPage(screenshotEnabled = false) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val createViewModel: CreateAdvancedAccountViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(CreateAccountPage::class),
        )
        val entropyViewModel: HumanEntropyViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(HumanEntropyGatePage::class),
        )
        val uiState = entropyViewModel.uiState
        val strength = createViewModel.entropyStrength ?: Mnemonic.EntropyStrength.Default
        val mode = uiState.selectedMode ?: HumanEntropyMode.Physical

        HumanEntropyReviewScreen(
            state = HumanEntropyReviewState(
                uiState = uiState,
                mode = mode,
                accountName = createViewModel.accountName,
                strength = strength,
                hasPassphrase = createViewModel.showPassphraseBlock && createViewModel.passphraseEnabled,
                language = createViewModel.displayedLanguage,
            ),
            onContinue = { navigation.slideFromRightSafely(HumanEntropyConfirmPage(input)) },
            onBackClick = navigation::navigateUpSafely,
        )
    }
}

class HumanEntropyConfirmPage(val input: CreateAccountPage.Input?) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val createViewModel: CreateAdvancedAccountViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(CreateAccountPage::class),
        )
        val entropyViewModel: HumanEntropyViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(HumanEntropyGatePage::class),
        )
        val uiState = entropyViewModel.uiState
        val strength = createViewModel.entropyStrength ?: Mnemonic.EntropyStrength.Default
        val mode = uiState.selectedMode ?: HumanEntropyMode.Physical
        val termsKey = uiState.toFinalTermsKey(mode)
        val terms = buildFinalConfirmTerms(mode, uiState.source, termsKey.hasSalt, termsKey.isWeakPassword)
        val nonEnglishLauncher = navigation.rememberResultLauncher<Boolean> { confirmed ->
            if (confirmed) entropyViewModel.submitCreation(strength, createViewModel::createAccountFromEntropy)
        }
        val guardLeave: (() -> Unit) -> Unit = { pop ->
            if (!createViewModel.loading) {
                entropyViewModel.cancelCreation()
                pop()
            }
        }
        val onBackClick: () -> Unit = { guardLeave { navigation.navigateUpSafely() } }
        ConfirmEffects(
            state = ConfirmEffectsState(
                termsKey, terms.size, createViewModel.success != null,
                createViewModel.loading, createViewModel.error, uiState.error,
            ),
            callbacks = ConfirmEffectsCallbacks(
                entropyViewModel::syncFinalTerms, entropyViewModel::cancelCreation, onBackClick,
                onFinish = { navigation.finishCreateAccount(input) },
                onClearSuccess = createViewModel::onSuccessMessageShown,
                onClearCreateError = createViewModel::onErrorShown,
                onClearEntropyError = entropyViewModel::onErrorShown,
            ),
        )
        HumanEntropyConfirmScreen(
            state = HumanEntropyConfirmState(
                uiState, mode, terms,
                isCreating = uiState.deriving || createViewModel.loading,
                canCreateWallet = uiState.canCreateWallet(createViewModel.loading),
                isSaving = createViewModel.loading,
            ),
            onToggleTerm = entropyViewModel::toggleFinalTerm,
            onEditWeakPassword = {
                guardLeave { navigation.removeLastUntilSafely(HumanEntropyPasswordPage::class, inclusive = false) }
            },
            onCreateClick = {
                if (createViewModel.shouldConfirmNonEnglishMnemonic()) {
                    nonEnglishLauncher.slideFromRight(NonEnglishMnemonicTermsPage(createViewModel.selectedLanguage))
                } else {
                    entropyViewModel.submitCreation(strength, createViewModel::createAccountFromEntropy)
                }
            },
            onBackClick = onBackClick,
        )
    }
}

private data class ConfirmEffectsState(
    val termsKey: FinalTermsKey,
    val termsCount: Int,
    val created: Boolean,
    val isSaving: Boolean,
    val createError: String?,
    val entropyError: String?,
)

private data class ConfirmEffectsCallbacks(
    val onSyncFinalTerms: (FinalTermsKey, Int) -> Unit,
    val onCancelCreation: () -> Unit,
    val onBackClick: () -> Unit,
    val onFinish: () -> Unit,
    val onClearSuccess: () -> Unit,
    val onClearCreateError: () -> Unit,
    val onClearEntropyError: () -> Unit,
)

@Composable
private fun ConfirmEffects(
    state: ConfirmEffectsState,
    callbacks: ConfirmEffectsCallbacks,
) {
    val currentSync by rememberUpdatedState(callbacks.onSyncFinalTerms)
    val currentCancel by rememberUpdatedState(callbacks.onCancelCreation)
    val currentIsSaving by rememberUpdatedState(state.isSaving)

    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = true,
        onBackCompleted = callbacks.onBackClick,
    )
    PageResumeEffect(
        onResume = {},
        onPause = { if (!currentIsSaving) currentCancel() },
    )
    LaunchedEffect(state.termsKey, state.termsCount) {
        currentSync(state.termsKey, state.termsCount)
    }
    DisposableEffect(Unit) {
        onDispose { currentCancel() }
    }
    CreateAccountHudEffects(
        success = state.created,
        error = state.createError ?: state.entropyError,
        onFinish = callbacks.onFinish,
        onClearSuccess = callbacks.onClearSuccess,
        onClearError = {
            if (state.createError != null) callbacks.onClearCreateError() else callbacks.onClearEntropyError()
        },
    )
}

private fun HumanEntropyUiState.toFinalTermsKey(mode: HumanEntropyMode): FinalTermsKey =
    FinalTermsKey(
        mode = mode,
        source = source,
        hasSalt = salt.isNotEmpty(),
        isWeakPassword = mode == HumanEntropyMode.Password && weakPasswordReason != null,
        inputRevision = inputRevision,
    )

private fun HSNavigation.returnToAutoCreation() {
    removeLastUntil(CreateAccountPage::class, inclusive = false)
}

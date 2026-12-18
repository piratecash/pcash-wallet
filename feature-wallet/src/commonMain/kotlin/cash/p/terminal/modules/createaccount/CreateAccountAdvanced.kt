package cash.p.terminal.modules.createaccount

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import cash.p.terminal.modules.coin.overview.ui.Loading
import cash.p.terminal.modules.mnemonic.MnemonicLanguageCell
import cash.p.terminal.modules.mnemonic.MnemonicLanguageSelectorDialog
import cash.p.terminal.modules.mnemonic.mnemonicLanguagesOrdered
import cash.p.terminal.navigation.PageResumeEffect
import cash.p.terminal.resources.Button_Create
import cash.p.terminal.resources.Button_Done
import cash.p.terminal.resources.ConfirmPassphrase
import cash.p.terminal.resources.CreateWallet_Advanced_Title
import cash.p.terminal.resources.CreateWallet_Mnemonic
import cash.p.terminal.resources.CreateWallet_PassphraseDescription
import cash.p.terminal.resources.ManageAccount_NWordsShamir
import cash.p.terminal.resources.ManageAccount_Name
import cash.p.terminal.resources.Passphrase
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.create_wallet_custom_entropy_bip39_only
import cash.p.terminal.resources.create_wallet_custom_entropy_subtitle
import cash.p.terminal.resources.create_wallet_custom_entropy_title
import cash.p.terminal.resources.create_wallet_for_advanced_users
import cash.p.terminal.resources.ic_arrow_right
import cash.p.terminal.resources.ic_down_arrow_20
import cash.p.terminal.resources.ic_key_20
import cash.p.terminal.resources.ic_key_phrase_20
import cash.p.terminal.resources.passphrase_terms_title
import cash.p.terminal.ui.compose.components.FormsInput
import cash.p.terminal.ui_compose.blockClicksBehind
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.AppSelectorDialog
import cash.p.terminal.ui_compose.components.AppSelectorItem
import cash.p.terminal.ui_compose.components.B2
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.D1
import cash.p.terminal.ui_compose.components.FormsInputPassword
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.HsSwitch
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead1_grey
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.data.MnemonicKind
import io.horizontalsystems.hdwalletkit.Language
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

data class CreateAccountAdvancedCallbacks(
    val onBackClick: () -> Boolean,
    val onFinish: () -> Unit,
    val onOpenTerms: () -> Unit,
    val onOpenHumanEntropy: () -> Unit,
    val onOpenNonEnglishMnemonicTerms: (Language) -> Unit,
)

private data class CreateAccountAdvancedUiState(
    val draft: CreateAccountAdvancedDraft,
    val defaultAccountName: String,
    val walletKinds: List<WalletKind>,
    val mnemonicLanguages: List<Language>,
    val preselectMonero: Boolean,
    val passphraseTermsAccepted: Boolean,
    val loading: Boolean,
    val isCreated: Boolean,
)

private data class CreateAccountAdvancedActions(
    val onAction: (AdvancedDraftAction) -> Unit,
    val onNavigateBack: () -> Unit,
    val onDoneClick: () -> Unit,
    val onCreateMoneroClick: () -> Unit,
    val onOpenTerms: () -> Unit,
    val onOpenHumanEntropy: () -> Unit,
)

@Composable
fun CreateAccountAdvancedScreen(
    viewModel: CreateAdvancedAccountViewModel,
    callbacks: CreateAccountAdvancedCallbacks,
    modifier: Modifier = Modifier,
    preselectMonero: Boolean = false,
) {
    LaunchedEffect(Unit) {
        if (preselectMonero) viewModel.setKind(WalletKind.Mnemonic(MnemonicKind.Mnemonic25))
        viewModel.onAdvancedAction(AdvancedDraftAction.Begin)
    }
    PageResumeEffect(
        onResume = { viewModel.onAdvancedAction(AdvancedDraftAction.Begin) },
        onPause = {},
    )
    LaunchedEffect(viewModel.error) {
        if (preselectMonero && viewModel.error != null) {
            viewModel.onAdvancedAction(AdvancedDraftAction.Begin)
        }
    }
    CreateAccountHudEffects(
        success = viewModel.success != null,
        error = viewModel.error,
        onFinish = callbacks.onFinish,
        onClearSuccess = viewModel::onSuccessMessageShown,
        onClearError = viewModel::onErrorShown,
    )
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = !preselectMonero,
        onBackCompleted = { if (callbacks.onBackClick()) viewModel.onAdvancedAction(AdvancedDraftAction.Discard) },
    )
    // Keep last snapshot so the exit animation does not flash blank when commit or discard clears advancedDraft.
    var lastDraft by remember { mutableStateOf<CreateAccountAdvancedDraft?>(null) }
    val activeDraft = viewModel.advancedDraft
    LaunchedEffect(activeDraft) { if (activeDraft != null) lastDraft = activeDraft }
    val draft = activeDraft ?: lastDraft ?: return
    CreateAccountAdvancedContent(
        uiState = buildAdvancedUiState(viewModel, draft, preselectMonero),
        actions = buildAdvancedActions(viewModel, draft, callbacks),
        modifier = modifier,
    )
}

private fun buildAdvancedUiState(
    viewModel: CreateAdvancedAccountViewModel,
    draft: CreateAccountAdvancedDraft,
    preselectMonero: Boolean,
) = CreateAccountAdvancedUiState(
    draft = draft,
    defaultAccountName = viewModel.defaultAccountName,
    walletKinds = viewModel.walletKinds,
    mnemonicLanguages = viewModel.mnemonicLanguages,
    preselectMonero = preselectMonero,
    passphraseTermsAccepted = viewModel.passphraseTermsAgreed,
    loading = viewModel.loading,
    isCreated = viewModel.success != null,
)

private fun buildAdvancedActions(
    viewModel: CreateAdvancedAccountViewModel,
    draft: CreateAccountAdvancedDraft,
    callbacks: CreateAccountAdvancedCallbacks,
) = CreateAccountAdvancedActions(
    onAction = viewModel::onAdvancedAction,
    onNavigateBack = { if (callbacks.onBackClick()) viewModel.onAdvancedAction(AdvancedDraftAction.Discard) },
    onDoneClick = { if (draft.isPassphraseValid && callbacks.onBackClick()) viewModel.commitAdvancedDraft() },
    onCreateMoneroClick = { submitMoneroDraft(viewModel, callbacks.onOpenNonEnglishMnemonicTerms) },
    onOpenTerms = callbacks.onOpenTerms,
    onOpenHumanEntropy = { if (viewModel.commitAdvancedDraft()) callbacks.onOpenHumanEntropy() },
)

private fun submitMoneroDraft(
    viewModel: CreateAdvancedAccountViewModel,
    onOpenNonEnglishMnemonicTerms: (Language) -> Unit,
) {
    if (viewModel.advancedDraft != null && !viewModel.commitAdvancedDraft()) return
    if (viewModel.shouldConfirmNonEnglishMnemonic()) {
        onOpenNonEnglishMnemonicTerms(viewModel.selectedLanguage)
    } else {
        viewModel.createMnemonicAccount()
    }
}

@Composable
private fun CreateAccountAdvancedContent(
    uiState: CreateAccountAdvancedUiState,
    actions: CreateAccountAdvancedActions,
    modifier: Modifier = Modifier,
) {
    var showKindDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Scaffold(
            containerColor = ComposeAppTheme.colors.backgroundBase,
            topBar = {
                AppBar(
                    title = stringResource(Res.string.CreateWallet_Advanced_Title),
                    navigationIcon = { HsBackButton(onClick = actions.onNavigateBack) },
                )
            },
            bottomBar = { CreateAccountAdvancedBottomBar(uiState = uiState, actions = actions) },
        ) { paddingValues ->
            CreateAccountAdvancedBody(
                uiState = uiState,
                actions = actions,
                onShowKindDialog = { showKindDialog = true },
                onShowLanguageDialog = { showLanguageDialog = true },
                modifier = Modifier.padding(paddingValues).fillMaxSize(),
            )
        }
        CreateAccountAdvancedDialogs(
            uiState = uiState,
            showKindDialog = showKindDialog,
            showLanguageDialog = showLanguageDialog,
            onDismissKindDialog = { showKindDialog = false },
            onDismissLanguageDialog = { showLanguageDialog = false },
            onAction = actions.onAction,
        )
    }
}

@Composable
private fun CreateAccountAdvancedDialogs(
    uiState: CreateAccountAdvancedUiState,
    showKindDialog: Boolean,
    showLanguageDialog: Boolean,
    onDismissKindDialog: () -> Unit,
    onDismissLanguageDialog: () -> Unit,
    onAction: (AdvancedDraftAction) -> Unit,
) {
    if (showKindDialog) {
        AppSelectorDialog(
            title = stringResource(Res.string.CreateWallet_Mnemonic),
            items = uiState.walletKinds.map { AppSelectorItem(it.label(long = true), it == uiState.draft.kind, it) },
            onDismiss = onDismissKindDialog,
            onSelect = { onAction(AdvancedDraftAction.SetKind(it)) },
        )
    }
    if (showLanguageDialog) {
        MnemonicLanguageSelectorDialog(
            languages = uiState.mnemonicLanguages,
            selectedLanguage = uiState.draft.displayedLanguage,
            onDismissRequest = onDismissLanguageDialog,
            onSelectLanguage = { onAction(AdvancedDraftAction.SetLanguage(it)) },
        )
    }
}

@Composable
private fun CreateAccountAdvancedBody(
    uiState: CreateAccountAdvancedUiState,
    actions: CreateAccountAdvancedActions,
    onShowKindDialog: () -> Unit,
    onShowLanguageDialog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val draft = uiState.draft
    Box(modifier = modifier) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            VSpacer(12.dp)
            if (uiState.preselectMonero) {
                AccountNameSection(draft.name, uiState.defaultAccountName) {
                    actions.onAction(AdvancedDraftAction.SetName(it))
                }
            }
            CellUniversalLawrenceSection(
                listOf(
                    { MnemonicNumberCell(draft.kind.label(long = false), onShowKindDialog) },
                    {
                        MnemonicLanguageCell(
                            language = draft.displayedLanguage,
                            showLanguageSelectorDialog = onShowLanguageDialog,
                            enabled = draft.languageSelectionEnabled,
                        )
                    },
                )
            )
            if (draft.showPassphraseBlock) {
                PassphraseSection(draft, uiState.passphraseTermsAccepted, actions.onAction, actions.onOpenTerms)
            }
            if (!uiState.preselectMonero) {
                HumanEntropyEntrySection(draft = draft, onOpenHumanEntropy = actions.onOpenHumanEntropy)
            }
            VSpacer(32.dp)
        }
        if (uiState.loading) {
            Loading(
                modifier = Modifier
                    .background(color = ComposeAppTheme.colors.backgroundBase.copy(0.5f))
                    .blockClicksBehind(),
            )
        }
    }
}

@Composable
private fun AccountNameSection(
    name: String,
    defaultAccountName: String,
    onNameChange: (String) -> Unit,
) {
    HeaderText(stringResource(Res.string.ManageAccount_Name))
    FormsInput(
        singleLine = true,
        modifier = Modifier.padding(horizontal = 16.dp),
        initial = name,
        pasteEnabled = false,
        hint = defaultAccountName,
        onValueChange = onNameChange,
    )
    VSpacer(32.dp)
}

@Composable
private fun PassphraseSection(
    draft: CreateAccountAdvancedDraft,
    passphraseTermsAccepted: Boolean,
    onAction: (AdvancedDraftAction) -> Unit,
    onOpenTerms: () -> Unit,
) {
    VSpacer(32.dp)
    if (passphraseTermsAccepted) {
        PassphraseTermsRow(onOpenTerms)
        VSpacer(24.dp)
    }
    CellUniversalLawrenceSection {
        PassphraseCell(
            enabled = draft.passphraseEnabled,
            onCheckedChange = { enabled ->
                if (passphraseTermsAccepted) {
                    onAction(AdvancedDraftAction.SetPassphraseEnabled(enabled))
                } else {
                    onOpenTerms()
                }
            },
        )
    }
    if (draft.passphraseEnabled) {
        PassphraseInputsSection(draft, onAction)
    }
}

@Composable
private fun PassphraseTermsRow(onOpenTerms: () -> Unit) {
    CellUniversalLawrenceSection {
        RowUniversal(
            modifier = Modifier.padding(horizontal = 16.dp),
            onClick = onOpenTerms,
        ) {
            body_leah(
                text = stringResource(Res.string.passphrase_terms_title),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                modifier = Modifier.size(20.dp),
                painter = painterResource(Res.drawable.ic_arrow_right),
                contentDescription = null,
                tint = ComposeAppTheme.colors.iconSecondary,
            )
        }
    }
}

@Composable
private fun PassphraseInputsSection(
    draft: CreateAccountAdvancedDraft,
    onAction: (AdvancedDraftAction) -> Unit,
) {
    val passphraseTextState = remember(draft.sessionId, draft.passphraseEnabled) {
        mutableStateOf(TextFieldValue(draft.passphrase))
    }
    val confirmTextState = remember(draft.sessionId, draft.passphraseEnabled) {
        mutableStateOf(TextFieldValue(draft.passphraseConfirmation))
    }
    Column {
        VSpacer(24.dp)
        FormsInputPassword(
            modifier = Modifier.padding(horizontal = 16.dp),
            hint = stringResource(Res.string.Passphrase),
            state = draft.passphraseState,
            textState = passphraseTextState,
            onValueChange = { onAction(AdvancedDraftAction.SetPassphrase(it)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        )
        VSpacer(16.dp)
        FormsInputPassword(
            modifier = Modifier.padding(horizontal = 16.dp),
            hint = stringResource(Res.string.ConfirmPassphrase),
            state = draft.passphraseConfirmState,
            textState = confirmTextState,
            onValueChange = { onAction(AdvancedDraftAction.SetPassphraseConfirmation(it)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        )
        VSpacer(12.dp)
        D1(
            modifier = Modifier.padding(horizontal = 24.dp),
            text = stringResource(Res.string.CreateWallet_PassphraseDescription),
        )
    }
}

@Composable
private fun HumanEntropyEntrySection(
    draft: CreateAccountAdvancedDraft,
    onOpenHumanEntropy: () -> Unit,
) {
    VSpacer(24.dp)
    HeaderText(stringResource(Res.string.create_wallet_for_advanced_users))
    CellUniversalLawrenceSection {
        val enabled = draft.canEnterHumanEntropy
        RowUniversal(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .then(if (enabled) Modifier else Modifier.alpha(0.4f)),
            onClick = if (enabled) onOpenHumanEntropy else null,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                body_leah(text = stringResource(Res.string.create_wallet_custom_entropy_title))
                VSpacer(4.dp)
                subhead2_grey(text = stringResource(Res.string.create_wallet_custom_entropy_subtitle))
            }
            HSpacer(8.dp)
            Icon(
                modifier = Modifier.size(20.dp),
                painter = painterResource(Res.drawable.ic_arrow_right),
                contentDescription = null,
                tint = ComposeAppTheme.colors.iconSecondary,
            )
        }
    }
    if (!draft.isBip39) {
        InfoText(text = stringResource(Res.string.create_wallet_custom_entropy_bip39_only))
    }
}

@Composable
private fun CreateAccountAdvancedBottomBar(
    uiState: CreateAccountAdvancedUiState,
    actions: CreateAccountAdvancedActions,
) {
    ButtonsGroupWithShade(modifier = Modifier.navigationBarsPadding()) {
        if (uiState.preselectMonero) {
            ButtonPrimaryYellow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                title = stringResource(Res.string.Button_Create),
                enabled = uiState.draft.isPassphraseValid && !uiState.loading && !uiState.isCreated,
                loadingIndicator = uiState.loading,
                onClick = actions.onCreateMoneroClick,
            )
        } else {
            ButtonPrimaryYellow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                title = stringResource(Res.string.Button_Done),
                enabled = uiState.draft.isPassphraseValid,
                onClick = actions.onDoneClick,
            )
        }
    }
}

@Composable
private fun WalletKind.label(long: Boolean): String = when (this) {
    is WalletKind.Mnemonic -> if (long) kind.titleLong else kind.title
    is WalletKind.Shamir -> stringResource(Res.string.ManageAccount_NWordsShamir, size.wordCount)
}

@Composable
private fun MnemonicNumberCell(
    kindTitle: String,
    showMnemonicSizeSelectorDialog: () -> Unit,
) {
    RowUniversal(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalPadding = 0.dp,
        onClick = { showMnemonicSizeSelectorDialog() },
    ) {
        Icon(
            modifier = Modifier.padding(vertical = 12.dp),
            painter = painterResource(Res.drawable.ic_key_20),
            contentDescription = null,
            tint = ComposeAppTheme.colors.iconSecondary,
        )
        B2(
            text = stringResource(Res.string.CreateWallet_Mnemonic),
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.weight(1f))
        subhead1_grey(text = kindTitle)
        Icon(
            modifier = Modifier.padding(start = 4.dp),
            painter = painterResource(Res.drawable.ic_down_arrow_20),
            contentDescription = null,
            tint = ComposeAppTheme.colors.iconSecondary,
        )
    }
}

@Composable
fun PassphraseCell(enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    RowUniversal(
        modifier = Modifier.padding(horizontal = 16.dp),
        onClick = { onCheckedChange(!enabled) },
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_key_phrase_20),
            contentDescription = null,
            tint = ComposeAppTheme.colors.iconSecondary,
        )
        body_leah(
            text = stringResource(Res.string.Passphrase),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 16.dp, end = 8.dp),
        )
        HsSwitch(
            checked = enabled,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Preview
@Composable
private fun CreateAccountAdvancedContentPreview() {
    ComposeAppTheme {
        CreateAccountAdvancedContent(
            uiState = CreateAccountAdvancedUiState(
                draft = CreateAccountAdvancedDraft(
                    sessionId = 1L,
                    name = "Wallet 1",
                    kind = WalletKind.Mnemonic(MnemonicKind.Mnemonic12),
                    language = Language.English,
                    passphraseEnabled = false,
                    passphrase = "",
                    passphraseConfirmation = "",
                ),
                defaultAccountName = "Wallet 1",
                walletKinds = listOf(WalletKind.Mnemonic(MnemonicKind.Mnemonic12)),
                mnemonicLanguages = mnemonicLanguagesOrdered,
                preselectMonero = false,
                passphraseTermsAccepted = false,
                loading = false,
                isCreated = false,
            ),
            actions = previewAdvancedActions(),
        )
    }
}

@Preview
@Composable
private fun CreateAccountAdvancedMoneroPreview() {
    ComposeAppTheme {
        CreateAccountAdvancedContent(
            uiState = CreateAccountAdvancedUiState(
                draft = CreateAccountAdvancedDraft(
                    sessionId = 1L,
                    name = "Monero Wallet",
                    kind = WalletKind.Mnemonic(MnemonicKind.Mnemonic25),
                    language = Language.English,
                    passphraseEnabled = false,
                    passphrase = "",
                    passphraseConfirmation = "",
                ),
                defaultAccountName = "Monero Wallet",
                walletKinds = listOf(WalletKind.Mnemonic(MnemonicKind.Mnemonic25)),
                mnemonicLanguages = mnemonicLanguagesOrdered,
                preselectMonero = true,
                passphraseTermsAccepted = false,
                loading = false,
                isCreated = false,
            ),
            actions = previewAdvancedActions(),
        )
    }
}

private fun previewAdvancedActions() = CreateAccountAdvancedActions(
    onAction = {},
    onNavigateBack = {},
    onDoneClick = {},
    onCreateMoneroClick = {},
    onOpenTerms = {},
    onOpenHumanEntropy = {},
)

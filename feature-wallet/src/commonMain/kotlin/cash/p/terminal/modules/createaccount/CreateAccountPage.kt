package cash.p.terminal.modules.createaccount

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.displayNameStringRes
import cash.p.terminal.modules.coin.overview.ui.Loading
import cash.p.terminal.modules.createaccount.humanentropy.HumanEntropyGatePage
import cash.p.terminal.modules.mnemonic.NonEnglishMnemonicTermsScreen
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.rememberResultLauncher
import cash.p.terminal.navigation.slideFromRight
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import cash.p.terminal.resources.Hud_Text_Created
import cash.p.terminal.resources.ManageAccount_NWords
import cash.p.terminal.resources.ManageAccount_NWordsShamir
import cash.p.terminal.resources.ManageAccount_NWordsShamirWithPassphrase
import cash.p.terminal.resources.ManageAccount_NWordsWithPassphrase
import cash.p.terminal.resources.ManageAccount_Name
import cash.p.terminal.resources.ManageAccounts_CreateNewWallet
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.create_wallet_advanced
import cash.p.terminal.resources.create_wallet_auto_button
import cash.p.terminal.resources.create_wallet_auto_explanation_monero
import cash.p.terminal.resources.create_wallet_auto_explanation_shamir
import cash.p.terminal.resources.create_wallet_auto_title
import cash.p.terminal.resources.create_wallet_n_words_monero
import cash.p.terminal.resources.create_wallet_summary_bip39
import cash.p.terminal.resources.ic_arrow_right
import cash.p.terminal.resources.ic_settings_20
import cash.p.terminal.resources.icon_add_to_wallet_24
import cash.p.terminal.ui.compose.components.FormsInput
import cash.p.terminal.ui_compose.blockClicksBehind
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.ui_compose.components.subhead1_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.data.MnemonicKind
import io.horizontalsystems.hdwalletkit.Language
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import kotlin.reflect.KClass

class CreateAccountPage(val input: Input?) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        if (input?.preselectMonero == true) {
            CreateAccountAdvancedContent(navigation, input)
        } else {
            val viewModel: CreateAdvancedAccountViewModel = koinViewModel(
                viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(CreateAccountPage::class)
            )
            val mnemonicTermsLauncher = navigation.rememberResultLauncher<Boolean> { confirmed ->
                if (confirmed) viewModel.createMnemonicAccount()
            }
            CreateAccountIntroScreen(
                viewModel = viewModel,
                openCreateAdvancedScreen = { navigation.slideFromRight(CreateAccountAdvancedPage(input)) },
                onCreateClick = {
                    if (viewModel.shouldConfirmNonEnglishMnemonic()) {
                        mnemonicTermsLauncher.slideFromRight(NonEnglishMnemonicTermsPage(viewModel.selectedLanguage))
                    } else {
                        viewModel.createMnemonicAccount()
                    }
                },
                onBackClick = navigation::navigateUpSafely,
                onFinish = { navigation.finishCreateAccount(input) },
            )
        }
    }

    data class Input(
        val popOffOnSuccess: KClass<out HSPage>,
        val popOffInclusive: Boolean,
        val preselectMonero: Boolean = false
    )

}

class CreateAccountAdvancedPage(val input: CreateAccountPage.Input?) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        CreateAccountAdvancedContent(navigation, input)
    }
}

class NonEnglishMnemonicTermsPage(val language: Language) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        NonEnglishMnemonicTermsScreen(
            language = language,
            onConfirm = {
                navigation.setResult(this, true)
                navigation.navigateUp()
            },
            onBack = navigation::navigateUp
        )
    }
}

internal fun HSNavigation.finishCreateAccount(input: CreateAccountPage.Input?) {
    removeLastUntil(input?.popOffOnSuccess ?: CreateAccountPage::class, input?.popOffInclusive != false)
}

@Composable
internal fun CreateAccountHudEffects(
    success: Boolean,
    error: String?,
    onFinish: () -> Unit,
    onClearSuccess: () -> Unit,
    onClearError: () -> Unit,
) {
    val currentOnFinish by rememberUpdatedState(onFinish)
    val currentOnClearSuccess by rememberUpdatedState(onClearSuccess)
    val currentOnClearError by rememberUpdatedState(onClearError)
    val hudMessenger = rememberHudMessenger()
    LaunchedEffect(success) {
        if (success) {
            hudMessenger.showSuccess(getString(Res.string.Hud_Text_Created), Res.drawable.icon_add_to_wallet_24)
            delay(300)
            currentOnFinish()
            currentOnClearSuccess()
        }
    }
    LaunchedEffect(error) {
        error?.let { message ->
            hudMessenger.showError(message)
            currentOnClearError()
        }
    }
}

@Composable
internal fun formatBip39PhraseSummary(
    wordsCount: Int,
    language: Language,
    passphraseEnabled: Boolean,
): String {
    val phraseRes = if (passphraseEnabled) {
        Res.string.ManageAccount_NWordsWithPassphrase
    } else {
        Res.string.ManageAccount_NWords
    }
    val phraseLabel = stringResource(phraseRes, wordsCount.toString())
    val languageName = stringResource(language.displayNameStringRes)
    return stringResource(Res.string.create_wallet_summary_bip39, phraseLabel, languageName)
}

@Composable
private fun CreateAccountAdvancedContent(navigation: HSNavigation, input: CreateAccountPage.Input?) {
    val viewModel: CreateAdvancedAccountViewModel = koinViewModel(
        viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(CreateAccountPage::class)
    )
    val passphraseTermsLauncher = navigation.rememberResultLauncher<Boolean> { agreed ->
        if (agreed) viewModel.onAdvancedAction(AdvancedDraftAction.SetPassphraseEnabled(true))
    }
    val mnemonicTermsLauncher = navigation.rememberResultLauncher<Boolean> { confirmed ->
        if (confirmed) viewModel.createMnemonicAccount()
    }

    CreateAccountAdvancedScreen(
        viewModel = viewModel,
        callbacks = CreateAccountAdvancedCallbacks(
            onBackClick = navigation::navigateUpSafely,
            onFinish = { navigation.finishCreateAccount(input) },
            onOpenTerms = {
                passphraseTermsLauncher.slideFromRight(
                    PassphraseTermsPage(
                        screenshotEnabled = true,
                        isShamir = viewModel.advancedDraft?.isShamir ?: viewModel.isShamir,
                    )
                )
            },
            onOpenHumanEntropy = { navigation.slideFromRight(HumanEntropyGatePage(input)) },
            onOpenNonEnglishMnemonicTerms = { language ->
                mnemonicTermsLauncher.slideFromRight(NonEnglishMnemonicTermsPage(language))
            },
        ),
        preselectMonero = input?.preselectMonero == true,
    )
}

@Composable
private fun CreateAccountIntroScreen(
    viewModel: CreateAdvancedAccountViewModel,
    openCreateAdvancedScreen: () -> Unit,
    onCreateClick: () -> Unit,
    onBackClick: () -> Unit,
    onFinish: () -> Unit,
) {
    CreateAccountHudEffects(
        success = viewModel.success != null,
        error = viewModel.error,
        onFinish = onFinish,
        onClearSuccess = viewModel::onSuccessMessageShown,
        onClearError = viewModel::onErrorShown,
    )

    val summary = buildWalletSummary(
        kind = viewModel.selectedKind,
        language = viewModel.displayedLanguage,
        passphraseEnabled = viewModel.passphraseEnabled,
    )

    CreateAccountIntroContent(
        uiState = CreateAccountIntroUiState(
            accountName = viewModel.accountNameInput,
            defaultAccountName = viewModel.defaultAccountName,
            summary = summary,
            explanationRes = autoExplanationRes(viewModel.selectedKind),
            loading = viewModel.loading,
            createEnabled = !viewModel.loading && viewModel.success == null,
        ),
        onNameChange = viewModel::onChangeAccountName,
        onOpenAdvancedClick = openCreateAdvancedScreen,
        onCreateClick = onCreateClick,
        onBackClick = onBackClick,
    )
}

private data class CreateAccountIntroUiState(
    val accountName: String,
    val defaultAccountName: String,
    val summary: String,
    val explanationRes: StringResource,
    val loading: Boolean,
    val createEnabled: Boolean,
)

@Composable
private fun CreateAccountIntroContent(
    uiState: CreateAccountIntroUiState,
    onNameChange: (String) -> Unit,
    onOpenAdvancedClick: () -> Unit,
    onCreateClick: () -> Unit,
    onBackClick: () -> Unit,
) {
    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.ManageAccounts_CreateNewWallet),
                navigationIcon = { HsBackButton(onClick = { if (!uiState.loading) onBackClick() }) },
            )
        },
        bottomBar = {
            CreateAccountAutoBottomBar(
                explanationRes = uiState.explanationRes,
                loading = uiState.loading,
                createEnabled = uiState.createEnabled,
                onCreateClick = onCreateClick,
            )
        },
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                VSpacer(12.dp)
                HeaderText(stringResource(Res.string.ManageAccount_Name))
                FormsInput(
                    singleLine = true,
                    showDeleteButton = true,
                    modifier = Modifier.padding(horizontal = 16.dp),
                    initial = uiState.accountName,
                    pasteEnabled = false,
                    hint = uiState.defaultAccountName,
                    onValueChange = onNameChange,
                )
                VSpacer(32.dp)
                AdvancedSummaryRow(summary = uiState.summary, onClick = onOpenAdvancedClick)
                VSpacer(32.dp)
            }
            if (uiState.loading) {
                Loading(
                    modifier = Modifier
                        .background(color = ComposeAppTheme.colors.backgroundOverlay)
                        .blockClicksBehind(),
                )
            }
        }
    }
}

@Composable
private fun AdvancedSummaryRow(
    summary: String,
    onClick: () -> Unit,
) {
    CellUniversalLawrenceSection {
        RowUniversal(
            modifier = Modifier.padding(horizontal = 16.dp),
            onClick = onClick,
        ) {
            Icon(
                modifier = Modifier.size(24.dp),
                painter = painterResource(Res.drawable.ic_settings_20),
                contentDescription = null,
                tint = ComposeAppTheme.colors.iconSecondary,
            )
            HSpacer(16.dp)
            Column(modifier = Modifier.weight(1f)) {
                body_leah(text = stringResource(Res.string.create_wallet_advanced))
                VSpacer(4.dp)
                subhead2_grey(text = summary)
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
}

@Composable
private fun CreateAccountAutoBottomBar(
    explanationRes: StringResource,
    loading: Boolean,
    createEnabled: Boolean,
    onCreateClick: () -> Unit,
) {
    ButtonsGroupWithShade(modifier = Modifier.navigationBarsPadding()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            subhead1_leah(text = stringResource(Res.string.create_wallet_auto_title))
            VSpacer(4.dp)
            subhead2_grey(text = stringResource(explanationRes))
            VSpacer(16.dp)
            ButtonPrimaryYellow(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.create_wallet_auto_button),
                enabled = createEnabled,
                loadingIndicator = loading,
                onClick = onCreateClick,
            )
        }
    }
}

@Composable
private fun buildWalletSummary(
    kind: WalletKind,
    language: Language,
    passphraseEnabled: Boolean,
): String = when (kind) {
    is WalletKind.Shamir -> {
        val res = if (passphraseEnabled) {
            Res.string.ManageAccount_NWordsShamirWithPassphrase
        } else {
            Res.string.ManageAccount_NWordsShamir
        }
        stringResource(res, kind.size.wordCount)
    }

    is WalletKind.Mnemonic -> if (kind.kind == MnemonicKind.Mnemonic25) {
        stringResource(Res.string.create_wallet_n_words_monero, kind.kind.wordsCount.toString())
    } else {
        formatBip39PhraseSummary(kind.kind.wordsCount, language, passphraseEnabled)
    }
}

private fun autoExplanationRes(kind: WalletKind): StringResource = when (kind) {
    is WalletKind.Shamir -> Res.string.create_wallet_auto_explanation_shamir
    is WalletKind.Mnemonic -> if (kind.kind == MnemonicKind.Mnemonic25) {
        Res.string.create_wallet_auto_explanation_monero
    } else {
        PlatformCreateWalletStrings.autoExplanationBip39
    }
}

@Preview
@Composable
private fun CreateAccountIntroContentPreview() {
    ComposeAppTheme {
        CreateAccountIntroContent(
            uiState = CreateAccountIntroUiState(
                accountName = "Wallet 1",
                defaultAccountName = "Wallet 1",
                summary = "12 words · English",
                explanationRes = Res.string.create_wallet_auto_explanation_shamir,
                loading = false,
                createEnabled = true,
            ),
            onNameChange = {},
            onOpenAdvancedClick = {},
            onCreateClick = {},
            onBackClick = {},
        )
    }
}

package cash.p.terminal.modules.createaccount.humanentropy

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.human_entropy_confirm_counter
import cash.p.terminal.resources.human_entropy_confirm_create_button
import cash.p.terminal.resources.human_entropy_confirm_edit_weak_password
import cash.p.terminal.resources.human_entropy_confirm_items_header
import cash.p.terminal.resources.human_entropy_confirm_mode_physical
import cash.p.terminal.resources.human_entropy_confirm_term_password_dedicated
import cash.p.terminal.resources.human_entropy_confirm_term_password_with_salt
import cash.p.terminal.resources.human_entropy_confirm_term_password_without_salt
import cash.p.terminal.resources.human_entropy_confirm_term_physical_cards_with_replacement
import cash.p.terminal.resources.human_entropy_confirm_term_physical_cards_without_replacement
import cash.p.terminal.resources.human_entropy_confirm_term_physical_coin_dice
import cash.p.terminal.resources.human_entropy_confirm_term_physical_other
import cash.p.terminal.resources.human_entropy_confirm_term_physical_record_all
import cash.p.terminal.resources.human_entropy_confirm_term_physical_record_cards_no_replace
import cash.p.terminal.resources.human_entropy_confirm_term_weak_password
import cash.p.terminal.resources.human_entropy_confirm_title
import cash.p.terminal.resources.human_entropy_confirm_warning
import cash.p.terminal.resources.human_entropy_mode_password_title
import cash.p.terminal.resources.human_entropy_mode_physical_title
import cash.p.terminal.resources.human_entropy_review_continue
import cash.p.terminal.resources.human_entropy_review_history_header
import cash.p.terminal.resources.human_entropy_review_info_note
import cash.p.terminal.resources.human_entropy_review_method
import cash.p.terminal.resources.human_entropy_review_parameters_header
import cash.p.terminal.resources.human_entropy_review_phrase
import cash.p.terminal.resources.human_entropy_review_recorded_outcomes
import cash.p.terminal.resources.human_entropy_review_salt
import cash.p.terminal.resources.human_entropy_review_salt_absent
import cash.p.terminal.resources.human_entropy_review_salt_present
import cash.p.terminal.resources.human_entropy_review_screen_title
import cash.p.terminal.resources.human_entropy_review_title
import cash.p.terminal.resources.human_entropy_review_wallet
import cash.p.terminal.resources.human_entropy_weak_password_title
import cash.p.terminal.resources.ic_arrow_right
import cash.p.terminal.resources.ic_attention_20
import cash.p.terminal.resources.ic_check_24
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.TermsList
import cash.p.terminal.ui_compose.components.TextImportantWarningInline
import cash.p.terminal.ui_compose.components.TitleAndValueCell
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.headline1_leah
import cash.p.terminal.ui_compose.components.subhead1_warning
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.entities.TermItem
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.hdwalletkit.Language
import io.horizontalsystems.hdwalletkit.Mnemonic
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

internal data class HumanEntropyReviewState(
    val uiState: HumanEntropyUiState,
    val mode: HumanEntropyMode,
    val accountName: String,
    val strength: Mnemonic.EntropyStrength,
    val hasPassphrase: Boolean,
    val language: Language,
)

internal data class HumanEntropyConfirmState(
    val uiState: HumanEntropyUiState,
    val mode: HumanEntropyMode,
    val terms: List<String>,
    val isCreating: Boolean,
    val canCreateWallet: Boolean,
    val isSaving: Boolean = false,
)

@Composable
internal fun HumanEntropyReviewScreen(
    state: HumanEntropyReviewState,
    onContinue: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.human_entropy_review_screen_title),
                navigationIcon = { HsBackButton(onClick = onBackClick) },
            )
        },
        bottomBar = {
            ButtonsGroupWithShade(modifier = Modifier.navigationBarsPadding()) {
                ButtonPrimaryYellow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    title = stringResource(Res.string.human_entropy_review_continue),
                    onClick = onContinue,
                )
            }
        },
    ) { paddingValues ->
        ReviewScreenBody(
            state = state,
            modifier = Modifier.padding(paddingValues),
        )
    }
}

@Composable
private fun ReviewScreenBody(
    state: HumanEntropyReviewState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        VSpacer(16.dp)
        ReviewSuccessHeader()
        VSpacer(24.dp)
        HeaderText(stringResource(Res.string.human_entropy_review_parameters_header))
        ReviewParametersCard(state = state)
        if (state.mode == HumanEntropyMode.Physical) {
            VSpacer(24.dp)
            HeaderText(stringResource(Res.string.human_entropy_review_history_header))
            OutcomeHistoryGrid(
                outcomes = state.uiState.entries.map { formatOutcomeForDisplay(state.uiState.source, it) },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        InfoText(stringResource(Res.string.human_entropy_review_info_note))
        VSpacer(32.dp)
    }
}

@Composable
private fun ReviewSuccessHeader() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(ComposeAppTheme.colors.statusSuccess20),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                modifier = Modifier.size(24.dp),
                painter = painterResource(Res.drawable.ic_check_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.statusSuccess,
            )
        }
        VSpacer(12.dp)
        headline1_leah(text = stringResource(Res.string.human_entropy_review_title))
    }
}

@Composable
private fun ReviewParametersCard(state: HumanEntropyReviewState) {
    val methodValue = when (state.mode) {
        HumanEntropyMode.Physical -> formatSourceLabel(state.uiState.source)
        HumanEntropyMode.Password -> stringResource(Res.string.human_entropy_mode_password_title)
    }
    val detailTitle = stringResource(
        when (state.mode) {
            HumanEntropyMode.Physical -> Res.string.human_entropy_review_recorded_outcomes
            HumanEntropyMode.Password -> Res.string.human_entropy_review_salt
        },
    )
    val detailValue = when (state.mode) {
        HumanEntropyMode.Physical -> state.uiState.entries.size.toString()
        HumanEntropyMode.Password -> stringResource(
            if (state.uiState.salt.isNotEmpty()) {
                Res.string.human_entropy_review_salt_present
            } else {
                Res.string.human_entropy_review_salt_absent
            },
        )
    }
    val phraseValue = formatPhraseSummary(
        strength = state.strength,
        hasPassphrase = state.hasPassphrase,
        language = state.language,
    )

    CellUniversalLawrenceSection(
        composableItems = listOf(
            { TitleAndValueCell(stringResource(Res.string.human_entropy_review_wallet), state.accountName) },
            { TitleAndValueCell(stringResource(Res.string.human_entropy_review_method), methodValue) },
            { TitleAndValueCell(detailTitle, detailValue) },
            { TitleAndValueCell(stringResource(Res.string.human_entropy_review_phrase), phraseValue) },
        ),
    )
}

@Composable
internal fun HumanEntropyConfirmScreen(
    state: HumanEntropyConfirmState,
    onToggleTerm: (Int) -> Unit,
    onEditWeakPassword: () -> Unit,
    onCreateClick: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val termItems = state.terms.mapIndexed { index, text ->
        TermItem(
            id = index,
            title = text,
            checked = state.uiState.finalTermsChecked.getOrElse(index) { false },
        )
    }
    val checkedCount = state.uiState.finalTermsChecked.count { it }
    val isWeakPassword = state.mode == HumanEntropyMode.Password && state.uiState.weakPasswordReason != null

    Scaffold(
        modifier = modifier,
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.human_entropy_confirm_title),
                navigationIcon = { HsBackButton(onClick = onBackClick) },
            )
        },
        bottomBar = {
            ConfirmBottomBar(
                checkedCount = checkedCount,
                totalCount = state.terms.size,
                canCreateWallet = state.canCreateWallet,
                isCreating = state.isCreating,
                onCreateClick = onCreateClick,
            )
        },
    ) { paddingValues ->
        ConfirmScreenBody(
            state = state,
            isWeakPassword = isWeakPassword,
            termItems = termItems,
            onToggleTerm = onToggleTerm,
            onEditWeakPassword = onEditWeakPassword,
            modifier = Modifier.padding(paddingValues),
        )
    }
}

@Composable
private fun ConfirmBottomBar(
    checkedCount: Int,
    totalCount: Int,
    canCreateWallet: Boolean,
    isCreating: Boolean,
    onCreateClick: () -> Unit,
) {
    ButtonsGroupWithShade(modifier = Modifier.navigationBarsPadding()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            InfoText(
                text = stringResource(Res.string.human_entropy_confirm_counter, checkedCount, totalCount),
                paddingStart = 16.dp,
                paddingEnd = 16.dp,
                paddingTop = 0.dp,
                paddingBottom = 8.dp,
            )
            ButtonPrimaryYellow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                title = stringResource(Res.string.human_entropy_confirm_create_button),
                enabled = canCreateWallet,
                loadingIndicator = isCreating,
                onClick = onCreateClick,
            )
        }
    }
}

@Composable
private fun ConfirmScreenBody(
    state: HumanEntropyConfirmState,
    isWeakPassword: Boolean,
    termItems: List<TermItem>,
    onToggleTerm: (Int) -> Unit,
    onEditWeakPassword: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val modeHeader = when (state.mode) {
        HumanEntropyMode.Physical -> stringResource(
            Res.string.human_entropy_confirm_mode_physical,
            stringResource(Res.string.human_entropy_mode_physical_title),
            formatSourceLabel(state.uiState.source),
        )

        HumanEntropyMode.Password -> stringResource(Res.string.human_entropy_mode_password_title)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        VSpacer(12.dp)
        HeaderText(modeHeader)
        TextImportantWarningInline(
            modifier = Modifier.padding(horizontal = 16.dp),
            text = stringResource(Res.string.human_entropy_confirm_warning),
        )
        if (isWeakPassword) {
            VSpacer(12.dp)
            EditWeakPasswordRow(
                enabled = !state.isSaving,
                onClick = onEditWeakPassword,
            )
        }
        VSpacer(24.dp)
        HeaderText(stringResource(Res.string.human_entropy_confirm_items_header))
        TermsList(
            terms = termItems,
            onItemClicked = onToggleTerm,
        )
    }
}

@Composable
private fun EditWeakPasswordRow(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    CellUniversalLawrenceSection {
        RowUniversal(
            modifier = Modifier
                .then(if (enabled) Modifier else Modifier.alpha(0.4f))
                .padding(horizontal = 16.dp),
            onClick = if (enabled) onClick else null,
            enabled = enabled,
        ) {
            Icon(
                modifier = Modifier.size(20.dp),
                painter = painterResource(Res.drawable.ic_attention_20),
                contentDescription = null,
                tint = ComposeAppTheme.colors.statusWarning,
            )
            HSpacer(12.dp)
            Column(modifier = Modifier.weight(1f)) {
                subhead1_warning(text = stringResource(Res.string.human_entropy_weak_password_title))
                VSpacer(4.dp)
                subhead2_grey(text = stringResource(Res.string.human_entropy_confirm_edit_weak_password))
            }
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
internal fun buildFinalConfirmTerms(
    mode: HumanEntropyMode,
    source: HumanEntropySource,
    hasSalt: Boolean,
    isWeakPassword: Boolean,
): List<String> = when (mode) {
    HumanEntropyMode.Physical -> {
        val procedureRes = when (source) {
            is HumanEntropySource.Cards -> if (source.withReplacement) {
                Res.string.human_entropy_confirm_term_physical_cards_with_replacement
            } else {
                Res.string.human_entropy_confirm_term_physical_cards_without_replacement
            }

            is HumanEntropySource.Other -> Res.string.human_entropy_confirm_term_physical_other
            else -> Res.string.human_entropy_confirm_term_physical_coin_dice
        }
        val recordRes = if (source is HumanEntropySource.Cards && !source.withReplacement) {
            Res.string.human_entropy_confirm_term_physical_record_cards_no_replace
        } else {
            Res.string.human_entropy_confirm_term_physical_record_all
        }
        listOf(stringResource(procedureRes), stringResource(recordRes))
    }

    HumanEntropyMode.Password -> buildList {
        add(stringResource(Res.string.human_entropy_confirm_term_password_dedicated))
        add(
            stringResource(
                if (hasSalt) {
                    Res.string.human_entropy_confirm_term_password_with_salt
                } else {
                    Res.string.human_entropy_confirm_term_password_without_salt
                },
            ),
        )
        if (isWeakPassword) {
            add(stringResource(Res.string.human_entropy_confirm_term_weak_password))
        }
    }
}

@Preview
@Composable
private fun HumanEntropyReviewPhysicalPreview() {
    ComposeAppTheme {
        HumanEntropyReviewScreen(
            state = HumanEntropyReviewState(
                uiState = HumanEntropyUiState(
                    selectedMode = HumanEntropyMode.Physical,
                    source = HumanEntropySource.DieD6,
                    entries = listOf(0, 4, 2, 5, 1, 3),
                ),
                mode = HumanEntropyMode.Physical,
                accountName = "Wallet 1",
                strength = Mnemonic.EntropyStrength.Default,
                hasPassphrase = false,
                language = Language.English,
            ),
            onContinue = {},
            onBackClick = {},
        )
    }
}

@Preview
@Composable
private fun HumanEntropyReviewPasswordPreview() {
    ComposeAppTheme {
        HumanEntropyReviewScreen(
            state = HumanEntropyReviewState(
                uiState = HumanEntropyUiState(
                    selectedMode = HumanEntropyMode.Password,
                    salt = "sample-salt",
                ),
                mode = HumanEntropyMode.Password,
                accountName = "Wallet 2",
                strength = Mnemonic.EntropyStrength.VeryHigh,
                hasPassphrase = true,
                language = Language.English,
            ),
            onContinue = {},
            onBackClick = {},
        )
    }
}

@Preview
@Composable
private fun HumanEntropyConfirmNormalPreview() {
    ComposeAppTheme {
        val terms = buildFinalConfirmTerms(
            mode = HumanEntropyMode.Physical,
            source = HumanEntropySource.DieD6,
            hasSalt = false,
            isWeakPassword = false,
        )
        HumanEntropyConfirmScreen(
            state = HumanEntropyConfirmState(
                uiState = HumanEntropyUiState(
                    selectedMode = HumanEntropyMode.Physical,
                    source = HumanEntropySource.DieD6,
                    finalTermsChecked = listOf(true, false),
                ),
                mode = HumanEntropyMode.Physical,
                terms = terms,
                isCreating = false,
                canCreateWallet = false,
            ),
            onToggleTerm = {},
            onEditWeakPassword = {},
            onCreateClick = {},
            onBackClick = {},
        )
    }
}

@Preview
@Composable
private fun HumanEntropyConfirmStrongPasswordPreview() {
    ComposeAppTheme {
        val terms = buildFinalConfirmTerms(
            mode = HumanEntropyMode.Password,
            source = HumanEntropySource.DieD6,
            hasSalt = false,
            isWeakPassword = false,
        )
        HumanEntropyConfirmScreen(
            state = HumanEntropyConfirmState(
                uiState = HumanEntropyUiState(
                    selectedMode = HumanEntropyMode.Password,
                    finalTermsChecked = listOf(false, false),
                ),
                mode = HumanEntropyMode.Password,
                terms = terms,
                isCreating = false,
                canCreateWallet = false,
            ),
            onToggleTerm = {},
            onEditWeakPassword = {},
            onCreateClick = {},
            onBackClick = {},
        )
    }
}

@Preview
@Composable
private fun HumanEntropyConfirmWeakPasswordPreview() {
    ComposeAppTheme {
        val terms = buildFinalConfirmTerms(
            mode = HumanEntropyMode.Password,
            source = HumanEntropySource.DieD6,
            hasSalt = true,
            isWeakPassword = true,
        )
        HumanEntropyConfirmScreen(
            state = HumanEntropyConfirmState(
                uiState = HumanEntropyUiState(
                    selectedMode = HumanEntropyMode.Password,
                    salt = "sample-salt",
                    weakPasswordReason = WeakPasswordReason.TooShort,
                    finalTermsChecked = listOf(true, true, true),
                ),
                mode = HumanEntropyMode.Password,
                terms = terms,
                isCreating = false,
                canCreateWallet = true,
            ),
            onToggleTerm = {},
            onEditWeakPassword = {},
            onCreateClick = {},
            onBackClick = {},
        )
    }
}

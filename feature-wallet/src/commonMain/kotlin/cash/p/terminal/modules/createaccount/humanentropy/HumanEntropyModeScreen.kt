package cash.p.terminal.modules.createaccount.humanentropy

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.human_entropy_mode_header
import cash.p.terminal.resources.human_entropy_mode_password_subtitle
import cash.p.terminal.resources.human_entropy_mode_password_title
import cash.p.terminal.resources.human_entropy_mode_physical_subtitle
import cash.p.terminal.resources.human_entropy_mode_physical_title
import cash.p.terminal.resources.human_entropy_mode_return_auto
import cash.p.terminal.resources.human_entropy_mode_title
import cash.p.terminal.resources.human_entropy_terms_intro
import cash.p.terminal.resources.human_entropy_terms_password_1
import cash.p.terminal.resources.human_entropy_terms_password_2
import cash.p.terminal.resources.human_entropy_terms_password_3
import cash.p.terminal.resources.human_entropy_terms_password_continue
import cash.p.terminal.resources.human_entropy_terms_physical_1
import cash.p.terminal.resources.human_entropy_terms_physical_2
import cash.p.terminal.resources.human_entropy_terms_physical_3
import cash.p.terminal.resources.human_entropy_terms_physical_continue
import cash.p.terminal.resources.ic_arrow_right
import cash.p.terminal.resources.ic_dice_20
import cash.p.terminal.resources.ic_key_20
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
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.entities.TermItem
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private data class ModeOptionItem(
    val mode: HumanEntropyMode,
    val icon: DrawableResource,
    val title: String,
    val subtitle: String,
)

@Composable
internal fun HumanEntropyModeScreen(
    onSelectMode: (HumanEntropyMode) -> Unit,
    onReturnToAuto: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.human_entropy_mode_title),
                navigationIcon = { HsBackButton(onClick = onBackClick) },
            )
        },
        bottomBar = {
            ButtonsGroupWithShade(modifier = Modifier.navigationBarsPadding()) {
                ButtonPrimaryYellow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    title = stringResource(Res.string.human_entropy_mode_return_auto),
                    onClick = onReturnToAuto,
                )
            }
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState()),
        ) {
            VSpacer(12.dp)
            HeaderText(stringResource(Res.string.human_entropy_mode_header))
            ModeOptionsCard(onSelectMode = onSelectMode)
            VSpacer(32.dp)
        }
    }
}

@Composable
private fun ModeOptionsCard(onSelectMode: (HumanEntropyMode) -> Unit) {
    val options = listOf(
        ModeOptionItem(
            mode = HumanEntropyMode.Physical,
            icon = Res.drawable.ic_dice_20,
            title = stringResource(Res.string.human_entropy_mode_physical_title),
            subtitle = stringResource(Res.string.human_entropy_mode_physical_subtitle),
        ),
        ModeOptionItem(
            mode = HumanEntropyMode.Password,
            icon = Res.drawable.ic_key_20,
            title = stringResource(Res.string.human_entropy_mode_password_title),
            subtitle = stringResource(Res.string.human_entropy_mode_password_subtitle),
        ),
    )

    CellUniversalLawrenceSection(items = options) { option ->
        RowUniversal(
            modifier = Modifier.padding(horizontal = 16.dp),
            onClick = { onSelectMode(option.mode) },
        ) {
            Icon(
                modifier = Modifier.size(24.dp),
                painter = painterResource(option.icon),
                contentDescription = null,
                tint = ComposeAppTheme.colors.iconSecondary,
            )
            HSpacer(16.dp)
            Column(modifier = Modifier.weight(1f)) {
                body_leah(text = option.title)
                VSpacer(4.dp)
                subhead2_grey(text = option.subtitle)
            }
            HSpacer(12.dp)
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
internal fun HumanEntropyModeTermsScreen(
    mode: HumanEntropyMode,
    checkedStates: List<Boolean>,
    allChecked: Boolean,
    onToggleTerm: (Int) -> Unit,
    onContinue: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statements = modeTermStatements(mode)
    val termItems = statements.mapIndexed { index, text ->
        TermItem(
            id = index,
            title = text,
            checked = checkedStates.getOrElse(index) { false },
        )
    }

    Scaffold(
        modifier = modifier,
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(modeTitleRes(mode)),
                navigationIcon = { HsBackButton(onClick = onBackClick) },
            )
        },
        bottomBar = {
            ButtonsGroupWithShade(modifier = Modifier.navigationBarsPadding()) {
                ButtonPrimaryYellow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    title = stringResource(modeTermsContinueRes(mode)),
                    enabled = allChecked,
                    onClick = onContinue,
                )
            }
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState()),
        ) {
            InfoText(stringResource(Res.string.human_entropy_terms_intro))
            TermsList(
                terms = termItems,
                onItemClicked = onToggleTerm,
            )
        }
    }
}

internal fun modeTermCount(mode: HumanEntropyMode): Int = when (mode) {
    HumanEntropyMode.Physical -> 3
    HumanEntropyMode.Password -> 3
}

@Composable
internal fun modeTermStatements(mode: HumanEntropyMode): List<String> = when (mode) {
    HumanEntropyMode.Physical -> listOf(
        stringResource(Res.string.human_entropy_terms_physical_1),
        stringResource(Res.string.human_entropy_terms_physical_2),
        stringResource(Res.string.human_entropy_terms_physical_3),
    )

    HumanEntropyMode.Password -> listOf(
        stringResource(Res.string.human_entropy_terms_password_1),
        stringResource(Res.string.human_entropy_terms_password_2),
        stringResource(Res.string.human_entropy_terms_password_3),
    )
}

private fun modeTitleRes(mode: HumanEntropyMode) = when (mode) {
    HumanEntropyMode.Physical -> Res.string.human_entropy_mode_physical_title
    HumanEntropyMode.Password -> Res.string.human_entropy_mode_password_title
}

private fun modeTermsContinueRes(mode: HumanEntropyMode) = when (mode) {
    HumanEntropyMode.Physical -> Res.string.human_entropy_terms_physical_continue
    HumanEntropyMode.Password -> Res.string.human_entropy_terms_password_continue
}

@Preview
@Composable
private fun HumanEntropyModeScreenPreview() {
    ComposeAppTheme {
        HumanEntropyModeScreen(
            onSelectMode = {},
            onReturnToAuto = {},
            onBackClick = {},
        )
    }
}

@Preview
@Composable
private fun HumanEntropyModeTermsPhysicalPreview() {
    ComposeAppTheme {
        HumanEntropyModeTermsScreen(
            mode = HumanEntropyMode.Physical,
            checkedStates = listOf(true, false, false),
            allChecked = false,
            onToggleTerm = {},
            onContinue = {},
            onBackClick = {},
        )
    }
}

@Preview
@Composable
private fun HumanEntropyModeTermsPasswordPreview() {
    ComposeAppTheme {
        HumanEntropyModeTermsScreen(
            mode = HumanEntropyMode.Password,
            checkedStates = listOf(true, true, true),
            allChecked = true,
            onToggleTerm = {},
            onContinue = {},
            onBackClick = {},
        )
    }
}

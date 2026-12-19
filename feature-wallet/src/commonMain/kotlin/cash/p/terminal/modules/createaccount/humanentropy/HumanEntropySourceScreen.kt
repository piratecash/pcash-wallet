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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.human_entropy_mode_physical_title
import cash.p.terminal.resources.human_entropy_source_cards_subtitle
import cash.p.terminal.resources.human_entropy_source_cards_title
import cash.p.terminal.resources.human_entropy_source_coin_subtitle
import cash.p.terminal.resources.human_entropy_source_coin_title
import cash.p.terminal.resources.human_entropy_source_deck_36_subtitle
import cash.p.terminal.resources.human_entropy_source_deck_36_title
import cash.p.terminal.resources.human_entropy_source_deck_52_subtitle
import cash.p.terminal.resources.human_entropy_source_deck_52_title
import cash.p.terminal.resources.human_entropy_source_deck_size_label
import cash.p.terminal.resources.human_entropy_source_dice_subtitle
import cash.p.terminal.resources.human_entropy_source_dice_title
import cash.p.terminal.resources.human_entropy_source_die_custom_subtitle
import cash.p.terminal.resources.human_entropy_source_die_custom_title
import cash.p.terminal.resources.human_entropy_source_die_d16_short
import cash.p.terminal.resources.human_entropy_source_die_d16_subtitle
import cash.p.terminal.resources.human_entropy_source_die_d16_title
import cash.p.terminal.resources.human_entropy_source_die_d6_short
import cash.p.terminal.resources.human_entropy_source_die_d6_subtitle
import cash.p.terminal.resources.human_entropy_source_die_d6_title
import cash.p.terminal.resources.human_entropy_source_die_type_label
import cash.p.terminal.resources.human_entropy_source_header
import cash.p.terminal.resources.human_entropy_source_note_cards_with_replacement
import cash.p.terminal.resources.human_entropy_source_note_cards_without_replacement
import cash.p.terminal.resources.human_entropy_source_note_coin
import cash.p.terminal.resources.human_entropy_source_note_custom_die
import cash.p.terminal.resources.human_entropy_source_note_d16
import cash.p.terminal.resources.human_entropy_source_note_d6
import cash.p.terminal.resources.human_entropy_source_note_other
import cash.p.terminal.resources.human_entropy_source_other_subtitle
import cash.p.terminal.resources.human_entropy_source_other_title
import cash.p.terminal.resources.human_entropy_source_outcomes_label
import cash.p.terminal.resources.human_entropy_source_parameters_header
import cash.p.terminal.resources.human_entropy_source_radix_range_error
import cash.p.terminal.resources.human_entropy_source_radix_range_hint
import cash.p.terminal.resources.human_entropy_source_replacement_label
import cash.p.terminal.resources.human_entropy_source_sides_label
import cash.p.terminal.resources.human_entropy_source_start
import cash.p.terminal.resources.human_entropy_source_unreachable_note
import cash.p.terminal.resources.human_entropy_source_with_replacement_subtitle
import cash.p.terminal.resources.human_entropy_source_with_replacement_title
import cash.p.terminal.resources.human_entropy_source_without_replacement_subtitle
import cash.p.terminal.resources.human_entropy_source_without_replacement_title
import cash.p.terminal.resources.ic_cards_20
import cash.p.terminal.resources.ic_coin_20
import cash.p.terminal.resources.ic_dice_20
import cash.p.terminal.resources.ic_down_arrow_20
import cash.p.terminal.resources.ic_edit_20
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.AppSelectorDialog
import cash.p.terminal.ui_compose.components.AppSelectorItem
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.HsRadioButton
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.InputField
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead1_grey
import cash.p.terminal.ui_compose.components.subhead1_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.hdwalletkit.Mnemonic
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private data class SourceOptionItem(
    val category: SourceCategory,
    val icon: DrawableResource,
    val title: String,
    val subtitle: String,
)

private enum class SourceDialogType {
    DieType,
    DeckSize,
    CardReplacement,
}

@Composable
internal fun HumanEntropySourceScreen(
    uiState: HumanEntropyUiState,
    strength: Mnemonic.EntropyStrength,
    onAction: (SourceConfigAction) -> Unit,
    onStartCollect: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeDialog by remember { mutableStateOf<SourceDialogType?>(null) }
    val minRequired = remember(uiState.source, strength) {
        HumanEntropyConverter.minRequiredOutcomes(uiState.source, strength.entropyLength)
    }

    Scaffold(
        modifier = modifier,
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.human_entropy_mode_physical_title),
                navigationIcon = { HsBackButton(onClick = onBackClick) },
            )
        },
        bottomBar = {
            ButtonsGroupWithShade(modifier = Modifier.navigationBarsPadding()) {
                ButtonPrimaryYellow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    title = stringResource(Res.string.human_entropy_source_start),
                    enabled = uiState.canStartCollect(strength),
                    onClick = onStartCollect,
                )
            }
        },
    ) { paddingValues ->
        SourceScreenBody(
            uiState = uiState,
            minRequired = minRequired,
            onAction = onAction,
            onOpenDialog = { activeDialog = it },
            modifier = Modifier.padding(paddingValues),
        )
    }

    activeDialog?.let { dialogType ->
        SourceParameterDialogs(
            dialogType = dialogType,
            uiState = uiState,
            onAction = onAction,
            onDismiss = { activeDialog = null },
        )
    }
}

@Composable
private fun SourceScreenBody(
    uiState: HumanEntropyUiState,
    minRequired: Int?,
    onAction: (SourceConfigAction) -> Unit,
    onOpenDialog: (SourceDialogType) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        VSpacer(12.dp)
        HeaderText(stringResource(Res.string.human_entropy_source_header))
        SourceCategoryCard(
            selectedCategory = uiState.sourceCategory,
            onSelectCategory = { onAction(SourceConfigAction.SelectCategory(it)) },
        )
        if (uiState.sourceCategory != SourceCategory.Coin) {
            VSpacer(24.dp)
            HeaderText(stringResource(Res.string.human_entropy_source_parameters_header))
            SourceParametersBlock(
                uiState = uiState,
                onAction = onAction,
                onOpenDialog = onOpenDialog,
            )
        }
        InfoText(sourceGuidanceNote(source = uiState.source, minRequired = minRequired))
        if (uiState.acceptedTerms.isNotEmpty()) {
            VSpacer(12.dp)
            AcceptedTermsAccordion(terms = uiState.acceptedTerms)
        }
        VSpacer(32.dp)
    }
}

@Composable
private fun SourceCategoryCard(
    selectedCategory: SourceCategory,
    onSelectCategory: (SourceCategory) -> Unit,
) {
    val options = listOf(
        SourceOptionItem(
            category = SourceCategory.Coin,
            icon = Res.drawable.ic_coin_20,
            title = stringResource(Res.string.human_entropy_source_coin_title),
            subtitle = stringResource(Res.string.human_entropy_source_coin_subtitle),
        ),
        SourceOptionItem(
            category = SourceCategory.Dice,
            icon = Res.drawable.ic_dice_20,
            title = stringResource(Res.string.human_entropy_source_dice_title),
            subtitle = stringResource(Res.string.human_entropy_source_dice_subtitle),
        ),
        SourceOptionItem(
            category = SourceCategory.Cards,
            icon = Res.drawable.ic_cards_20,
            title = stringResource(Res.string.human_entropy_source_cards_title),
            subtitle = stringResource(Res.string.human_entropy_source_cards_subtitle),
        ),
        SourceOptionItem(
            category = SourceCategory.Other,
            icon = Res.drawable.ic_edit_20,
            title = stringResource(Res.string.human_entropy_source_other_title),
            subtitle = stringResource(Res.string.human_entropy_source_other_subtitle),
        ),
    )

    CellUniversalLawrenceSection(items = options) { option ->
        SourceCategoryRow(
            option = option,
            selected = option.category == selectedCategory,
            onSelect = { onSelectCategory(option.category) },
        )
    }
}

@Composable
private fun SourceCategoryRow(
    option: SourceOptionItem,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    RowUniversal(
        modifier = Modifier.padding(horizontal = 16.dp),
        onClick = onSelect,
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
        HsRadioButton(selected = selected, onClick = onSelect)
    }
}

@Composable
private fun SourceParametersBlock(
    uiState: HumanEntropyUiState,
    onAction: (SourceConfigAction) -> Unit,
    onOpenDialog: (SourceDialogType) -> Unit,
) {
    Column {
        when (uiState.sourceCategory) {
            SourceCategory.Dice -> {
                CellUniversalLawrenceSection {
                    SelectorParameterRow(
                        label = stringResource(Res.string.human_entropy_source_die_type_label),
                        value = dieTypeValueLabel(uiState.lastDieType),
                        onClick = { onOpenDialog(SourceDialogType.DieType) },
                    )
                }
                if (uiState.lastDieType == DieType.Custom) {
                    VSpacer(12.dp)
                    CustomRadixInputBlock(
                        label = stringResource(Res.string.human_entropy_source_sides_label),
                        value = uiState.customRadixInput,
                        isValid = uiState.customRadixValid,
                        onValueChange = { onAction(SourceConfigAction.SetCustomRadix(it)) },
                    )
                }
            }

            SourceCategory.Cards -> CardsParametersCard(
                source = uiState.source as? HumanEntropySource.Cards,
                onOpenDialog = onOpenDialog,
            )

            SourceCategory.Other -> {
                CustomRadixInputBlock(
                    label = stringResource(Res.string.human_entropy_source_outcomes_label),
                    value = uiState.customRadixInput,
                    isValid = uiState.customRadixValid,
                    onValueChange = { onAction(SourceConfigAction.SetCustomRadix(it)) },
                )
            }

            SourceCategory.Coin -> Unit
        }
    }
}

@Composable
private fun CardsParametersCard(
    source: HumanEntropySource.Cards?,
    onOpenDialog: (SourceDialogType) -> Unit,
) {
    val deckSize = source?.deckSize ?: CardDeckSize.Deck52
    val withReplacement = source?.withReplacement ?: true
    CellUniversalLawrenceSection(
        composableItems = listOf(
            {
                SelectorParameterRow(
                    label = stringResource(Res.string.human_entropy_source_deck_size_label),
                    value = stringResource(
                        if (deckSize == CardDeckSize.Deck36) {
                            Res.string.human_entropy_source_deck_36_title
                        } else {
                            Res.string.human_entropy_source_deck_52_title
                        },
                    ),
                    onClick = { onOpenDialog(SourceDialogType.DeckSize) },
                )
            },
            {
                SelectorParameterRow(
                    label = stringResource(Res.string.human_entropy_source_replacement_label),
                    value = stringResource(
                        if (withReplacement) {
                            Res.string.human_entropy_source_with_replacement_title
                        } else {
                            Res.string.human_entropy_source_without_replacement_title
                        },
                    ),
                    onClick = { onOpenDialog(SourceDialogType.CardReplacement) },
                )
            },
        ),
    )
}

@Composable
private fun SelectorParameterRow(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    RowUniversal(
        modifier = Modifier.padding(horizontal = 16.dp),
        onClick = onClick,
    ) {
        subhead1_leah(
            text = label,
            modifier = Modifier.weight(1f),
        )
        HSpacer(12.dp)
        subhead1_grey(text = value)
        HSpacer(6.dp)
        Icon(
            modifier = Modifier.size(20.dp),
            painter = painterResource(Res.drawable.ic_down_arrow_20),
            contentDescription = null,
            tint = ComposeAppTheme.colors.iconSecondary,
        )
    }
}

@Composable
private fun CustomRadixInputBlock(
    label: String,
    value: String,
    isValid: Boolean,
    onValueChange: (String) -> Unit,
) {
    Column {
        HeaderText(label)
        InputField(
            value = value,
            onValueChange = onValueChange,
            placeholderText = stringResource(Res.string.human_entropy_source_radix_range_hint),
            modifier = Modifier.padding(horizontal = 16.dp),
            keyboardType = KeyboardType.Number,
        )
        InfoText(
            stringResource(
                if (isValid) {
                    Res.string.human_entropy_source_radix_range_hint
                } else {
                    Res.string.human_entropy_source_radix_range_error
                },
            ),
        )
    }
}

@Composable
private fun SourceParameterDialogs(
    dialogType: SourceDialogType,
    uiState: HumanEntropyUiState,
    onAction: (SourceConfigAction) -> Unit,
    onDismiss: () -> Unit,
) {
    when (dialogType) {
        SourceDialogType.DieType -> DieTypeSelectorDialog(
            selected = uiState.lastDieType,
            onSelect = { onAction(SourceConfigAction.SelectDieType(it)) },
            onDismiss = onDismiss,
        )

        SourceDialogType.DeckSize -> DeckSizeSelectorDialog(
            selected = (uiState.source as? HumanEntropySource.Cards)?.deckSize ?: CardDeckSize.Deck52,
            onSelect = { onAction(SourceConfigAction.SelectDeckSize(it)) },
            onDismiss = onDismiss,
        )

        SourceDialogType.CardReplacement -> CardReplacementSelectorDialog(
            withReplacement = (uiState.source as? HumanEntropySource.Cards)?.withReplacement ?: true,
            onSelect = { onAction(SourceConfigAction.SelectReplacement(it)) },
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun DieTypeSelectorDialog(
    selected: DieType,
    onSelect: (DieType) -> Unit,
    onDismiss: () -> Unit,
) {
    AppSelectorDialog(
        title = stringResource(Res.string.human_entropy_source_die_type_label),
        items = listOf(
            AppSelectorItem(
                title = stringResource(Res.string.human_entropy_source_die_d6_title),
                selected = selected == DieType.D6,
                item = DieType.D6,
                subtitle = stringResource(Res.string.human_entropy_source_die_d6_subtitle),
            ),
            AppSelectorItem(
                title = stringResource(Res.string.human_entropy_source_die_d16_title),
                selected = selected == DieType.D16,
                item = DieType.D16,
                subtitle = stringResource(Res.string.human_entropy_source_die_d16_subtitle),
            ),
            AppSelectorItem(
                title = stringResource(Res.string.human_entropy_source_die_custom_title),
                selected = selected == DieType.Custom,
                item = DieType.Custom,
                subtitle = stringResource(Res.string.human_entropy_source_die_custom_subtitle),
            ),
        ),
        onSelect = onSelect,
        onDismiss = onDismiss,
    )
}

@Composable
private fun DeckSizeSelectorDialog(
    selected: CardDeckSize,
    onSelect: (CardDeckSize) -> Unit,
    onDismiss: () -> Unit,
) {
    AppSelectorDialog(
        title = stringResource(Res.string.human_entropy_source_deck_size_label),
        items = listOf(
            AppSelectorItem(
                title = stringResource(Res.string.human_entropy_source_deck_36_title),
                selected = selected == CardDeckSize.Deck36,
                item = CardDeckSize.Deck36,
                subtitle = stringResource(Res.string.human_entropy_source_deck_36_subtitle),
            ),
            AppSelectorItem(
                title = stringResource(Res.string.human_entropy_source_deck_52_title),
                selected = selected == CardDeckSize.Deck52,
                item = CardDeckSize.Deck52,
                subtitle = stringResource(Res.string.human_entropy_source_deck_52_subtitle),
            ),
        ),
        onSelect = onSelect,
        onDismiss = onDismiss,
    )
}

@Composable
private fun CardReplacementSelectorDialog(
    withReplacement: Boolean,
    onSelect: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    AppSelectorDialog(
        title = stringResource(Res.string.human_entropy_source_replacement_label),
        items = listOf(
            AppSelectorItem(
                title = stringResource(Res.string.human_entropy_source_with_replacement_title),
                selected = withReplacement,
                item = true,
                subtitle = stringResource(Res.string.human_entropy_source_with_replacement_subtitle),
            ),
            AppSelectorItem(
                title = stringResource(Res.string.human_entropy_source_without_replacement_title),
                selected = !withReplacement,
                item = false,
                subtitle = stringResource(Res.string.human_entropy_source_without_replacement_subtitle),
            ),
        ),
        onSelect = onSelect,
        onDismiss = onDismiss,
    )
}

@Composable
private fun dieTypeValueLabel(dieType: DieType): String = when (dieType) {
    DieType.D6 -> stringResource(Res.string.human_entropy_source_die_d6_short)
    DieType.D16 -> stringResource(Res.string.human_entropy_source_die_d16_short)
    DieType.Custom -> stringResource(Res.string.human_entropy_source_die_custom_title)
}

@Composable
private fun sourceGuidanceNote(
    source: HumanEntropySource,
    minRequired: Int?,
): String {
    if (minRequired == null) {
        return stringResource(Res.string.human_entropy_source_unreachable_note)
    }
    val res = when (source) {
        HumanEntropySource.Coin -> Res.string.human_entropy_source_note_coin
        HumanEntropySource.DieD6 -> Res.string.human_entropy_source_note_d6
        HumanEntropySource.DieD16 -> Res.string.human_entropy_source_note_d16
        is HumanEntropySource.CustomDie -> Res.string.human_entropy_source_note_custom_die
        is HumanEntropySource.Cards -> if (source.withReplacement) {
            Res.string.human_entropy_source_note_cards_with_replacement
        } else {
            Res.string.human_entropy_source_note_cards_without_replacement
        }

        is HumanEntropySource.Other -> Res.string.human_entropy_source_note_other
    }
    return stringResource(res)
}

@Preview
@Composable
private fun HumanEntropySourceScreenPreview() {
    ComposeAppTheme {
        HumanEntropySourceScreen(
            uiState = HumanEntropyUiState(
                source = HumanEntropySource.CustomDie(10),
                lastDieType = DieType.Custom,
                customRadixInput = "10",
                acceptedTerms = listOf(
                    "I understand the risk of losing funds.",
                    "I use a physical source with equally likely outcomes.",
                ),
            ),
            strength = Mnemonic.EntropyStrength.Default,
            onAction = {},
            onStartCollect = {},
            onBackClick = {},
        )
    }
}

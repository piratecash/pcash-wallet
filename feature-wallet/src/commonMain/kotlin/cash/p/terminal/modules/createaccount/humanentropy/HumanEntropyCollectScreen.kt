@file:OptIn(ExperimentalFoundationApi::class)

package cash.p.terminal.modules.createaccount.humanentropy

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventState
import cash.p.terminal.resources.ManageAccount_NWords
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.human_entropy_card_rank_ace
import cash.p.terminal.resources.human_entropy_card_rank_jack
import cash.p.terminal.resources.human_entropy_card_rank_king
import cash.p.terminal.resources.human_entropy_card_rank_queen
import cash.p.terminal.resources.human_entropy_card_suit_clubs
import cash.p.terminal.resources.human_entropy_card_suit_diamonds
import cash.p.terminal.resources.human_entropy_card_suit_hearts
import cash.p.terminal.resources.human_entropy_card_suit_spades
import cash.p.terminal.resources.human_entropy_coin_heads
import cash.p.terminal.resources.human_entropy_coin_tails
import cash.p.terminal.resources.human_entropy_collect_add_number
import cash.p.terminal.resources.human_entropy_collect_add_value
import cash.p.terminal.resources.human_entropy_collect_cards_header
import cash.p.terminal.resources.human_entropy_collect_check
import cash.p.terminal.resources.human_entropy_collect_history_empty
import cash.p.terminal.resources.human_entropy_collect_history_header
import cash.p.terminal.resources.human_entropy_collect_history_last
import cash.p.terminal.resources.human_entropy_collect_history_progress
import cash.p.terminal.resources.human_entropy_collect_numeric_range_hint
import cash.p.terminal.resources.human_entropy_collect_prompt_card_rank
import cash.p.terminal.resources.human_entropy_collect_prompt_card_suit
import cash.p.terminal.resources.human_entropy_collect_prompt_card_suit_for_rank
import cash.p.terminal.resources.human_entropy_collect_prompt_coin
import cash.p.terminal.resources.human_entropy_collect_prompt_default
import cash.p.terminal.resources.human_entropy_collect_prompt_numeric_range
import cash.p.terminal.resources.human_entropy_collect_reset_confirm
import cash.p.terminal.resources.human_entropy_collect_reset_keep
import cash.p.terminal.resources.human_entropy_collect_reset_message
import cash.p.terminal.resources.human_entropy_collect_reset_title
import cash.p.terminal.resources.human_entropy_collect_restart
import cash.p.terminal.resources.human_entropy_collect_status_cards_first
import cash.p.terminal.resources.human_entropy_collect_status_cards_next_no_replace
import cash.p.terminal.resources.human_entropy_collect_status_cards_next_replace
import cash.p.terminal.resources.human_entropy_collect_status_deck_exhausted
import cash.p.terminal.resources.human_entropy_collect_status_extra_outcome
import cash.p.terminal.resources.human_entropy_collect_status_in_progress
import cash.p.terminal.resources.human_entropy_collect_status_ready
import cash.p.terminal.resources.human_entropy_collect_target_exact
import cash.p.terminal.resources.human_entropy_collect_target_header
import cash.p.terminal.resources.human_entropy_collect_target_min
import cash.p.terminal.resources.human_entropy_collect_title
import cash.p.terminal.resources.human_entropy_collect_undo
import cash.p.terminal.resources.human_entropy_source_with_replacement_title
import cash.p.terminal.resources.human_entropy_source_without_replacement_title
import cash.p.terminal.resources.ic_attention_24
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonSecondary
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.InputField
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.plateBackground
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.ui.dialogs.ConfirmationDialog
import io.horizontalsystems.core.ui.dialogs.ConfirmationDialogBottomSheet
import io.horizontalsystems.hdwalletkit.Mnemonic
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private const val COLLECT_LIST_END_INDEX = 3

/** The bottom bar shade overlaps the list by this much. */
private val LIST_BOTTOM_GAP = 24.dp

/** A focused field inside a sticky header counts as hidden under it, so the list would scroll away to reveal it. */
private object KeepScrollPosition : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

private val HumanEntropySource.usesNumberField: Boolean
    get() = usesCustomRadix && radix > 16

@Composable
internal fun HumanEntropyCollectScreen(
    uiState: HumanEntropyUiState,
    strength: Mnemonic.EntropyStrength,
    onAction: (CollectInputAction) -> Unit,
    onReviewClick: () -> Unit,
    onConfirmReset: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showResetDialog by remember { mutableStateOf(false) }
    val targetBits = strength.entropyLength
    val progress = remember(uiState.source, uiState.entries, targetBits) {
        HumanEntropyConverter.evaluateProgress(uiState.source, uiState.entries, targetBits)
    }
    val minRequired = remember(uiState.source, targetBits) {
        HumanEntropyConverter.minRequiredOutcomes(uiState.source, targetBits)
    }
    val isReady = progress is ConversionProgress.Ready

    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = uiState.entries.isNotEmpty(),
        onBackCompleted = { showResetDialog = true },
    )

    Scaffold(
        modifier = modifier,
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.human_entropy_collect_title),
                navigationIcon = {
                    HsBackButton(
                        onClick = { if (uiState.entries.isNotEmpty()) showResetDialog = true else onBackClick() },
                    )
                },
            )
        },
        bottomBar = {
            CollectBottomBar(
                visible = !uiState.source.usesNumberField || isReady,
                isReady = isReady,
                onReviewClick = onReviewClick,
            )
        },
    ) { paddingValues ->
        CollectScreenBody(
            uiState = uiState,
            strength = strength,
            progress = progress,
            minRequired = minRequired,
            isReady = isReady,
            onAction = onAction,
            modifier = Modifier
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues)
                .imePadding(),
        )
    }

    if (showResetDialog) {
        CollectResetConfirmationSheet(
            onDismiss = { showResetDialog = false },
            onConfirmReset = {
                showResetDialog = false
                onConfirmReset()
            },
        )
    }
}

@Composable
private fun CollectBottomBar(
    visible: Boolean,
    isReady: Boolean,
    onReviewClick: () -> Unit,
) {
    if (!visible) return
    ButtonsGroupWithShade(modifier = Modifier.navigationBarsPadding()) {
        ButtonPrimaryYellow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            title = stringResource(Res.string.human_entropy_collect_check),
            enabled = isReady,
            onClick = onReviewClick,
        )
    }
}

@Composable
private fun CollectScreenBody(
    uiState: HumanEntropyUiState,
    strength: Mnemonic.EntropyStrength,
    progress: ConversionProgress,
    minRequired: Int?,
    isReady: Boolean,
    onAction: (CollectInputAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDeckExhausted = !isReady && isDeckExhausted(uiState, progress)
    val targetOutcomes = when (progress) {
        is ConversionProgress.Ready -> progress.consumedCount
        is ConversionProgress.InProgress -> progress.minTotalOutcomes
        ConversionProgress.Invalid -> minRequired
    }
    val alertText = collectAlertText(progress, isDeckExhausted)
    val listState = rememberLazyListState()
    val isInputPinned by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    var headerHeight by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    val defaultSpec = LocalBringIntoViewSpec.current

    LaunchedEffect(uiState.entries.size) {
        // While the card is visible nothing moves: a shifted input would put "Undo last" under the finger
        if (isInputPinned) listState.scrollToItem(COLLECT_LIST_END_INDEX)
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val viewportHeight = maxHeight
        CompositionLocalProvider(
            LocalBringIntoViewSpec provides if (isInputPinned) KeepScrollPosition else defaultSpec,
        ) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                item {
                    CollectProgressSection(
                        uiState = uiState,
                        strength = strength,
                        progress = progress,
                        targetOutcomes = targetOutcomes,
                        isReady = isReady,
                        alertText = alertText,
                    )
                }
                stickyHeader {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides defaultSpec) {
                        CollectStickyHeader(
                            uiState = uiState,
                            targetOutcomes = targetOutcomes,
                            targetBits = strength.entropyLength,
                            alertText = alertText.takeIf { isInputPinned },
                            isReady = isReady,
                            isDeckExhausted = isDeckExhausted,
                            onAction = onAction,
                            modifier = Modifier
                                .heightIn(max = viewportHeight)
                                .onSizeChanged { headerHeight = with(density) { it.height.toDp() } },
                        )
                    }
                }
                item {
                    // Keeps the input pinned when the history is short, 1 dp covers the rounding
                    val minHeight = viewportHeight - headerHeight - LIST_BOTTOM_GAP + 1.dp
                    CollectHistory(uiState, Modifier.heightIn(min = minHeight.coerceAtLeast(0.dp)))
                }
                item { VSpacer(LIST_BOTTOM_GAP) }
            }
        }
    }
}

private fun isDeckExhausted(uiState: HumanEntropyUiState, progress: ConversionProgress): Boolean {
    val source = uiState.source as? HumanEntropySource.Cards ?: return false
    if (source.withReplacement) return false
    return uiState.entries.size >= source.deckSize.size ||
        (progress is ConversionProgress.InProgress && progress.minTotalOutcomes == null)
}

@Composable
private fun CollectProgressSection(
    uiState: HumanEntropyUiState,
    strength: Mnemonic.EntropyStrength,
    progress: ConversionProgress,
    targetOutcomes: Int?,
    isReady: Boolean,
    alertText: String?,
) {
    Column {
        VSpacer(12.dp)
        HeaderText(collectTargetHeader(uiState.source, strength))
        CollectProgressCard(
            uiState = uiState,
            progress = progress,
            targetOutcomes = targetOutcomes,
            targetBits = strength.entropyLength,
            isReady = isReady,
            alertText = alertText,
        )
        VSpacer(24.dp)
    }
}

@Composable
private fun CollectStickyHeader(
    uiState: HumanEntropyUiState,
    targetOutcomes: Int?,
    targetBits: Int,
    alertText: String?,
    isReady: Boolean,
    isDeckExhausted: Boolean,
    onAction: (CollectInputAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val inputSection = @Composable {
        CollectInputSection(
            uiState = uiState,
            isReady = isReady,
            targetBits = targetBits,
            onAction = onAction,
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ComposeAppTheme.colors.backgroundBase)
            .verticalScroll(remember(isDeckExhausted) { ScrollState(0) }),
    ) {
        if (!isDeckExhausted) inputSection()
        alertText?.let { InfoText(text = it, paddingBottom = 0.dp) }
        if (isDeckExhausted) {
            VSpacer(12.dp)
            ButtonPrimaryTransparent(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                title = stringResource(Res.string.human_entropy_collect_restart),
                onClick = { onAction(CollectInputAction.Clear) },
            )
        }
        VSpacer(8.dp)
        CollectCounterRow(
            uiState = uiState,
            targetOutcomes = targetOutcomes,
            onUndo = { onAction(CollectInputAction.UndoLast) },
        )
        // On a short screen the header may be cut off: lose the useless pad, not Undo
        if (isDeckExhausted) inputSection()
    }
}

@Composable
private fun CollectProgressCard(
    uiState: HumanEntropyUiState,
    progress: ConversionProgress,
    targetOutcomes: Int?,
    targetBits: Int,
    isReady: Boolean,
    alertText: String?,
) {
    val fraction = progressFraction(progress, targetBits, isReady)
    val usesMinTarget = !uiState.source.isExactOutcomeCount

    CellUniversalLawrenceSection {
        Column(modifier = Modifier.padding(16.dp)) {
            CollectProgressHeader(
                entriesCount = uiState.entries.size,
                targetOutcomes = targetOutcomes,
                usesMinTarget = usesMinTarget,
            )
            VSpacer(12.dp)
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = ComposeAppTheme.colors.brandDefault,
                trackColor = ComposeAppTheme.colors.controlTrack,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            VSpacer(12.dp)
            subhead2_grey(
                text = alertText ?: collectStatusText(
                    source = uiState.source,
                    entries = uiState.entries,
                    isReady = isReady,
                ),
            )
        }
    }
}

@Composable
private fun CollectProgressHeader(
    entriesCount: Int,
    targetOutcomes: Int?,
    usesMinTarget: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = entriesCount.toString(),
            style = ComposeAppTheme.typography.title2.copy(fontFeatureSettings = "tnum"),
            color = ComposeAppTheme.colors.textPrimary,
        )
        Spacer(modifier = Modifier.weight(1f))
        if (targetOutcomes != null) {
            subhead2_grey(
                text = pluralStringResource(
                    if (usesMinTarget) {
                        Res.plurals.human_entropy_collect_target_min
                    } else {
                        Res.plurals.human_entropy_collect_target_exact
                    },
                    targetOutcomes,
                    targetOutcomes,
                ),
            )
        }
    }
}

private fun progressFraction(
    progress: ConversionProgress,
    targetBits: Int,
    isReady: Boolean,
): Float {
    if (isReady) return 1f
    if (progress is ConversionProgress.InProgress && progress.rejectionTails > 0) {
        val target = progress.minTotalOutcomes ?: (progress.consumedCount + 1)
        return (progress.consumedCount.toFloat() / target).coerceIn(0f, 0.96f)
    }
    val estimatedBits = when (progress) {
        is ConversionProgress.Ready -> targetBits.toDouble()
        is ConversionProgress.InProgress -> progress.estimatedEntropyBits
        ConversionProgress.Invalid -> 0.0
    }
    return (estimatedBits / targetBits).toFloat().coerceIn(0f, 0.98f)
}

@Composable
private fun CollectInputSection(
    uiState: HumanEntropyUiState,
    isReady: Boolean,
    targetBits: Int,
    onAction: (CollectInputAction) -> Unit,
) {
    when (val source = uiState.source) {
        HumanEntropySource.Coin -> CoinInputPad(
            enabled = !isReady,
            onSelect = { onAction(CollectInputAction.AddOutcome(it, targetBits)) },
        )

        HumanEntropySource.DieD6 -> DieD6InputPad(
            enabled = !isReady,
            onSelect = { onAction(CollectInputAction.AddOutcome(it, targetBits)) },
        )

        HumanEntropySource.DieD16 -> DieD16InputPad(
            enabled = !isReady,
            onSelect = { onAction(CollectInputAction.AddOutcome(it, targetBits)) },
        )

        is HumanEntropySource.Cards -> CardsInputPad(
            uiState = uiState,
            source = source,
            isReady = isReady,
            targetBits = targetBits,
            onAction = onAction,
        )

        is HumanEntropySource.CustomDie,
        is HumanEntropySource.Other,
        -> NumericSourceInputPad(
            uiState = uiState,
            source = source,
            isReady = isReady,
            targetBits = targetBits,
            onAction = onAction,
        )
    }
}

@Composable
private fun CoinInputPad(
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Column {
        HeaderText(stringResource(Res.string.human_entropy_collect_prompt_coin))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutcomePadButton(
                enabled = enabled,
                onClick = { onSelect(0) },
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = stringResource(Res.string.human_entropy_coin_heads),
                    style = ComposeAppTheme.typography.headline2,
                    maxLines = 1,
                )
            }
            OutcomePadButton(
                enabled = enabled,
                onClick = { onSelect(1) },
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = stringResource(Res.string.human_entropy_coin_tails),
                    style = ComposeAppTheme.typography.headline2,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun DieD6InputPad(
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Column {
        HeaderText(stringResource(Res.string.human_entropy_collect_prompt_default))
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (rowStart in 0 until 6 step 3) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (offset in 0 until 3) {
                        val value = rowStart + offset
                        OutcomePadButton(
                            enabled = enabled,
                            onClick = { onSelect(value) },
                            modifier = Modifier.weight(1f),
                        ) {
                            DiePipFace(value = value + 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DieD16InputPad(
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Column {
        HeaderText(stringResource(Res.string.human_entropy_collect_prompt_default))
        OutcomeButtonGrid(
            count = 16,
            columns = 4,
            enabled = enabled,
            labelForIndex = { it.toString(16).uppercase() },
            onSelect = onSelect,
        )
    }
}

@Composable
private fun NumericSourceInputPad(
    uiState: HumanEntropyUiState,
    source: HumanEntropySource,
    isReady: Boolean,
    targetBits: Int,
    onAction: (CollectInputAction) -> Unit,
) {
    val minValue = if (source is HumanEntropySource.CustomDie) 1 else 0
    val maxValue = if (source is HumanEntropySource.CustomDie) source.sides else source.radix - 1

    if (!source.usesNumberField) {
        Column {
            HeaderText(stringResource(Res.string.human_entropy_collect_prompt_default))
            OutcomeButtonGrid(
                count = source.radix,
                columns = 4,
                enabled = !isReady,
                labelForIndex = { (it + minValue).toString() },
                onSelect = { onAction(CollectInputAction.AddOutcome(it, targetBits)) },
            )
        }
    } else {
        LargeNumericInputPad(
            uiState = uiState,
            minValue = minValue,
            maxValue = maxValue,
            isReady = isReady,
            targetBits = targetBits,
            onAction = onAction,
        )
    }
}

@Composable
private fun LargeNumericInputPad(
    uiState: HumanEntropyUiState,
    minValue: Int,
    maxValue: Int,
    isReady: Boolean,
    targetBits: Int,
    onAction: (CollectInputAction) -> Unit,
) {
    val parsed = uiState.parsedNumericOutcome()
    Column {
        HeaderText(stringResource(Res.string.human_entropy_collect_prompt_numeric_range, minValue, maxValue))
        InputField(
            value = uiState.numericOutcomeInput,
            onValueChange = { onAction(CollectInputAction.SetNumericInput(it)) },
            placeholderText = stringResource(
                Res.string.human_entropy_collect_numeric_range_hint,
                minValue,
                maxValue,
            ),
            modifier = Modifier.padding(horizontal = 16.dp),
            keyboardType = KeyboardType.NumberPassword,
            enabled = !isReady,
            imeAction = ImeAction.Done,
            keyboardActions = KeyboardActions(
                onDone = {
                    if (parsed != null && !isReady) {
                        onAction(CollectInputAction.SubmitNumeric(targetBits))
                    }
                },
            ),
            secureEntry = true,
        )
        VSpacer(12.dp)
        ButtonPrimaryYellow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            title = if (parsed != null) {
                stringResource(Res.string.human_entropy_collect_add_value, parsed.toString())
            } else {
                stringResource(Res.string.human_entropy_collect_add_number)
            },
            enabled = parsed != null && !isReady,
            onClick = { onAction(CollectInputAction.SubmitNumeric(targetBits)) },
        )
    }
}

@Composable
private fun OutcomeButtonGrid(
    count: Int,
    columns: Int,
    enabled: Boolean,
    labelForIndex: (Int) -> String,
    onSelect: (Int) -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (rowStart in 0 until count step columns) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (offset in 0 until columns) {
                    val index = rowStart + offset
                    if (index < count) {
                        OutcomePadButton(
                            enabled = enabled,
                            onClick = { onSelect(index) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = labelForIndex(index),
                                style = ComposeAppTheme.typography.headline2.copy(fontFeatureSettings = "tnum"),
                                maxLines = 1,
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun CardsInputPad(
    uiState: HumanEntropyUiState,
    source: HumanEntropySource.Cards,
    isReady: Boolean,
    targetBits: Int,
    onAction: (CollectInputAction) -> Unit,
) {
    val ranks = remember(source.deckSize) { HumanEntropyConverter.cardRanks(source.deckSize) }
    val selectedRank = uiState.selectedCardRank
    val suitPrompt = if (selectedRank == null || selectedRank !in ranks.indices) {
        stringResource(Res.string.human_entropy_collect_prompt_card_suit)
    } else {
        stringResource(
            Res.string.human_entropy_collect_prompt_card_suit_for_rank,
            localizedRankName(ranks[selectedRank]),
        )
    }

    Column {
        HeaderText(stringResource(Res.string.human_entropy_collect_prompt_card_rank))
        CardRanksGrid(
            ranks = ranks,
            selectedRank = selectedRank,
            uiState = uiState,
            isReady = isReady,
            onSelectRank = { rankIdx ->
                val next = if (selectedRank == rankIdx) null else rankIdx
                onAction(CollectInputAction.SelectCardRank(next))
            },
        )
        VSpacer(16.dp)
        HeaderText(suitPrompt)
        CardSuitsRow(
            selectedRank = selectedRank,
            uiState = uiState,
            isReady = isReady,
            onSelectSuit = { suitIdx ->
                onAction(CollectInputAction.SelectCardSuit(suitIdx, targetBits))
            },
        )
    }
}

@Composable
private fun CardRanksGrid(
    ranks: List<String>,
    selectedRank: Int?,
    uiState: HumanEntropyUiState,
    isReady: Boolean,
    onSelectRank: (Int) -> Unit,
) {
    val columns = 5
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ranks.indices.chunked(columns).forEach { rowIndices ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowIndices.forEach { rankIdx ->
                    val rankEnabled = !isReady && CardSuit.entries.any { suit ->
                        uiState.isCardAvailable(rankIdx * CardSuit.entries.size + suit.index, isReady)
                    }
                    val selected = selectedRank == rankIdx && rankEnabled
                    OutcomePadButton(
                        enabled = rankEnabled,
                        selected = selected,
                        onClick = { onSelectRank(rankIdx) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = ranks[rankIdx],
                            style = ComposeAppTheme.typography.headline2,
                            maxLines = 1,
                        )
                    }
                }
                repeat(columns - rowIndices.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun CardSuitsRow(
    selectedRank: Int?,
    uiState: HumanEntropyUiState,
    isReady: Boolean,
    onSelectSuit: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CardSuit.entries.forEach { suit ->
            val suitEnabled = selectedRank != null &&
                uiState.isCardAvailable(selectedRank * CardSuit.entries.size + suit.index, isReady)
            val contentColor = when {
                !suitEnabled -> ComposeAppTheme.colors.textDisabled
                suit.isWarm -> ComposeAppTheme.colors.statusError
                else -> ComposeAppTheme.colors.textPrimary
            }
            OutcomePadButton(
                enabled = suitEnabled,
                contentColor = contentColor,
                onClick = { onSelectSuit(suit.index) },
                modifier = Modifier.weight(1f),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = suit.textSymbol,
                        style = ComposeAppTheme.typography.headline1,
                        maxLines = 1,
                    )
                    Text(
                        text = localizedSuitName(suit),
                        style = ComposeAppTheme.typography.micro,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun OutcomePadButton(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    contentColor: Color? = null,
    content: @Composable () -> Unit,
) {
    val backgroundColor = if (selected) ComposeAppTheme.colors.brandDefault else plateBackground()
    val borderColor = if (selected) ComposeAppTheme.colors.brandDefault else ComposeAppTheme.colors.borderDefault
    val resolvedContentColor = when {
        selected -> ComposeAppTheme.colors.buttonPrimaryBrandContent
        contentColor != null -> contentColor
        enabled -> ComposeAppTheme.colors.textPrimary
        else -> ComposeAppTheme.colors.textDisabled
    }

    Surface(
        modifier = modifier.defaultMinSize(minHeight = 52.dp),
        shape = RoundedCornerShape(12.dp),
        color = backgroundColor,
        contentColor = resolvedContentColor,
        border = BorderStroke(1.dp, borderColor),
        enabled = enabled,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides resolvedContentColor) {
                content()
            }
        }
    }
}

@Composable
private fun CollectCounterRow(
    uiState: HumanEntropyUiState,
    targetOutcomes: Int?,
    onUndo: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 32.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        subhead2_grey(
            text = collectCounterText(uiState, targetOutcomes),
            modifier = Modifier.weight(1f),
        )
        ButtonSecondary(
            onClick = onUndo,
            enabled = uiState.entries.isNotEmpty(),
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) {
            Text(
                text = stringResource(Res.string.human_entropy_collect_undo),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun collectCounterText(uiState: HumanEntropyUiState, targetOutcomes: Int?): String {
    val count = uiState.entries.size
    val counter = if (targetOutcomes == null) {
        stringResource(Res.string.human_entropy_collect_history_header, count)
    } else {
        stringResource(Res.string.human_entropy_collect_history_progress, count, targetOutcomes)
    }
    // Their input can leave no room for the history on a short screen
    val showLast = uiState.source is HumanEntropySource.Cards || uiState.source.usesNumberField
    val last = uiState.entries.lastOrNull()?.takeIf { showLast } ?: return counter
    val lastLabel = formatOutcomeForDisplay(uiState.source, last).text
    return "$counter · ${stringResource(Res.string.human_entropy_collect_history_last, lastLabel)}"
}

@Composable
private fun CollectHistory(uiState: HumanEntropyUiState, modifier: Modifier = Modifier) {
    Column(modifier) {
        if (uiState.entries.isEmpty()) {
            InfoText(stringResource(Res.string.human_entropy_collect_history_empty))
        } else {
            OutcomeHistoryGrid(
                outcomes = uiState.entries.map { formatOutcomeForDisplay(uiState.source, it) },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

private data class ResetConfirmationConfig(
    val title: String,
    val message: String,
    val actionButtonTitle: String,
    val transparentButtonTitle: String,
)

@Composable
private fun resetConfirmationConfig() = ResetConfirmationConfig(
    title = stringResource(Res.string.human_entropy_collect_reset_title),
    message = stringResource(Res.string.human_entropy_collect_reset_message),
    actionButtonTitle = stringResource(Res.string.human_entropy_collect_reset_keep),
    transparentButtonTitle = stringResource(Res.string.human_entropy_collect_reset_confirm),
)

@Composable
private fun CollectResetConfirmationSheet(
    onDismiss: () -> Unit,
    onConfirmReset: () -> Unit,
) {
    val config = resetConfirmationConfig()
    ConfirmationDialogBottomSheet(
        title = config.title,
        iconPainter = painterResource(Res.drawable.ic_attention_24),
        warningTitle = null,
        warningText = config.message,
        actionButtonTitle = config.actionButtonTitle,
        transparentButtonTitle = config.transparentButtonTitle,
        onCloseClick = onDismiss,
        onActionButtonClick = onDismiss,
        onTransparentButtonClick = onConfirmReset,
    )
}

@Composable
private fun collectTargetHeader(
    source: HumanEntropySource,
    strength: Mnemonic.EntropyStrength,
): String {
    val wordsLabel = stringResource(Res.string.ManageAccount_NWords, strength.wordCount.toString())
    return when (source) {
        is HumanEntropySource.Cards -> stringResource(
            Res.string.human_entropy_collect_cards_header,
            source.deckSize.size,
            stringResource(
                if (source.withReplacement) {
                    Res.string.human_entropy_source_with_replacement_title
                } else {
                    Res.string.human_entropy_source_without_replacement_title
                },
            ),
            wordsLabel,
        )

        else -> stringResource(
            Res.string.human_entropy_collect_target_header,
            formatSourceLabel(source),
            wordsLabel,
        )
    }
}

@Composable
private fun collectAlertText(progress: ConversionProgress, isDeckExhausted: Boolean): String? = when {
    isDeckExhausted -> stringResource(Res.string.human_entropy_collect_status_deck_exhausted)
    progress is ConversionProgress.InProgress && progress.rejectionTails > 0 ->
        stringResource(Res.string.human_entropy_collect_status_extra_outcome)

    else -> null
}

@Composable
private fun collectStatusText(
    source: HumanEntropySource,
    entries: List<Int>,
    isReady: Boolean,
): String = when {
    isReady -> stringResource(Res.string.human_entropy_collect_status_ready)
    source is HumanEntropySource.Cards -> {
        if (entries.isEmpty()) {
            stringResource(Res.string.human_entropy_collect_status_cards_first)
        } else {
            val lastLabel = formatOutcomeForDisplay(source, entries.last()).text
            stringResource(
                if (source.withReplacement) {
                    Res.string.human_entropy_collect_status_cards_next_replace
                } else {
                    Res.string.human_entropy_collect_status_cards_next_no_replace
                },
                lastLabel,
            )
        }
    }

    else -> stringResource(Res.string.human_entropy_collect_status_in_progress)
}

@Composable
private fun localizedSuitName(suit: CardSuit): String = when (suit) {
    CardSuit.Spades -> stringResource(Res.string.human_entropy_card_suit_spades)
    CardSuit.Hearts -> stringResource(Res.string.human_entropy_card_suit_hearts)
    CardSuit.Diamonds -> stringResource(Res.string.human_entropy_card_suit_diamonds)
    CardSuit.Clubs -> stringResource(Res.string.human_entropy_card_suit_clubs)
}

@Composable
private fun localizedRankName(rank: String): String = when (rank) {
    "A" -> stringResource(Res.string.human_entropy_card_rank_ace)
    "J" -> stringResource(Res.string.human_entropy_card_rank_jack)
    "Q" -> stringResource(Res.string.human_entropy_card_rank_queen)
    "K" -> stringResource(Res.string.human_entropy_card_rank_king)
    else -> rank
}

@Composable
private fun CollectPreviewHost(uiState: HumanEntropyUiState) {
    ComposeAppTheme {
        CompositionLocalProvider(
            LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
        ) {
            HumanEntropyCollectScreen(
                uiState = uiState,
                strength = Mnemonic.EntropyStrength.Default,
                onAction = {},
                onReviewClick = {},
                onConfirmReset = {},
                onBackClick = {},
            )
        }
    }
}

@Preview
@Composable
private fun HumanEntropyCollectCoinPreview() {
    CollectPreviewHost(
        HumanEntropyUiState(
            source = HumanEntropySource.Coin,
            entries = listOf(0, 1, 1, 0, 1),
        ),
    )
}

@Preview
@Composable
private fun HumanEntropyCollectLongHistoryPreview() {
    CollectPreviewHost(
        HumanEntropyUiState(
            source = HumanEntropySource.Coin,
            entries = List(90) { it % 2 },
        ),
    )
}

@Preview
@Composable
private fun HumanEntropyCollectD6Preview() {
    CollectPreviewHost(
        HumanEntropyUiState(
            source = HumanEntropySource.DieD6,
            entries = listOf(0, 4, 2, 5, 1, 3),
        ),
    )
}

@Preview
@Composable
private fun HumanEntropyCollectCardsPreview() {
    CollectPreviewHost(
        HumanEntropyUiState(
            source = HumanEntropySource.Cards(CardDeckSize.Deck36, withReplacement = false),
            entries = listOf(0, 5, 14),
            selectedCardRank = 3,
        ),
    )
}

@Preview
@Composable
private fun HumanEntropyCollectCardsUnselectedPreview() {
    CollectPreviewHost(
        HumanEntropyUiState(
            source = HumanEntropySource.Cards(CardDeckSize.Deck52, withReplacement = true),
            entries = listOf(1),
            selectedCardRank = null,
        ),
    )
}

@Preview
@Composable
private fun HumanEntropyCollectResetDialogPreview() {
    ComposeAppTheme {
        val config = resetConfirmationConfig()
        ConfirmationDialog(
            title = config.title,
            iconPainter = painterResource(Res.drawable.ic_attention_24),
            warningTitle = null,
            warningText = config.message,
            actionButtonTitle = config.actionButtonTitle,
            transparentButtonTitle = config.transparentButtonTitle,
            onCloseClick = {},
            onActionButtonClick = {},
            onTransparentButtonClick = {},
        )
    }
}

@Preview
@Composable
private fun HumanEntropyCollectCustomLargePreview() {
    CollectPreviewHost(
        HumanEntropyUiState(
            source = HumanEntropySource.CustomDie(100),
            lastDieType = DieType.Custom,
            customRadixInput = "100",
            entries = listOf(12, 77, 4),
            numericOutcomeInput = "42",
        ),
    )
}

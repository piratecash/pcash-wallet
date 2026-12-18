package cash.p.terminal.modules.createaccount.humanentropy

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.createaccount.formatBip39PhraseSummary
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.human_entropy_accepted_terms_count
import cash.p.terminal.resources.human_entropy_coin_heads_short
import cash.p.terminal.resources.human_entropy_coin_tails_short
import cash.p.terminal.resources.human_entropy_method_cards_summary
import cash.p.terminal.resources.human_entropy_method_other_summary
import cash.p.terminal.resources.human_entropy_source_coin_title
import cash.p.terminal.resources.human_entropy_source_die_custom_named
import cash.p.terminal.resources.human_entropy_source_die_d16_named
import cash.p.terminal.resources.human_entropy_source_die_d6_named
import cash.p.terminal.resources.human_entropy_source_with_replacement_title
import cash.p.terminal.resources.human_entropy_source_without_replacement_title
import cash.p.terminal.resources.ic_down_arrow_20
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSectionAnimated
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsCheckbox
import cash.p.terminal.ui_compose.components.HsDivider
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.plateBackground
import cash.p.terminal.ui_compose.components.plateOutline
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.hdwalletkit.Language
import io.horizontalsystems.hdwalletkit.Mnemonic
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AcceptedTermsAccordion(
    terms: List<String>,
    modifier: Modifier = Modifier,
    initialExpanded: Boolean = false,
) {
    var expanded by remember(initialExpanded) { mutableStateOf(initialExpanded) }

    CellUniversalLawrenceSectionAnimated(
        modifier = modifier,
        animatedVisible = expanded,
        primaryContent = {
            RowUniversal(
                modifier = Modifier.padding(horizontal = 16.dp),
                onClick = { expanded = !expanded },
            ) {
                subhead2_grey(
                    text = stringResource(Res.string.human_entropy_accepted_terms_count, terms.size),
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(if (expanded) 180f else 0f),
                    painter = painterResource(Res.drawable.ic_down_arrow_20),
                    contentDescription = null,
                    tint = ComposeAppTheme.colors.iconSecondary,
                )
            }
        },
        animatedContent = {
            Column(modifier = Modifier.fillMaxWidth()) {
                terms.forEachIndexed { index, term ->
                    if (index > 0) {
                        HsDivider()
                    }
                    RowUniversal(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        HsCheckbox(
                            checked = true,
                            enabled = false,
                            modifier = Modifier.padding(top = 2.dp),
                            onCheckedChange = null,
                        )
                        HSpacer(12.dp)
                        subhead2_grey(text = term)
                    }
                }
            }
        },
    )
}

@Composable
internal fun OutcomeHistoryGrid(
    outcomes: List<OutcomeLabel>,
    modifier: Modifier = Modifier,
    minIndexDigits: Int = 3,
) {
    if (outcomes.isEmpty()) return

    val indexDigits = maxOf(minIndexDigits, outcomes.size.toString().length)
    val maxValueChars = outcomes.maxOf { it.text.count { ch -> ch != '\uFE0E' } }.coerceAtLeast(1)
    val minCellWidth = (indexDigits * 8 + maxValueChars * 10 + 26).dp.coerceAtLeast(64.dp)
    val indexWidth = (indexDigits * 8).dp

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val spacing = 6.dp
        val columns = ((maxWidth + spacing) / (minCellWidth + spacing)).toInt().coerceAtLeast(1)
        val rows = outcomes.withIndex().toList().chunked(columns)

        Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                ) {
                    rowItems.forEach { (index, outcome) ->
                        OutcomeGridCell(
                            index = index + 1,
                            outcome = outcome,
                            indexWidth = indexWidth,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(columns - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun OutcomeGridCell(
    index: Int,
    outcome: OutcomeLabel,
    indexWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(plateBackground())
            .plateOutline(shape)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = index.toString(),
            modifier = Modifier.width(indexWidth),
            textAlign = TextAlign.End,
            maxLines = 1,
            style = ComposeAppTheme.typography.caption.copy(fontFeatureSettings = "tnum"),
            color = ComposeAppTheme.colors.textSecondary,
        )
        Text(
            text = outcome.text,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
            maxLines = 1,
            style = ComposeAppTheme.typography.subhead1.copy(fontFeatureSettings = "tnum"),
            color = if (outcome.isWarm) ComposeAppTheme.colors.statusError else ComposeAppTheme.colors.textPrimary,
        )
    }
}

@Composable
internal fun DiePipFace(
    value: Int,
    modifier: Modifier = Modifier,
) {
    val contentColor = LocalContentColor.current
    Canvas(
        modifier = modifier
            .size(28.dp)
            .semantics { contentDescription = value.toString() },
    ) {
        val strokeWidth = 1.75.dp.toPx()
        val inset = strokeWidth / 2f
        val corner = CornerRadius(6.dp.toPx(), 6.dp.toPx())
        drawRoundRect(
            color = contentColor,
            topLeft = Offset(inset, inset),
            size = size.copy(
                width = size.width - strokeWidth,
                height = size.height - strokeWidth,
            ),
            cornerRadius = corner,
            style = Stroke(width = strokeWidth),
        )
        val pipRadius = size.minDimension * 0.085f
        val pad = size.minDimension * 0.27f
        val span = size.minDimension - pad * 2f
        pipPositions(value).forEach { (col, row) ->
            drawCircle(
                color = contentColor,
                radius = pipRadius,
                center = Offset(
                    x = pad + col * span / 2f,
                    y = pad + row * span / 2f,
                ),
            )
        }
    }
}

private fun pipPositions(value: Int): List<Pair<Int, Int>> = when (value) {
    1 -> listOf(1 to 1)
    2 -> listOf(0 to 0, 2 to 2)
    3 -> listOf(0 to 0, 1 to 1, 2 to 2)
    4 -> listOf(0 to 0, 2 to 0, 0 to 2, 2 to 2)
    5 -> listOf(0 to 0, 2 to 0, 1 to 1, 0 to 2, 2 to 2)
    6 -> listOf(0 to 0, 2 to 0, 0 to 1, 2 to 1, 0 to 2, 2 to 2)
    else -> emptyList()
}

@Composable
internal fun formatSourceLabel(source: HumanEntropySource): String = when (source) {
    HumanEntropySource.Coin -> stringResource(Res.string.human_entropy_source_coin_title)
    HumanEntropySource.DieD6 -> stringResource(Res.string.human_entropy_source_die_d6_named)
    HumanEntropySource.DieD16 -> stringResource(Res.string.human_entropy_source_die_d16_named)
    is HumanEntropySource.CustomDie -> stringResource(
        Res.string.human_entropy_source_die_custom_named,
        source.sides,
    )

    is HumanEntropySource.Cards -> stringResource(
        Res.string.human_entropy_method_cards_summary,
        source.deckSize.size,
        stringResource(
            if (source.withReplacement) {
                Res.string.human_entropy_source_with_replacement_title
            } else {
                Res.string.human_entropy_source_without_replacement_title
            },
        ),
    )

    is HumanEntropySource.Other -> stringResource(
        Res.string.human_entropy_method_other_summary,
        source.outcomesCount,
    )
}

@Composable
internal fun formatOutcomeForDisplay(source: HumanEntropySource, value: Int): OutcomeLabel = when (source) {
    HumanEntropySource.Coin -> OutcomeLabel(
        text = stringResource(
            if (value == 0) {
                Res.string.human_entropy_coin_heads_short
            } else {
                Res.string.human_entropy_coin_tails_short
            },
        ),
    )

    is HumanEntropySource.Cards -> {
        val label = HumanEntropyConverter.formatOutcome(source, value)
        val suit = CardSuit.entries.firstOrNull { label.text.endsWith(it.symbol) }
        if (suit != null) {
            label.copy(text = label.text.dropLast(suit.symbol.length) + suit.textSymbol)
        } else {
            label
        }
    }

    else -> HumanEntropyConverter.formatOutcome(source, value)
}

@Composable
internal fun formatPhraseSummary(
    strength: Mnemonic.EntropyStrength,
    hasPassphrase: Boolean,
    language: Language,
): String = formatBip39PhraseSummary(
    wordsCount = strength.wordCount,
    language = language,
    passphraseEnabled = hasPassphrase,
)

@Composable
private fun AcceptedTermsAccordionPreviewContent(initialExpanded: Boolean) {
    ComposeAppTheme {
        AcceptedTermsAccordion(
            terms = listOf(
                "I understand the risk of losing funds.",
                "I use a physical source with equally likely outcomes.",
                "I will keep the entry history secret.",
            ),
            modifier = Modifier.padding(vertical = 12.dp),
            initialExpanded = initialExpanded,
        )
    }
}

@Preview
@Composable
private fun AcceptedTermsAccordionPreview() {
    AcceptedTermsAccordionPreviewContent(initialExpanded = false)
}

@Preview
@Composable
private fun AcceptedTermsAccordionExpandedPreview() {
    AcceptedTermsAccordionPreviewContent(initialExpanded = true)
}

@Preview
@Composable
private fun OutcomeHistoryGridPreview() {
    ComposeAppTheme {
        Column(modifier = Modifier.padding(16.dp)) {
            OutcomeHistoryGrid(
                outcomes = listOf(
                    OutcomeLabel("A${CardSuit.Spades.textSymbol}", isWarm = false),
                    OutcomeLabel("K${CardSuit.Hearts.textSymbol}", isWarm = true),
                    OutcomeLabel("10${CardSuit.Diamonds.textSymbol}", isWarm = true),
                    OutcomeLabel("7${CardSuit.Clubs.textSymbol}", isWarm = false),
                    OutcomeLabel("Q${CardSuit.Spades.textSymbol}", isWarm = false),
                    OutcomeLabel("6${CardSuit.Hearts.textSymbol}", isWarm = true),
                ),
            )
        }
    }
}

@Preview
@Composable
private fun DiePipFacePreview() {
    ComposeAppTheme {
        CompositionLocalProvider(LocalContentColor provides ComposeAppTheme.colors.textPrimary) {
            Row(
                modifier = Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (value in 1..6) {
                    DiePipFace(value = value)
                }
            }
        }
    }
}

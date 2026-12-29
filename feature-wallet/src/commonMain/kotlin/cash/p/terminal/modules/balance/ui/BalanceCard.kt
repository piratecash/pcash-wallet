package cash.p.terminal.modules.balance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.balance.BalanceViewItem2
import cash.p.terminal.modules.balance.SyncingProgress
import cash.p.terminal.modules.balance.BalanceViewModel
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.syncerror.showSyncErrorDialog
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.resources.Hud_Text_NoInternet
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_circle_minus_24
import cash.p.terminal.resources.ic_info_20
import cash.p.terminal.resources.monero_awaiting_confirmations
import cash.p.terminal.resources.offline_mode_badge
import cash.p.terminal.resources.staking_unpaid
import cash.p.terminal.ui.compose.components.Badge
import cash.p.terminal.ui.compose.components.CoinIconWithSyncProgress
import cash.p.terminal.ui_compose.components.CellMultilineClear
import cash.p.terminal.ui_compose.components.DraggableCardSimple
import cash.p.terminal.ui_compose.components.HsIconButton
import cash.p.terminal.ui_compose.components.HudMessenger
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.showNotSupportedOnPlatform
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.diffColor
import cash.p.terminal.ui_compose.components.headline2_leah
import cash.p.terminal.ui_compose.components.subhead2
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.oneLineHeight
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.balance.DeemedValue
import io.horizontalsystems.core.Translator
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import java.math.BigDecimal

data class BalanceCardActions(
    val onClick: () -> Unit,
    val onBalanceClick: () -> Unit,
    val onClickSyncError: () -> Unit,
    val onDisable: () -> Unit,
    val onExcludedBadgeClick: () -> Unit = {},
)

@Composable
fun BalanceCardSwipable(
    viewItem: BalanceViewItem2,
    revealed: Boolean,
    onReveal: (Int) -> Unit,
    onConceal: () -> Unit,
    actions: BalanceCardActions,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        HsIconButton(
            modifier = Modifier
                .fillMaxHeight()
                .align(Alignment.CenterEnd)
                .width(88.dp),
            onClick = actions.onDisable,
            content = {
                Icon(
                    painter = painterResource(Res.drawable.ic_circle_minus_24),
                    tint = ComposeAppTheme.colors.iconSecondary,
                    contentDescription = "delete",
                )
            }
        )
        DraggableCardSimple(
            key = viewItem.wallet,
            isRevealed = revealed,
            cardOffset = 72f,
            onReveal = { onReveal(viewItem.wallet.hashCode()) },
            onConceal = onConceal,
            enabled = viewItem.isSwipeToDeleteEnabled,
            content = {
                BalanceCard(
                    onClick = actions.onClick,
                    onClickSyncError = actions.onClickSyncError,
                    onBalanceClick = actions.onBalanceClick,
                    viewItem = viewItem,
                    onExcludedBadgeClick = actions.onExcludedBadgeClick,
                )
            }
        )
    }
}

@Composable
fun BalanceCard(
    onClick: () -> Unit,
    onClickSyncError: () -> Unit,
    onBalanceClick: (() -> Unit)? = null,
    viewItem: BalanceViewItem2,
    onExcludedBadgeClick: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ComposeAppTheme.colors.surfacePrimary)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        BalanceCardInner(
            viewItem = viewItem,
            type = BalanceCardSubtitleType.Rate,
            onClickSyncError = onClickSyncError,
            onBalanceClick = onBalanceClick,
            fullWidth = true,
            onExcludedBadgeClick = onExcludedBadgeClick,
        )
    }
}

enum class BalanceCardSubtitleType {
    Rate, CoinName
}

@Composable
fun BalanceCardInner(
    viewItem: BalanceViewItem2,
    type: BalanceCardSubtitleType,
    onClickSyncError: (() -> Unit)? = null,
    onBalanceClick: (() -> Unit)? = null,
    fullWidth: Boolean = false,
    onExcludedBadgeClick: (() -> Unit)? = null,
) {
    val layout = viewItem.cardLayout(fullWidth)
    Box(modifier = if (fullWidth) Modifier else Modifier.height(layout.cardHeight)) {
        CellMultilineClear(
            height = if (fullWidth) null else layout.cardHeight,
            onBalanceClick = onBalanceClick,
        ) {
            Column(
                modifier = if (layout.fullWidth) {
                    Modifier.padding(horizontal = 16.dp, vertical = layout.verticalPadding)
                } else {
                    Modifier
                }
            ) {
                BalanceCardMainRow(
                    viewItem = viewItem,
                    type = type,
                    onClickSyncError = onClickSyncError,
                    layout = layout,
                    reserveRightTapZone = onBalanceClick != null,
                    onExcludedBadgeClick = onExcludedBadgeClick,
                )
                viewItem.infoRows().forEach { (title, value) ->
                    if (layout.fullWidth) {
                        Spacer(Modifier.height(17.dp))
                        HorizontalDivider(thickness = 1.dp, color = ComposeAppTheme.colors.borderDivider)
                        Spacer(Modifier.height(5.dp))
                    } else {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = ComposeAppTheme.colors.borderDivider,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                    BalanceCardInfoRow(stringResource(title), value, layout.fullWidth)
                }
            }
        }
        if (fullWidth) {
            HorizontalDivider(
                modifier = Modifier.align(Alignment.TopCenter),
                thickness = 1.dp,
                color = ComposeAppTheme.colors.borderDivider,
            )
        }
    }
}

@Composable
private fun BalanceCardMainRow(
    viewItem: BalanceViewItem2,
    type: BalanceCardSubtitleType,
    onClickSyncError: (() -> Unit)?,
    layout: BalanceCardLayout,
    reserveRightTapZone: Boolean = false,
    onExcludedBadgeClick: (() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = if (layout.fullWidth) {
            Modifier.heightIn(min = layout.mainBlockHeight)
        } else {
            Modifier.height(layout.cardHeight - layout.infoBlockHeight)
        }
    ) {
        WalletIcon(viewItem, onClickSyncError, compact = layout.fullWidth)
        if (layout.fullWidth) Spacer(Modifier.width(16.dp))
        Column(
            modifier = if (layout.fullWidth) {
                Modifier.weight(1f)
            } else {
                Modifier
                    .fillMaxHeight()
                    .weight(1f)
            },
            verticalArrangement = Arrangement.Center
        ) {
            BalanceCardPrimaryRow(
                viewItem = viewItem,
                fullWidth = layout.fullWidth,
                reserveRightTapZone = reserveRightTapZone,
                onExcludedBadgeClick = onExcludedBadgeClick,
            )
            Spacer(modifier = Modifier.height(if (layout.fullWidth) 1.dp else 3.dp))
            BalanceCardSecondaryRow(viewItem, type)
        }
        if (!layout.fullWidth) Spacer(modifier = Modifier.width(16.dp))
    }
}

@Composable
private fun BalanceCardPrimaryRow(
    viewItem: BalanceViewItem2,
    fullWidth: Boolean,
    reserveRightTapZone: Boolean = false,
    onExcludedBadgeClick: (() -> Unit)? = null,
) {
    BalancePrimaryRowLayout(
        coinCode = viewItem.wallet.coin.code,
        badges = PrimaryRowBadges(
            networkBadge = viewItem.badge,
            offline = viewItem.offline,
            excludedFromTotal = viewItem.excludedFromTotal,
        ),
        primaryValue = viewItem.primaryValue,
        fullWidth = fullWidth,
        reserveRightTapZone = reserveRightTapZone,
        onExcludedBadgeClick = onExcludedBadgeClick,
    )
}

private data class PrimaryRowBadges(
    val networkBadge: String? = null,
    val offline: Boolean = false,
    val excludedFromTotal: Boolean = false,
)

@Composable
private fun BalancePrimaryRowLayout(
    coinCode: String,
    badges: PrimaryRowBadges,
    primaryValue: DeemedValue<String>,
    fullWidth: Boolean,
    reserveRightTapZone: Boolean = false,
    onExcludedBadgeClick: (() -> Unit)? = null,
) {
    val badgePadding = if (fullWidth) 8.dp else 6.dp
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            body_leah(
                text = coinCode,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!badges.networkBadge.isNullOrBlank()) {
                Badge(text = badges.networkBadge)
            }
            if (badges.offline) {
                Badge(text = stringResource(Res.string.offline_mode_badge))
            }
            if (badges.excludedFromTotal) {
                ExcludedFromTotalBadge(onClick = { onExcludedBadgeClick?.invoke() })
            }
            headline2_leah(
                text = primaryValue.visibleValue(),
                dimmed = primaryValue.dimmed,
                maxLines = 1,
                textAlign = TextAlign.End,
                overflow = TextOverflow.MiddleEllipsis,
            )
        },
        measurePolicy = remember(badgePadding, reserveRightTapZone, fullWidth) {
            balancePrimaryRowMeasurePolicy(
                badgePadding = badgePadding,
                reserveRightTapZone = reserveRightTapZone,
                allowBadgeWrap = fullWidth,
            )
        },
    )
}

/** CellMultilineClear's 70dp right onBalanceClick overlay minus this row's 16dp end inset. */
private val BALANCE_TAP_ZONE_INSET = 54.dp

private data class PrimaryRowSpacing(
    val gapPx: Int,
    val badgeGapPx: Int,
    val rowGapPx: Int,
    val rightTapReservePx: Int,
    val allowBadgeWrap: Boolean,
)

private data class BadgeRow(
    val badges: List<Placeable>,
    val height: Int,
)

private fun balancePrimaryRowMeasurePolicy(
    badgePadding: Dp,
    reserveRightTapZone: Boolean,
    allowBadgeWrap: Boolean,
): MeasurePolicy = MeasurePolicy { measurables, constraints ->
    val spacing = PrimaryRowSpacing(
        gapPx = 12.dp.roundToPx(),
        badgeGapPx = badgePadding.roundToPx(),
        rowGapPx = 4.dp.roundToPx(),
        rightTapReservePx = if (reserveRightTapZone) BALANCE_TAP_ZONE_INSET.roundToPx() else 0,
        allowBadgeWrap = allowBadgeWrap,
    )
    val tickerMeasurable = measurables.first()
    val rightMeasurable = measurables.last()
    val badgeMeasurables = measurables.subList(1, measurables.lastIndex)
    if (!constraints.hasBoundedWidth) {
        measureUnboundedPrimaryRow(tickerMeasurable, badgeMeasurables, rightMeasurable, constraints, spacing)
    } else {
        measureBoundedPrimaryRow(tickerMeasurable, badgeMeasurables, rightMeasurable, constraints, spacing)
    }
}

private fun MeasureScope.measureUnboundedPrimaryRow(
    tickerMeasurable: Measurable,
    badgeMeasurables: List<Measurable>,
    rightMeasurable: Measurable,
    constraints: Constraints,
    spacing: PrimaryRowSpacing,
): MeasureResult {
    val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
    val ticker = tickerMeasurable.measure(childConstraints)
    val badges = badgeMeasurables.map { it.measure(childConstraints) }
    val right = rightMeasurable.measure(childConstraints)
    val badgesWidth = badges.sumOf { it.width + spacing.badgeGapPx }
    val width = (ticker.width + badgesWidth + spacing.gapPx + right.width).coerceAtLeast(constraints.minWidth)
    val line1Height = maxOf(ticker.height, right.height, badges.maxOfOrNull { it.height } ?: 0)
    val height = line1Height.coerceIn(constraints.minHeight, constraints.maxHeight)
    return layout(width, height) {
        placePrimaryLine1(ticker, badges, right, width, line1Height, spacing.badgeGapPx)
    }
}

private fun MeasureScope.measureBoundedPrimaryRow(
    tickerMeasurable: Measurable,
    badgeMeasurables: List<Measurable>,
    rightMeasurable: Measurable,
    constraints: Constraints,
    spacing: PrimaryRowSpacing,
): MeasureResult {
    val maxWidth = constraints.maxWidth
    val available = (maxWidth - spacing.gapPx).coerceAtLeast(0)
    val maxLeftPx = (maxWidth - spacing.rightTapReservePx).coerceAtLeast(0)
    val badgeMaxWidth = if (maxLeftPx > 0) maxLeftPx else maxWidth
    val tickerNatural = tickerMeasurable.maxIntrinsicWidth(constraints.maxHeight)
    val rightNatural = rightMeasurable.maxIntrinsicWidth(constraints.maxHeight)
    val badgeConstraints = Constraints(maxWidth = badgeMaxWidth, maxHeight = constraints.maxHeight)
    val badgePlaceables = badgeMeasurables.map { it.measure(badgeConstraints) }

    val minTickerPx = minOf(tickerNatural, 44.dp.roundToPx(), maxLeftPx, available)
    val minRightPx = minOf(rightNatural, (available * 0.35f).toInt())
    val maxLeftForLine1 = minOf((available - minRightPx).coerceAtLeast(0), maxLeftPx)
    val badgeBudget = (maxLeftForLine1 - minTickerPx).coerceAtLeast(0)
    val (line1Badges, wrappedBadges) = if (spacing.allowBadgeWrap) {
        partitionLine1Badges(badgePlaceables, badgeBudget, spacing.badgeGapPx)
    } else {
        badgePlaceables to emptyList()
    }

    val line1BadgesWidth = line1Badges.sumOf { it.width + spacing.badgeGapPx }
    val effectiveMinTicker = minOf(
        minTickerPx,
        (maxLeftPx - line1BadgesWidth).coerceAtLeast(0),
        (available - line1BadgesWidth).coerceAtLeast(0),
    )
    val (tickerMaxWidth, rightMaxWidth) = resolveLine1Widths(
        available = available,
        maxLeftPx = maxLeftPx,
        tickerNatural = tickerNatural,
        minTickerPx = effectiveMinTicker,
        line1BadgesWidth = line1BadgesWidth,
        rightNatural = rightNatural,
    )
    val ticker = tickerMeasurable.measure(Constraints(maxWidth = tickerMaxWidth, maxHeight = constraints.maxHeight))
    val right = rightMeasurable.measure(Constraints(maxWidth = rightMaxWidth, maxHeight = constraints.maxHeight))

    val wrappedRows = wrapBadgeRows(wrappedBadges, badgeMaxWidth, spacing.badgeGapPx)
    val line1Height = maxOf(ticker.height, right.height, line1Badges.maxOfOrNull { it.height } ?: 0)
    val wrappedHeight = wrappedRows.sumOf { spacing.rowGapPx + it.height }
    val height = (line1Height + wrappedHeight).coerceIn(constraints.minHeight, constraints.maxHeight)
    return layout(maxWidth, height) {
        placePrimaryLine1(ticker, line1Badges, right, maxWidth, line1Height, spacing.badgeGapPx)
        placeWrappedBadgeRows(wrappedRows, startY = line1Height, spacing = spacing)
    }
}

private fun partitionLine1Badges(
    badges: List<Placeable>,
    budgetPx: Int,
    badgeGapPx: Int,
): Pair<List<Placeable>, List<Placeable>> {
    val line1 = mutableListOf<Placeable>()
    var usedPx = 0
    for (index in badges.indices) {
        val badge = badges[index]
        val needed = badge.width + badgeGapPx
        if (usedPx + needed <= budgetPx) {
            line1 += badge
            usedPx += needed
        } else {
            return line1 to badges.subList(index, badges.size)
        }
    }
    return line1 to emptyList()
}

private fun resolveLine1Widths(
    available: Int,
    maxLeftPx: Int,
    tickerNatural: Int,
    minTickerPx: Int,
    line1BadgesWidth: Int,
    rightNatural: Int,
): Pair<Int, Int> {
    val leftLimitForNaturalRight = minOf((available - rightNatural).coerceAtLeast(0), maxLeftPx)
    return when {
        rightNatural <= available && tickerNatural + line1BadgesWidth <= leftLimitForNaturalRight ->
            tickerNatural to rightNatural
        rightNatural <= available && minTickerPx + line1BadgesWidth <= leftLimitForNaturalRight ->
            minOf(tickerNatural, leftLimitForNaturalRight - line1BadgesWidth) to rightNatural
        else ->
            minTickerPx to minOf(rightNatural, (available - minTickerPx - line1BadgesWidth).coerceAtLeast(0))
    }
}

private fun wrapBadgeRows(
    badges: List<Placeable>,
    maxWidth: Int,
    badgeGapPx: Int,
): List<BadgeRow> {
    if (badges.isEmpty()) return emptyList()
    val rows = mutableListOf<BadgeRow>()
    var currentRow = mutableListOf<Placeable>()
    var currentWidth = 0
    var currentHeight = 0
    for (badge in badges) {
        val gap = if (currentRow.isEmpty()) 0 else badgeGapPx
        if (currentRow.isNotEmpty() && currentWidth + gap + badge.width > maxWidth) {
            rows += BadgeRow(currentRow, currentHeight)
            currentRow = mutableListOf(badge)
            currentWidth = badge.width
            currentHeight = badge.height
        } else {
            currentRow += badge
            currentWidth += gap + badge.width
            currentHeight = maxOf(currentHeight, badge.height)
        }
    }
    if (currentRow.isNotEmpty()) {
        rows += BadgeRow(currentRow, currentHeight)
    }
    return rows
}

private fun Placeable.PlacementScope.placePrimaryLine1(
    ticker: Placeable,
    line1Badges: List<Placeable>,
    right: Placeable,
    totalWidth: Int,
    line1Height: Int,
    badgeGapPx: Int,
) {
    ticker.placeRelative(0, (line1Height - ticker.height) / 2)
    var x = ticker.width
    for (badge in line1Badges) {
        x += badgeGapPx
        badge.placeRelative(x, (line1Height - badge.height) / 2)
        x += badge.width
    }
    right.placeRelative(totalWidth - right.width, (line1Height - right.height) / 2)
}

private fun Placeable.PlacementScope.placeWrappedBadgeRows(
    rows: List<BadgeRow>,
    startY: Int,
    spacing: PrimaryRowSpacing,
) {
    var y = startY
    for (row in rows) {
        y += spacing.rowGapPx
        var x = 0
        for (badge in row.badges) {
            badge.placeRelative(x, y + (row.height - badge.height) / 2)
            x += badge.width + spacing.badgeGapPx
        }
        y += row.height
    }
}

@Composable
private fun BalanceCardSecondaryRow(
    viewItem: BalanceViewItem2,
    type: BalanceCardSubtitleType,
) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.weight(1f)) {
            BalanceCardSubtitle(viewItem, type)
        }
        Box(modifier = Modifier.padding(start = 16.dp)) {
            if (viewItem.syncedUntilTextValue != null) {
                subhead2_grey(text = viewItem.syncedUntilTextValue, maxLines = 1)
            } else {
                subhead2_grey(
                    text = viewItem.secondaryValue.visibleValue(),
                    dimmed = viewItem.secondaryValue.dimmed,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun BalanceCardSubtitle(
    viewItem: BalanceViewItem2,
    type: BalanceCardSubtitleType,
) {
    viewItem.syncingTextValue?.let {
        subhead2_grey(text = it, maxLines = 1)
        return
    }
    when (type) {
        BalanceCardSubtitleType.Rate -> if (viewItem.exchangeValue.visible) {
            Column {
                subhead2_grey(
                    text = viewItem.exchangeValue.value,
                    dimmed = viewItem.exchangeValue.dimmed,
                    modifier = Modifier.oneLineHeight(ComposeAppTheme.typography.subhead2),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 1,
                )
                if (viewItem.displayDiffOptionType != DisplayDiffOptionType.NONE) {
                    subhead2(
                        text = viewItem.fullDiff,
                        color = diffColor(viewItem.diff),
                        modifier = Modifier.oneLineHeight(ComposeAppTheme.typography.subhead2),
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 1,
                    )
                }
            }
        }

        BalanceCardSubtitleType.CoinName -> subhead2_grey(text = viewItem.wallet.coin.name)
    }
}

@Composable
private fun BalanceCardInfoRow(title: String, value: DeemedValue<String>, fullWidth: Boolean) {
    Row(
        modifier = if (fullWidth) {
            Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
        } else {
            Modifier
                .fillMaxHeight()
                .padding(horizontal = 16.dp)
        },
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (fullWidth) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                subhead2_grey(
                    text = title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    modifier = Modifier.size(15.dp),
                    painter = painterResource(Res.drawable.ic_info_20),
                    contentDescription = null,
                    tint = ComposeAppTheme.colors.iconSecondary,
                )
            }
        } else {
            subhead2_grey(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        subhead2_grey(
            text = value.visibleValue(),
            maxLines = 1,
        )
    }
}

private fun BalanceViewItem2.infoRows(): List<Pair<StringResource, DeemedValue<String>>> = listOfNotNull(
    stackingUnpaid?.let { Res.string.staking_unpaid to it },
    awaitingConfirmations?.let { Res.string.monero_awaiting_confirmations to it },
)

private data class BalanceCardLayout(
    val fullWidth: Boolean,
    val verticalPadding: Dp,
    val mainBlockHeight: Dp,
    val infoBlockHeight: Dp,
    val cardHeight: Dp,
)

private fun BalanceViewItem2.cardLayout(fullWidth: Boolean): BalanceCardLayout {
    val hasDiff = displayDiffOptionType != DisplayDiffOptionType.NONE
    val verticalPadding = if (hasDiff) 12.dp else 16.dp
    val mainBlockHeight = if (hasDiff) 61.dp else 40.dp
    val infoBlockHeight = 46.dp * infoRows().size
    return BalanceCardLayout(
        fullWidth = fullWidth,
        verticalPadding = verticalPadding,
        mainBlockHeight = mainBlockHeight,
        infoBlockHeight = infoBlockHeight,
        cardHeight = mainBlockHeight + infoBlockHeight + verticalPadding + verticalPadding,
    )
}

internal fun DeemedValue<String>.visibleValue(): String = if (visible) value else "*****"

@Composable
private fun WalletIcon(
    viewItem: BalanceViewItem2,
    onClickSyncError: (() -> Unit)?,
    compact: Boolean,
) {
    val syncingProgress = viewItem.syncingProgress

    Box(
        modifier = Modifier
            .width(if (compact) 32.dp else 64.dp)
            .then(if (compact) Modifier else Modifier.fillMaxHeight()),
        contentAlignment = Alignment.Center
    ) {
        CoinIconWithSyncProgress(
            token = viewItem.wallet.token,
            syncingProgress = syncingProgress,
            failedIconVisible = viewItem.failedIconVisible,
            onClickSyncError = onClickSyncError,
            boxSize = if (compact) 32.dp else 40.dp,
            iconSize = 32.dp,
        )
    }
}

fun onSyncErrorClicked(
    viewItem: BalanceViewItem2,
    viewModel: BalanceViewModel,
    navigation: HSNavigation,
    hud: HudMessenger,
) {
    if (viewItem.notSupportedOnPlatform) {
        hud.showNotSupportedOnPlatform()
        return
    }
    when (val syncErrorDetails = viewModel.getSyncErrorDetails(viewItem)) {
        is BalanceViewModel.SyncError.Dialog -> {
            val wallet = syncErrorDetails.wallet
            val errorMessage = syncErrorDetails.errorMessage

            navigation.showSyncErrorDialog(
                wallet,
                errorMessage,
                syncErrorDetails.isBlockedByProvider,
                syncErrorDetails.isDeviceError,
                syncErrorDetails.privateLookup,
            )
        }

        is BalanceViewModel.SyncError.NetworkNotAvailable -> {
            hud.showError(Translator.getString(Res.string.Hud_Text_NoInternet))
        }
    }
}

@Preview
@Composable
private fun BalancePrimaryRowLayoutPreview() {
    ComposeAppTheme {
        Column(
            modifier = Modifier
                .background(ComposeAppTheme.colors.surfacePrimary)
                .padding(16.dp)
        ) {
            BalancePrimaryRowLayout(
                coinCode = "BTC",
                badges = PrimaryRowBadges(),
                primaryValue = DeemedValue("1.23456", false, true),
                fullWidth = true,
                reserveRightTapZone = true,
            )
            VSpacer(12.dp)
            BalancePrimaryRowLayout(
                coinCode = "ETH",
                badges = PrimaryRowBadges(networkBadge = "ERC20", excludedFromTotal = true),
                primaryValue = DeemedValue("12.3456", false, true),
                fullWidth = true,
                reserveRightTapZone = true,
            )
            VSpacer(12.dp)
            Box(modifier = Modifier.width(240.dp)) {
                BalancePrimaryRowLayout(
                    coinCode = "SUPERLONGCUSTOMTOKEN12345",
                    badges = PrimaryRowBadges(networkBadge = "ERC20", excludedFromTotal = true),
                    primaryValue = DeemedValue("1", false, true),
                    fullWidth = true,
                    reserveRightTapZone = true,
                )
            }
            VSpacer(12.dp)
            Box(modifier = Modifier.width(240.dp)) {
                BalancePrimaryRowLayout(
                    coinCode = "ZEC",
                    badges = PrimaryRowBadges(
                        networkBadge = "TRANSPARENT",
                        offline = true,
                        excludedFromTotal = true,
                    ),
                    primaryValue = DeemedValue("1,234,567.890123", false, true),
                    fullWidth = true,
                    reserveRightTapZone = true,
                )
            }
        }
    }
}

@Preview
@Composable
private fun BalanceCardAwaitingConfirmationsPreview() {
    ComposeAppTheme {
        BalanceCard(
            onClick = {},
            onClickSyncError = {},
            viewItem = BalanceViewItem2(
                wallet = WalletFactory.previewWallet(),
                primaryValue = DeemedValue("100", false, true),
                secondaryValue = DeemedValue("$16 500", false, true),
                exchangeValue = DeemedValue("$165,00", false, true),
                fullDiff = "+1,2% (+$1,96)",
                diff = BigDecimal("1.2"),
                displayDiffOptionType = DisplayDiffOptionType.BOTH,
                syncingProgress = SyncingProgress(null, null),
                syncingTextValue = null,
                syncedUntilTextValue = null,
                failedIconVisible = false,
                badge = null,
                errorMessage = null,
                isWatchAccount = false,
                isSwipeToDeleteEnabled = false,
                stackingUnpaid = null,
                awaitingConfirmations = DeemedValue("30 XMR", false, true),
            )
        )
    }
}

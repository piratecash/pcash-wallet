package cash.p.terminal.modules.market.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.settings.MarketMetric
import cash.p.terminal.resources.CoinPage_Favorite
import cash.p.terminal.resources.CoinPage_Unfavorite
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_star_20
import cash.p.terminal.resources.ic_star_filled_20
import cash.p.terminal.ui_compose.components.ExcludedBadge
import cash.p.terminal.ui_compose.components.HsImageCircle
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlin.math.abs
import org.jetbrains.compose.resources.stringResource

/** The app's mask of a balance the user has hidden. */
internal const val HIDDEN_BALANCE = "*****"

private const val SWIPE_THRESHOLD_DP = 42
private const val DIVIDER_START = 48

@Composable
fun MarketRowItem(
    row: MarketRow,
    metric: MarketMetric,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSwipeMetric: (next: Boolean) -> Unit,
    hasSparkline: Boolean,
    modifier: Modifier = Modifier,
    hasDivider: Boolean = true,
) {
    val swipeThreshold = with(LocalDensity.current) { SWIPE_THRESHOLD_DP.dp.toPx() }
    // A wallet row shows the balance, not the metric.
    val metricSwipe = if (row.holding == null) Modifier.swipeBetweenMetrics(swipeThreshold, onSwipeMetric) else Modifier
    Box(modifier.testTag("row").fillMaxWidth().padding(start = 12.dp).heightIn(min = 66.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 66.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .testTag("asset")
                    .weight(1f)
                    .heightIn(min = 66.dp)
                    .then(metricSwipe)
                    .clickable(enabled = row.canOpen, onClick = onOpen),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoinIcon(row.imageUrl)
                Spacer(Modifier.width(6.dp))
                CoinTitle(row, Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                RowTrailing(row, metric, hasSparkline)
            }
            Spacer(Modifier.width(4.dp))
            FavoriteStar(row.isFavorite, onToggleFavorite)
            Spacer(Modifier.width(4.dp))
        }
        if (hasDivider) {
            HorizontalDivider(
                Modifier.align(Alignment.BottomStart).padding(start = DIVIDER_START.dp, end = 12.dp),
                color = ComposeAppTheme.colors.borderDivider,
            )
        }
    }
}

@Composable
private fun CoinIcon(imageUrl: String?) {
    HsImageCircle(
        modifier = Modifier.testTag("icon").size(32.dp).background(ComposeAppTheme.colors.coinPlaceholder, CircleShape),
        url = imageUrl,
    )
}

@Composable
private fun CoinTitle(row: MarketRow, modifier: Modifier = Modifier) {
    Column(modifier.testTag("who"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val isExcluded = row.holding?.isPartlyExcluded == true
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MarketText(
                text = row.symbol,
                style = ComposeAppTheme.typography.headline2,
                color = ComposeAppTheme.colors.textPrimary,
                lineHeight = 19,
                modifier = Modifier.testTag("rowName").weight(1f, fill = !isExcluded),
            )
            if (isExcluded) ExcludedBadge()
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.rank?.let { RankBadge(it) }
            MarketText(
                text = row.name,
                style = ComposeAppTheme.typography.caption,
                color = ComposeAppTheme.colors.textSecondary,
                lineHeight = 18,
                modifier = Modifier.testTag("rowSubtitle"),
            )
        }
    }
}

@Composable
private fun RankBadge(rank: Int) {
    Box(
        modifier = Modifier
            .testTag("rank")
            .defaultMinSize(16.dp, 16.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(ComposeAppTheme.colors.badgeBackground)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        MarketText(
            text = rank.toString(),
            style = ComposeAppTheme.typography.captionSB,
            color = ComposeAppTheme.colors.textSecondary,
            lineHeight = 16,
        )
    }
}

@Composable
private fun RowTrailing(row: MarketRow, metric: MarketMetric, hasSparkline: Boolean) {
    val holding = row.holding
    val cell = holding?.toCell() ?: row.cells[metric] ?: MetricCell(GAP)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (holding == null && hasSparkline) {
            Sparkline(row.sparkline, cell.trend, Modifier.testTag("spark").size(47.4.dp, 29.dp))
            Spacer(Modifier.width(6.dp))
        }
        MetricColumn(cell, holding != null)
    }
}

@Composable
private fun MetricColumn(cell: MetricCell, isHolding: Boolean) {
    val textPrimary = ComposeAppTheme.colors.textPrimary
    Column(
        modifier = Modifier.testTag("rowValue").widthIn(min = 83.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.End,
    ) {
        MarketText(
            text = cell.primary,
            style = ComposeAppTheme.typography.body,
            color = if (!isHolding && cell.secondary == null) cell.trend.color() else textPrimary,
            lineHeight = 19,
            textAlign = TextAlign.End,
        )
        cell.secondary?.let {
            MarketText(
                text = it,
                style = with(ComposeAppTheme.typography) { if (isHolding) subhead2 else caption },
                color = if (isHolding) ComposeAppTheme.colors.textSecondary else cell.trend.color(),
                lineHeight = if (isHolding) 18 else 17,
                textAlign = TextAlign.End,
            )
        }
    }
}

private fun HoldingCell.toCell(): MetricCell =
    if (isHidden) MetricCell(HIDDEN_BALANCE, HIDDEN_BALANCE) else MetricCell(value ?: GAP, amount)

@Composable
private fun FavoriteStar(isFavorite: Boolean, onClick: () -> Unit) {
    MarketIconButton(
        icon = if (isFavorite) Res.drawable.ic_star_filled_20 else Res.drawable.ic_star_20,
        label = stringResource(if (isFavorite) Res.string.CoinPage_Unfavorite else Res.string.CoinPage_Favorite),
        tint = if (isFavorite) ComposeAppTheme.colors.brandDefault else ComposeAppTheme.colors.iconSecondary,
        size = 44.dp, iconSize = 20.dp,
        onClick = onClick,
        modifier = Modifier.testTag("star"),
    )
}

/** Claims only horizontal drags, so vertical scrolling of the list stays untouched. */
private fun Modifier.swipeBetweenMetrics(thresholdPx: Float, onSwipe: (next: Boolean) -> Unit): Modifier =
    pointerInput(thresholdPx, onSwipe) {
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = { if (abs(total) >= thresholdPx) onSwipe(total < 0) },
            onDragCancel = { total = 0f },
        ) { _, delta -> total += delta }
    }

/** The colour follows the change shown next to the line; with none ([Trend.Neutral]) the series decides. */
internal fun Trend.isSparklineUp(points: List<Double>): Boolean = when (this) {
    Trend.Up -> true
    Trend.Down -> false
    Trend.Neutral -> points.last() >= points.first()
}

/** A line of the series with a soft fill; a missing series leaves the place empty. */
@Composable
fun Sparkline(points: List<Double>?, trend: Trend, modifier: Modifier = Modifier, hasEndDot: Boolean = false) {
    if (points == null || points.size < 2) {
        Box(modifier)
        return
    }
    val isUp = trend.isSparklineUp(points)
    val line = if (isUp) ComposeAppTheme.colors.statusSuccess else ComposeAppTheme.colors.statusError
    val fill = if (isUp) ComposeAppTheme.colors.statusSuccess20 else ComposeAppTheme.colors.statusError20
    val transparent = ComposeAppTheme.colors.transparent
    Canvas(modifier) {
        val min = points.min()
        val span = (points.max() - min).takeIf { it > 0 } ?: 1.0
        val pad = 2.dp.toPx()
        val offsets = points.mapIndexed { i, v ->
            Offset(
                x = size.width * i / (points.size - 1),
                y = pad + (size.height - 2 * pad) * (1f - ((v - min) / span).toFloat()),
            )
        }
        val path = Path().apply {
            offsets.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
        }
        val area = Path().apply {
            addPath(path)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(area, Brush.verticalGradient(listOf(fill, transparent)))
        drawPath(path, line, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (hasEndDot) drawCircle(line, 3.dp.toPx(), offsets.last())
    }
}

package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.network.pirate.domain.enity.MasternodeType
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_arrow_right
import cash.p.terminal.resources.ic_close_24
import cash.p.terminal.resources.ic_info_20
import cash.p.terminal.resources.staking_node_active
import cash.p.terminal.resources.staking_node_banned
import cash.p.terminal.resources.staking_node_filter_active
import cash.p.terminal.resources.staking_node_filter_banned
import cash.p.terminal.resources.staking_node_filter_not_found
import cash.p.terminal.resources.staking_node_no_data
import cash.p.terminal.resources.staking_node_not_found
import cash.p.terminal.resources.staking_pool_active
import cash.p.terminal.resources.staking_pool_all
import cash.p.terminal.resources.staking_pool_data_unavailable
import cash.p.terminal.resources.staking_pool_evo_regular
import cash.p.terminal.resources.staking_pool_hint_active
import cash.p.terminal.resources.staking_pool_hint_banned
import cash.p.terminal.resources.staking_pool_hint_none
import cash.p.terminal.resources.staking_pool_hint_not_found
import cash.p.terminal.resources.staking_pool_hint_queue
import cash.p.terminal.resources.staking_pool_hint_unknown
import cash.p.terminal.resources.staking_pool_hint_unknown_rest
import cash.p.terminal.resources.staking_pool_in_queue
import cash.p.terminal.resources.staking_pool_locked
import cash.p.terminal.resources.staking_pool_masternodes
import cash.p.terminal.resources.staking_pool_no_forecast
import cash.p.terminal.resources.staking_pool_overview
import cash.p.terminal.resources.staking_pool_sheet_description
import cash.p.terminal.resources.staking_pool_title
import cash.p.terminal.resources.staking_pool_your_share
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.BottomSheetSurface
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.components.HSCircularProgressIndicator
import cash.p.terminal.ui_compose.components.HsIconButton
import cash.p.terminal.ui_compose.components.plateBackground
import cash.p.terminal.ui_compose.components.plateOutline
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val SHEET_MAX_HEIGHT = 700.dp
private const val SHEET_HEIGHT_FRACTION = .92f
private val FILTER_STATUSES = listOf(
    PoolNodeStatus.QUEUED,
    PoolNodeStatus.BANNED,
    PoolNodeStatus.NOT_FOUND,
    PoolNodeStatus.UNKNOWN,
)

@Composable
internal fun MasternodePoolCard(pool: StakingPoolUi, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    var showSheet by rememberSaveable { mutableStateOf(false) }
    val data = pool as? StakingPoolUi.Data
    val overview = data?.let { stringResource(Res.string.staking_pool_overview, poolStatusText(it.status)) }
    Column(modifier = modifier.padding(horizontal = 16.dp)) {
        PoolCaption(onClick = { showSheet = true })
        StakingTile(
            modifier = Modifier.then(
                if (data != null) {
                    Modifier
                        .clickable(role = Role.Button) { showSheet = true }
                        .semantics(mergeDescendants = true) { contentDescription = overview.orEmpty() }
                } else {
                    Modifier
                }
            ),
        ) {
            when (pool) {
                StakingPoolUi.Loading -> PoolLoader()

                StakingPoolUi.Error -> PoolError(onRetry)
                is StakingPoolUi.Data -> PoolSummaryRows(pool)
            }
        }
    }
    if (showSheet) MasternodePoolSheet(pool, onRetry, onDismiss = { showSheet = false })
}

@Composable
private fun PoolCaption(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .padding(bottom = 12.dp)
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp)
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(Res.string.staking_pool_title),
            style = ComposeAppTheme.typography.body,
            color = ComposeAppTheme.colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Icon(
            painter = painterResource(Res.drawable.ic_info_20),
            contentDescription = null,
            tint = ComposeAppTheme.colors.iconSecondary,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun PoolLoader() {
    Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { HSCircularProgressIndicator() }
}

@Composable
private fun PoolError(onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(Res.string.staking_pool_data_unavailable),
            style = ComposeAppTheme.typography.subhead2,
            color = ComposeAppTheme.colors.textSecondary,
            textAlign = TextAlign.Center,
        )
        ButtonSecondaryDefault(title = stringResource(Res.string.Button_Retry), onClick = onRetry)
    }
}

@Suppress("MultipleEmitters")
@Composable
private fun PoolSummaryRows(pool: StakingPoolUi.Data) {
    PoolPair(pool, Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
    Box(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .height(1.dp)
            .background(ComposeAppTheme.colors.borderDivider)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 46.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(Res.string.staking_pool_evo_regular, pool.counts.evo, pool.counts.regular),
            style = ComposeAppTheme.typography.subhead2,
            color = ComposeAppTheme.colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = poolStatusText(pool.status),
            style = ComposeAppTheme.typography.subhead2,
            color = if (pool.counts.of(PoolNodeStatus.QUEUED) > 0) {
                ComposeAppTheme.colors.statusSuccess
            } else {
                ComposeAppTheme.colors.textSecondary
            },
        )
        Icon(
            painter = painterResource(Res.drawable.ic_arrow_right),
            contentDescription = null,
            tint = ComposeAppTheme.colors.iconSecondary,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun PoolPair(pool: StakingPoolUi.Data, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        PoolFigure(stringResource(Res.string.staking_pool_locked), pool.locked.orEmpty(), Modifier.weight(1f))
        Row(Modifier.weight(1f)) {
            Box(Modifier.width(1.dp).fillMaxHeight().background(ComposeAppTheme.colors.borderDivider))
            val share = pool.share
            PoolFigure(
                label = stringResource(
                    if (share != null) Res.string.staking_pool_your_share else Res.string.staking_pool_masternodes
                ),
                value = share ?: pool.counts.total.toString(),
                modifier = Modifier.padding(start = if (LocalStakingCompact.current) 8.dp else 16.dp),
            )
        }
    }
}

@Composable
private fun PoolFigure(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, style = ComposeAppTheme.typography.subhead2, color = ComposeAppTheme.colors.textSecondary)
        Text(
            text = value,
            style = ComposeAppTheme.typography.body.copy(fontWeight = FontWeight.Medium),
            color = ComposeAppTheme.colors.textPrimary,
            maxLines = 1,
        )
    }
}

@Composable
private fun poolStatusText(status: PoolStatus): String = when (status) {
    PoolStatus.NoForecast -> stringResource(Res.string.staking_pool_no_forecast)
    is PoolStatus.InQueue -> stringResource(Res.string.staking_pool_in_queue, status.queued, status.total)
    is PoolStatus.Active -> stringResource(Res.string.staking_pool_active, status.queued, status.total)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MasternodePoolSheet(pool: StakingPoolUi, onRetry: () -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    TransparentModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        MasternodePoolSheetContent(
            pool = pool,
            onRetry = onRetry,
            onClose = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } },
        )
    }
}

@Composable
internal fun MasternodePoolSheetContent(pool: StakingPoolUi, onRetry: () -> Unit, onClose: () -> Unit) {
    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    val windowHeight = with(density) { windowInfo.containerSize.height.toDp() }
    val height = minOf(SHEET_MAX_HEIGHT, windowHeight * SHEET_HEIGHT_FRACTION)
    BottomSheetSurface(modifier = Modifier.heightIn(max = height)) {
        PoolSheetHeader(onClose)
        Text(
            text = stringResource(Res.string.staking_pool_sheet_description),
            style = ComposeAppTheme.typography.subhead2,
            color = ComposeAppTheme.colors.textSecondary,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        when (pool) {
            StakingPoolUi.Loading -> PoolLoader()
            StakingPoolUi.Error -> PoolError(onRetry)
            is StakingPoolUi.Data -> PoolSheetNodes(pool)
        }
    }
}

@Suppress("MultipleEmitters")
@Composable
private fun ColumnScope.PoolSheetNodes(pool: StakingPoolUi.Data) {
    var filter by remember { mutableStateOf<PoolNodeStatus?>(null) }
    val nodes = remember(pool, filter) { pool.nodes.filter { filter == null || it.status == filter } }
    StakingTile(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 9.dp)) {
        PoolPair(pool, Modifier.padding(12.dp))
    }
    NodesHeader(pool.counts.total, allSelected = filter == null, onAll = { filter = null })
    FilterGrid(pool.counts, filter) { filter = if (filter == it) null else it }
    Text(
        text = filterHint(pool.counts, filter),
        style = ComposeAppTheme.typography.subhead2,
        color = ComposeAppTheme.colors.textSecondary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
    StakingTile(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp).weight(1f, fill = false)) {
        LazyColumn {
            items(nodes.size) { index ->
                if (index > 0) {
                    Box(
                        Modifier
                            .padding(horizontal = 12.dp)
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(ComposeAppTheme.colors.borderDivider)
                    )
                }
                PoolNodeRow(nodes[index])
            }
        }
    }
}

@Composable
private fun PoolSheetHeader(onClose: () -> Unit) {
    Row(
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_info_20),
            contentDescription = null,
            tint = ComposeAppTheme.colors.iconSecondary,
            modifier = Modifier.size(24.dp),
        )
        Text(
            text = stringResource(Res.string.staking_pool_title),
            style = ComposeAppTheme.typography.headline2,
            color = ComposeAppTheme.colors.textPrimary,
            modifier = Modifier.padding(start = 10.dp).weight(1f),
        )
        HsIconButton(onClick = onClose, modifier = Modifier.size(44.dp)) {
            Icon(
                painter = painterResource(Res.drawable.ic_close_24),
                contentDescription = stringResource(Res.string.Button_Close),
                tint = ComposeAppTheme.colors.iconSecondary,
            )
        }
    }
}

@Composable
private fun NodesHeader(total: Int, allSelected: Boolean, onAll: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(Res.string.staking_pool_masternodes),
            style = ComposeAppTheme.typography.headline2,
            color = ComposeAppTheme.colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 50.dp, minHeight = 44.dp)
                .clickable(role = Role.Button, onClick = onAll)
                .semantics { selected = allSelected }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(Res.string.staking_pool_all, total),
                style = ComposeAppTheme.typography.subhead1,
                color = if (allSelected) ComposeAppTheme.colors.textPrimary else ComposeAppTheme.colors.brandDefault,
            )
        }
    }
}

@Composable
private fun FilterGrid(counts: PoolCounts, selected: PoolNodeStatus?, onSelect: (PoolNodeStatus) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        FILTER_STATUSES.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                pair.forEach { status ->
                    FilterChip(status, counts, status == selected, { onSelect(status) }, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun FilterChip(
    status: PoolNodeStatus,
    counts: PoolCounts,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val count = counts.of(status)
    val shape = RoundedCornerShape(12.dp)
    val countText = if (counts.noForecast && status != PoolNodeStatus.UNKNOWN) "—" else count.toString()
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 46.dp)
            .alpha(if (count == 0) .55f else 1f)
            .clip(shape)
            .background(if (selected) ComposeAppTheme.colors.brandDefault15 else plateBackground())
            .then(
                if (selected) Modifier.border(BorderStroke(1.5.dp, ComposeAppTheme.colors.brandDefault), shape)
                else Modifier.plateOutline(shape)
            )
            .clickable(enabled = count > 0, role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(status.filterTitle()),
            style = ComposeAppTheme.typography.subhead2,
            color = ComposeAppTheme.colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = countText,
            style = ComposeAppTheme.typography.headline2,
            color = status.tone(),
        )
    }
}

@Composable
private fun filterHint(counts: PoolCounts, filter: PoolNodeStatus?): String = when (filter) {
    null -> if (counts.noForecast) {
        stringResource(Res.string.staking_pool_hint_none)
    } else {
        val queue = stringResource(Res.string.staking_pool_hint_queue, counts.of(PoolNodeStatus.QUEUED), counts.total)
        val unknown = counts.of(PoolNodeStatus.UNKNOWN)
        if (unknown > 0) "$queue ${stringResource(Res.string.staking_pool_hint_unknown_rest, unknown)}" else queue
    }

    PoolNodeStatus.QUEUED -> stringResource(Res.string.staking_pool_hint_active)
    PoolNodeStatus.BANNED -> stringResource(Res.string.staking_pool_hint_banned)
    PoolNodeStatus.NOT_FOUND -> stringResource(Res.string.staking_pool_hint_not_found)
    PoolNodeStatus.UNKNOWN -> stringResource(Res.string.staking_pool_hint_unknown)
}

@Composable
private fun PoolNodeRow(node: PoolNodeUi) {
    val name = when (node.type) {
        MasternodeType.EVO -> "Evo"
        MasternodeType.REGULAR -> "Regular"
    } + node.number?.let { " #$it" }.orEmpty()
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = name,
                style = ComposeAppTheme.typography.subhead1,
                color = ComposeAppTheme.colors.textPrimary,
            )
            node.locked?.let { NodeCaption(it) }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(node.status.tone()))
                Text(
                    text = stringResource(node.status.nodeTitle()),
                    style = ComposeAppTheme.typography.subhead2,
                    color = node.status.tone(),
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
            node.nextPayment?.let { NodeCaption("≈ $it") }
        }
    }
}

@Composable
private fun NodeCaption(text: String) {
    Text(text, style = ComposeAppTheme.typography.subhead2, color = ComposeAppTheme.colors.textSecondary)
}

@Composable
private fun PoolNodeStatus.tone(): Color = when (this) {
    PoolNodeStatus.QUEUED -> ComposeAppTheme.colors.statusSuccess
    PoolNodeStatus.BANNED -> ComposeAppTheme.colors.statusError
    PoolNodeStatus.NOT_FOUND -> ComposeAppTheme.colors.statusWarning
    PoolNodeStatus.UNKNOWN -> ComposeAppTheme.colors.textSecondary
}

private fun PoolNodeStatus.filterTitle(): StringResource = when (this) {
    PoolNodeStatus.QUEUED -> Res.string.staking_node_filter_active
    PoolNodeStatus.BANNED -> Res.string.staking_node_filter_banned
    PoolNodeStatus.NOT_FOUND -> Res.string.staking_node_filter_not_found
    PoolNodeStatus.UNKNOWN -> Res.string.staking_node_no_data
}

private fun PoolNodeStatus.nodeTitle(): StringResource = when (this) {
    PoolNodeStatus.QUEUED -> Res.string.staking_node_active
    PoolNodeStatus.BANNED -> Res.string.staking_node_banned
    PoolNodeStatus.NOT_FOUND -> Res.string.staking_node_not_found
    PoolNodeStatus.UNKNOWN -> Res.string.staking_node_no_data
}

@Preview(widthDp = 360, heightDp = 360)
@Composable
private fun MasternodePoolCardPreview() {
    StakingPreviewFrame {
        Column {
            MasternodePoolCard(previewPool(), onRetry = {})
            MasternodePoolCard(StakingPoolUi.Error, onRetry = {}, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

@Preview(widthDp = 360, heightDp = 780)
@Composable
private fun MasternodePoolSheetPreview() {
    StakingPreviewFrame {
        MasternodePoolSheetContent(previewPool(), onRetry = {}, onClose = {})
    }
}

@Preview(widthDp = 360, heightDp = 300)
@Composable
private fun MasternodePoolSheetErrorPreview() {
    StakingPreviewFrame {
        MasternodePoolSheetContent(StakingPoolUi.Error, onRetry = {}, onClose = {})
    }
}

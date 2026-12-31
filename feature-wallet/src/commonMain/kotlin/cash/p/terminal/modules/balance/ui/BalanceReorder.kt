package cash.p.terminal.modules.balance.ui

// The drag-and-drop state is adapted from LazyColumnDragAndDropDemo in androidx compose foundation demos.
// Copyright 2023 The Android Open Source Project, licensed under the Apache License, Version 2.0.

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.border
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import cash.p.terminal.modules.balance.BalanceViewItem2
import cash.p.terminal.modules.balance.SyncingProgress
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Button_Done
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.balance_reorder_drop_hint
import cash.p.terminal.resources.balance_reorder_hint
import cash.p.terminal.resources.ic_drag_handle_20
import cash.p.terminal.resources.star_filled_yellow_16
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.HsDivider
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.balance.DeemedValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.math.BigDecimal
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

internal const val BALANCE_HEADER_KEY = "balance_header"

private const val HANDLE_CONTENT_ID = "handle"
private const val HANDLE_MARKER = "\uFFFC"
private const val DIM_ALPHA = 0.4f
private const val SLOT_ROW_ALPHA = 0.12f
private const val AUTO_SCROLL_SPEED = 0.3f
private val ROW_SHAPE = RoundedCornerShape(12.dp)

/** The handle glyph is 20 dp at 16 dp from the edge; its touch area takes the whole row end. */
private val HANDLE_TOUCH_WIDTH = 56.dp

@Stable
internal class BalanceReorderState(
    private val listState: LazyListState,
    private val scope: CoroutineScope,
    private val isAsset: (Any) -> Boolean,
    private val onLift: () -> Boolean,
    private val onMove: (fromKey: String, toKey: String) -> Unit,
    private val maxScrollPerFrame: Float,
    private val edgeDeadZone: Float,
    private val rtl: Boolean,
) {
    var draggingKey by mutableStateOf<String?>(null)
        private set
    var droppedKey by mutableStateOf<String?>(null)
        private set
    val isDragging get() = draggingKey != null

    private val dropOffset = Animatable(0f)
    private var draggedDelta by mutableFloatStateOf(0f)
    private var initialOffset by mutableIntStateOf(0)
    private var orderAtLastMove: List<Any>? = null

    val draggingOffset: Float
        get() = itemInfo(draggingKey)?.let { liftedStart(it.size) - it.offset } ?: 0f
    val droppedOffset: Float get() = dropOffset.value

    private val visibleItems get() = listState.layoutInfo.visibleItemsInfo

    private fun itemInfo(key: Any?) = visibleItems.firstOrNull { it.key == key }

    private val stickyBottom: Int
        get() = itemInfo(BALANCE_HEADER_KEY)?.let { maxOf(it.offset, 0) + it.size } ?: 0

    // A row scrolled under the pinned header is still in the layout but not what the finger touches.
    private fun isUnderHeader(y: Int) =
        itemInfo(BALANCE_HEADER_KEY)?.let { y in maxOf(it.offset, 0) until stickyBottom } == true

    fun isOnHandle(x: Float, width: Int, handleWidth: Float) = if (rtl) x < handleWidth else x > width - handleWidth

    /** Returns whether an asset row was lifted at [offset]. */
    fun onDragStart(offset: Offset): Boolean {
        val y = offset.y.toInt()
        if (isDragging || isUnderHeader(y)) return false
        val item = visibleItems.firstOrNull { isAsset(it.key) && y in it.offset until it.end } ?: return false
        if (!onLift()) return false
        droppedKey = null
        draggingKey = item.key as String
        initialOffset = item.offset
        draggedDelta = 0f
        orderAtLastMove = null
        return true
    }

    fun onDrag(deltaY: Float) {
        draggedDelta += deltaY
        moveOverTarget()
    }

    fun onDragEnd() {
        val key = draggingKey ?: return
        val releasedAt = draggingOffset
        droppedKey = key
        draggingKey = null
        draggedDelta = 0f
        scope.launch {
            dropOffset.snapTo(releasedAt)
            dropOffset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 1f))
            if (droppedKey == key) droppedKey = null
        }
    }

    suspend fun autoScrollWhileDragging() {
        while (true) {
            withFrameNanos { }
            val overshoot = overshoot()
            if (overshoot != 0f) {
                listState.scrollBy((overshoot * AUTO_SCROLL_SPEED).coerceIn(-maxScrollPerFrame, maxScrollPerFrame))
            }
            // Also catches a target passed while the previous move was still waiting for its layout.
            moveOverTarget()
        }
    }

    private fun moveOverTarget() {
        val key = draggingKey ?: return
        val dragging = itemInfo(key) ?: return
        val top = liftedStart(dragging.size)
        val bottom = top + dragging.size
        // A row is passed once the lifted edge facing it strictly crosses its centre: rows of any height
        // then neither swap back nor block the end positions.
        val target = visibleItems.lastOrNull { isAsset(it.key) && it.index > dragging.index && bottom > it.centre }
            ?: visibleItems.firstOrNull { isAsset(it.key) && it.index < dragging.index && top < it.centre }
            ?: return
        // A move is applied to the list on the next layout; repeating it earlier would swap the rows back.
        val order = visibleItems.map { it.key }
        if (order == orderAtLastMove) return
        orderAtLastMove = order
        if (dragging.index == listState.firstVisibleItemIndex || target.index == listState.firstVisibleItemIndex) {
            listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }
        onMove(key, target.key as String)
    }

    // Edges start no closer than where the row was lifted, so a half-hidden row or finger jitter scrolls nothing.
    private fun topEdge() = minOf(stickyBottom, initialOffset).toFloat()

    private fun bottomEdge(size: Int) =
        maxOf(listState.layoutInfo.run { viewportEndOffset - afterContentPadding }, initialOffset + size).toFloat()

    // The lifted row stays on screen; how far the finger goes past an edge drives the auto-scroll instead.
    private fun liftedStart(size: Int): Float =
        (initialOffset + draggedDelta).coerceIn(topEdge(), maxOf(topEdge(), bottomEdge(size) - size))

    private fun overshoot(): Float {
        val dragging = itemInfo(draggingKey) ?: return 0f
        val start = initialOffset + draggedDelta
        val end = start + dragging.size
        return when {
            start < topEdge() - edgeDeadZone -> start - topEdge() + edgeDeadZone
            end > bottomEdge(dragging.size) + edgeDeadZone -> end - bottomEdge(dragging.size) - edgeDeadZone
            else -> 0f
        }
    }

    private val LazyListItemInfo.end get() = offset + size
    private val LazyListItemInfo.centre get() = offset + size / 2f
}

@Composable
internal fun rememberBalanceReorderState(
    listState: LazyListState,
    assetIds: Set<String>,
    onLift: () -> Boolean,
    onMove: (fromKey: String, toKey: String) -> Unit,
): BalanceReorderState {
    val scope = rememberCoroutineScope()
    val assetIdsState = rememberUpdatedState(assetIds)
    val onLiftState = rememberUpdatedState(onLift)
    val onMoveState = rememberUpdatedState(onMove)
    val maxScrollPerFrame = with(LocalDensity.current) { 24.dp.toPx() }
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val state = remember(listState, rtl) {
        BalanceReorderState(
            listState = listState,
            scope = scope,
            isAsset = { it in assetIdsState.value },
            onLift = { onLiftState.value() },
            onMove = { from, to -> onMoveState.value(from, to) },
            maxScrollPerFrame = maxScrollPerFrame,
            edgeDeadZone = touchSlop,
            rtl = rtl,
        )
    }
    LaunchedEffect(state, state.isDragging) {
        if (state.isDragging) state.autoScrollWhileDragging()
    }
    return state
}

internal fun Modifier.reorderContainer(
    state: BalanceReorderState,
    enabled: Boolean,
    handlesShown: Boolean,
): Modifier =
    if (!enabled) {
        this
    } else {
        then(if (handlesShown) Modifier.pointerInput(state) { dragByHandle(state) } else Modifier)
            .pointerInput(state) {
                // The handle detector may own the drag already: end only a drag this detector started.
                var lifted = false
                val drop = {
                    if (lifted) state.onDragEnd()
                    lifted = false
                }
                detectDragGesturesAfterLongPress(
                    onDragStart = { lifted = state.onDragStart(it) },
                    onDrag = { change, amount ->
                        if (lifted) {
                            change.consume()
                            state.onDrag(amount.y)
                        }
                    },
                    onDragEnd = drop,
                    onDragCancel = drop,
                )
            }
    }

// A handle lifts on touch, without the long press; the Initial pass keeps the list from scrolling meanwhile.
private suspend fun PointerInputScope.dragByHandle(state: BalanceReorderState) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    val onHandle = state.isOnHandle(down.position.x, size.width, HANDLE_TOUCH_WIDTH.toPx())
    if (!onHandle || !state.onDragStart(down.position)) return@awaitEachGesture
    down.consume()
    try {
        var change: PointerInputChange? = down
        while (change?.pressed == true) {
            change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
            change?.let {
                state.onDrag(it.positionChange().y)
                it.consume()
            }
        }
    } finally {
        state.onDragEnd()
    }
}

@Composable
internal fun LazyItemScope.BalanceReorderItem(viewItem: BalanceViewItem2, state: BalanceReorderState) {
    when (viewItem.wallet.token.tokenQuery.id) {
        state.draggingKey -> Box(Modifier.zIndex(1f)) {
            BalanceReorderSlot(viewItem)
            BalanceReorderRow(
                viewItem = viewItem,
                lifted = true,
                modifier = Modifier.graphicsLayer { translationY = state.draggingOffset },
            )
        }

        state.droppedKey -> BalanceReorderRow(
            viewItem = viewItem,
            modifier = Modifier
                .zIndex(1f)
                .graphicsLayer { translationY = state.droppedOffset },
        )

        else -> BalanceReorderRow(viewItem, modifier = Modifier.animateItem())
    }
}

@Composable
internal fun BalanceReorderRow(
    viewItem: BalanceViewItem2,
    modifier: Modifier = Modifier,
    lifted: Boolean = false,
) {
    val colors = ComposeAppTheme.colors
    if (lifted) {
        Box(
            modifier = modifier
                .padding(horizontal = 6.dp)
                .shadow(12.dp, ROW_SHAPE)
                .background(colors.surfaceElevated),
        ) {
            BalanceReorderRowContent(viewItem, handleTint = colors.brandDefault)
            Box(Modifier.matchParentSize().border(1.dp, colors.brandDefault, ROW_SHAPE))
        }
    } else {
        Box(modifier.background(colors.surfacePrimary)) {
            BalanceReorderRowContent(viewItem, handleTint = colors.textSecondary)
        }
    }
}

@Composable
private fun BalanceReorderSlot(viewItem: BalanceViewItem2) {
    val fill = ComposeAppTheme.colors.brandDefault15
    val stroke = ComposeAppTheme.colors.brandDefault
    Box {
        Box(
            Modifier
                .matchParentSize()
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .background(fill, ROW_SHAPE)
                .dashedBorder(stroke),
        )
        Box(Modifier.alpha(SLOT_ROW_ALPHA)) {
            BalanceReorderRowContent(viewItem, handleTint = ComposeAppTheme.colors.textSecondary)
        }
    }
}

private fun Modifier.dashedBorder(color: Color): Modifier = drawBehind {
    val width = 1.dp.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(width / 2, width / 2),
        size = Size(size.width - width, size.height - width),
        cornerRadius = CornerRadius(12.dp.toPx()),
        style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
    )
}

@Composable
private fun BalanceReorderRowContent(viewItem: BalanceViewItem2, handleTint: Color) {
    Box(Modifier.fillMaxWidth()) {
        BalanceCardInner(
            viewItem = remember(viewItem) { viewItem.withoutAmounts() },
            type = BalanceCardSubtitleType.Rate,
            fullWidth = true,
        )
        Icon(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp)
                .size(20.dp),
            painter = painterResource(Res.drawable.ic_drag_handle_20),
            contentDescription = null,
            tint = handleTint,
        )
    }
}

private fun BalanceViewItem2.withoutAmounts() = copy(
    primaryValue = DeemedValue(""),
    secondaryValue = DeemedValue(""),
    syncedUntilTextValue = null,
    stackingUnpaid = null,
)

@Composable
internal fun BalanceReorderHint(dropping: Boolean, modifier: Modifier = Modifier) {
    val colors = ComposeAppTheme.colors
    Surface(modifier = modifier, color = colors.backgroundBase) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                modifier = Modifier.size(16.dp),
                painter = painterResource(Res.drawable.star_filled_yellow_16),
                contentDescription = null,
                tint = colors.statusWarning,
            )
            if (dropping) {
                HintText(stringResource(Res.string.balance_reorder_drop_hint))
            } else {
                HintTextWithHandle(stringResource(Res.string.balance_reorder_hint, HANDLE_MARKER))
            }
        }
    }
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        style = ComposeAppTheme.typography.subhead2,
        color = ComposeAppTheme.colors.textSecondary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun HintTextWithHandle(text: String) {
    val parts = text.split(HANDLE_MARKER)
    val handleSize = with(LocalDensity.current) { 20.dp.toSp() }
    Text(
        text = buildAnnotatedString {
            append(parts.first())
            if (parts.size > 1) {
                appendInlineContent(HANDLE_CONTENT_ID)
                append(parts[1])
            }
        },
        inlineContent = mapOf(
            HANDLE_CONTENT_ID to InlineTextContent(
                Placeholder(handleSize, handleSize, PlaceholderVerticalAlign.TextCenter),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_drag_handle_20),
                    contentDescription = null,
                    tint = ComposeAppTheme.colors.textSecondary,
                )
            },
        ),
        style = ComposeAppTheme.typography.subhead2,
        color = ComposeAppTheme.colors.textSecondary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Lays the footer over [content]; the bottom padding lets the last asset scroll above it. */
@Composable
internal fun BalanceReorderFrame(
    reordering: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    content: @Composable (bottomPadding: Dp) -> Unit,
) {
    var footerHeight by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize()) {
        content(if (reordering) with(LocalDensity.current) { footerHeight.toDp() } else 0.dp)
        AnimatedVisibility(
            visible = reordering,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            BalanceReorderFooter(
                onCancel = onCancel,
                onConfirm = onConfirm,
                modifier = Modifier.onSizeChanged { footerHeight = it.height },
            )
        }
    }
}

@Composable
internal fun BalanceReorderFooter(
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ComposeAppTheme.colors.backgroundBase)
            // A hit target, so touches on the blank padding do not reach the rows hidden beneath.
            .pointerInput(Unit) {}
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        HsDivider(thickness = 1.dp)
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ButtonPrimaryTransparent(
                modifier = Modifier.weight(1f),
                title = stringResource(Res.string.Button_Cancel),
                onClick = onCancel,
            )
            ButtonPrimaryYellow(
                modifier = Modifier.weight(1f),
                title = stringResource(Res.string.Button_Done),
                onClick = onConfirm,
            )
        }
    }
}

/** Dims [content] and makes it inert to taps, focus and accessibility while [active]. */
@Composable
internal fun DimmedWhile(active: Boolean, content: @Composable () -> Unit) {
    val inert = if (active) {
        Modifier
            .clearAndSetSemantics {}
            .focusProperties { onEnter = { cancelFocusChange() } }
            .focusGroup()
    } else {
        Modifier
    }
    Box(Modifier.alpha(if (active) DIM_ALPHA else 1f).then(inert)) {
        content()
        if (active) {
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures() })
        }
    }
}

@Preview
@Composable
private fun BalanceReorderHintPreview() {
    ComposeAppTheme {
        Column {
            BalanceReorderHint(dropping = false)
            BalanceReorderHint(dropping = true)
        }
    }
}

@Preview
@Composable
private fun BalanceReorderFooterPreview() {
    ComposeAppTheme {
        BalanceReorderFooter(onCancel = {}, onConfirm = {})
    }
}

@Preview
@Composable
private fun BalanceReorderRowPreview() {
    ComposeAppTheme {
        val item = previewItem()
        Column(Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            BalanceReorderRow(item)
            BalanceReorderRow(item, lifted = true)
            BalanceReorderSlot(item)
        }
    }
}

private fun previewItem() = BalanceViewItem2(
    wallet = WalletFactory.previewWallet(),
    primaryValue = DeemedValue("12 400"),
    exchangeValue = DeemedValue("$165.00"),
    diff = BigDecimal("1.2"),
    fullDiff = "+1.2% (+$196)",
    secondaryValue = DeemedValue("$604"),
    syncingProgress = SyncingProgress(null, null),
    syncingTextValue = null,
    syncedUntilTextValue = null,
    failedIconVisible = false,
    badge = "BEP20",
    errorMessage = null,
    isWatchAccount = false,
    isSwipeToDeleteEnabled = false,
    displayDiffOptionType = DisplayDiffOptionType.BOTH,
    stackingUnpaid = null,
)

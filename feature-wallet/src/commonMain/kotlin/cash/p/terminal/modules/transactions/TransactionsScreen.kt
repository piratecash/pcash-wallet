package cash.p.terminal.modules.transactions

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.coin_placeholder
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewMode
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.offline.rememberOfflineGatedAction
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.modules.transactions.poison_status.PoisonStatusBadge
import cash.p.terminal.modules.transactions.poison_status.SmartMiddleAddressText
import cash.p.terminal.modules.transactions.poison_status.SmartMiddleInfoSheet
import cash.p.terminal.modules.transactions.poison_status.TransactionStatusesInfoSheet
import cash.p.terminal.strings.helpers.SmartMiddleFinder
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonSecondary
import cash.p.terminal.ui_compose.components.ColumnUniversal
import cash.p.terminal.ui_compose.components.HSCircularProgressIndicator
import cash.p.terminal.ui_compose.components.HeaderStick
import cash.p.terminal.ui_compose.components.HsImage
import cash.p.terminal.ui_compose.components.ScrollableTabs
import cash.p.terminal.ui_compose.components.SectionUniversalItem
import cash.p.terminal.ui_compose.components.TabItem
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.placeholderPainter
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui.compose.components.coinIconPlate
import cash.p.terminal.ui_compose.entities.SectionItemPosition
import cash.p.terminal.ui_compose.sectionItemBorder
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.resources.TransactionInfo_SpeedUp
import cash.p.terminal.resources.Transactions_Hide
import cash.p.terminal.resources.ic_arrow_return_20
import cash.p.terminal.resources.ic_attention_24
import cash.p.terminal.resources.ic_double_spend_20
import cash.p.terminal.resources.ic_eye_off
import cash.p.terminal.resources.ic_lock_20
import cash.p.terminal.resources.ic_unlock_20
import cash.p.terminal.resources.offline_signed_title
import cash.p.terminal.resources.show_all_transactions

fun LazyListScope.transactionsHiddenBlock(
    shortBlock: Boolean,
    onShowAllTransactionsClicked: () -> Unit
) {
    item {
        Column(
            modifier = Modifier
                .padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!shortBlock) {
                Box(
                    modifier = Modifier
                        .size(100.dp)
                        .background(
                            color = ComposeAppTheme.colors.surfacePlaceholder,
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        modifier = Modifier.size(48.dp),
                        painter = painterResource(Res.drawable.ic_eye_off),
                        contentDescription = "transactions hidden",
                        tint = ComposeAppTheme.colors.iconSecondary
                    )
                }
                Spacer(Modifier.height(32.dp))
                subhead2_grey(
                    text = stringResource(Res.string.Transactions_Hide),
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                subhead2_grey(
                    text = "*****",
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(32.dp))
            ButtonPrimaryYellow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
                title = stringResource(Res.string.show_all_transactions),
                onClick = onShowAllTransactionsClicked
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
fun LazyListScope.transactionList(
    transactionsMap: Map<String, List<TransactionViewItem>>,
    willShow: (TransactionViewItem) -> Unit,
    isItemBalanceHidden: (TransactionViewItem) -> Boolean,
    onSensitiveValueClick: (TransactionViewItem) -> Unit,
    onClick: (TransactionViewItem) -> Unit,
    onBottomReached: () -> Unit,
    stickyDateHeaders: Boolean = true,
    onSpeedUpClick: ((TransactionViewItem) -> Unit)? = null,
) {
    val bottomReachedUid = getBottomReachedUid(transactionsMap)

    transactionsMap.forEach { (dateHeader, transactions) ->
        val dateHeaderContent: @Composable () -> Unit = { HeaderStick(text = dateHeader) }
        if (stickyDateHeaders) {
            stickyHeader { dateHeaderContent() }
        } else {
            item { dateHeaderContent() }
        }

        val itemsCount = transactions.size
        val singleElement = itemsCount == 1

        itemsIndexed(
            items = transactions,
            key = { _, item ->
                item.uid
            }
        ) { index, item ->
            val position: SectionItemPosition = when {
                singleElement -> SectionItemPosition.Single
                index == 0 -> SectionItemPosition.First
                index == itemsCount - 1 -> SectionItemPosition.Last
                else -> SectionItemPosition.Middle
            }

            val shouldShowAmount = !isItemBalanceHidden(item)

            Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                TransactionCell(
                    item = item,
                    position = position,
                    showAmount = shouldShowAmount,
                    onValueClick = {
                        onSensitiveValueClick(item)
                    },
                    onClick = {
                        onClick(item)
                    },
                    onSpeedUpClick = onSpeedUpClick?.let { { it(item) } },
                )
            }

            willShow.invoke(item)

            if (item.uid == bottomReachedUid) {
                onBottomReached.invoke()
            }
        }

        item {
            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    item {
        Spacer(modifier = Modifier.height(20.dp))
    }
}

private fun getBottomReachedUid(transactionsMap: Map<String, List<TransactionViewItem>>): String? {
    val txList = transactionsMap.values.flatten()
    //get index not exact bottom but near to the bottom, to make scroll smoother
    val index = if (txList.size > 4) txList.size - 4 else 0

    return txList.getOrNull(index)?.uid
}

private enum class TransactionCellDialog { Statuses, SmartMiddle }

private class TransactionCardCallbacks(
    val onValueClick: () -> Unit,
    val onPreviewClick: () -> Unit,
    val onShowStatusesInfo: () -> Unit,
    val onShowSmartMiddleInfo: () -> Unit,
    val onSpeedUpClick: (() -> Unit)?,
)

@Composable
fun TransactionCell(
    item: TransactionViewItem,
    position: SectionItemPosition,
    showAmount: Boolean = item.showAmount,
    onValueClick: () -> Unit,
    onClick: () -> Unit,
    previewMode: Boolean = false,
    onSpeedUpClick: (() -> Unit)? = null,
) {
    var activeDialog by remember { mutableStateOf<TransactionCellDialog?>(null) }

    if (!previewMode) {
        TransactionCellDialogs(activeDialog = activeDialog, onDismiss = { activeDialog = null })
    }
    val divider = position == SectionItemPosition.Middle || position == SectionItemPosition.Last
    SectionUniversalItem(borderTop = divider) {
        Box(
            modifier = Modifier
                .transactionCardModifier(position, ComposeAppTheme.colors.borderDefault)
                .clickable(onClick = onClick)
        ) {
            item.amlStatus?.let { AmlStatusStripe(it) }
            if (item.amlStatus == AmlStatus.Loading) {
                AmlLoadingIndicator()
            }
            TransactionCardBody(
                item = item,
                showAmount = showAmount,
                previewMode = previewMode,
                callbacks = TransactionCardCallbacks(
                    onValueClick = onValueClick,
                    onPreviewClick = onClick,
                    onShowStatusesInfo = { activeDialog = TransactionCellDialog.Statuses },
                    onShowSmartMiddleInfo = { activeDialog = TransactionCellDialog.SmartMiddle },
                    onSpeedUpClick = onSpeedUpClick,
                ),
            )
        }
    }
}

@Composable
private fun TransactionCellDialogs(
    activeDialog: TransactionCellDialog?,
    onDismiss: () -> Unit,
) {
    when (activeDialog) {
        TransactionCellDialog.Statuses -> TransactionStatusesInfoSheet(onDismiss = onDismiss)
        TransactionCellDialog.SmartMiddle -> SmartMiddleInfoSheet(onDismiss = onDismiss)
        null -> Unit
    }
}

private fun Modifier.transactionCardModifier(
    position: SectionItemPosition,
    borderColor: Color,
): Modifier {
    val clipModifier = when (position) {
        SectionItemPosition.First -> Modifier.clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
        SectionItemPosition.Last -> Modifier.clip(RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp))
        SectionItemPosition.Single -> Modifier.clip(RoundedCornerShape(12.dp))
        SectionItemPosition.Middle -> Modifier.clipToBounds()
    }
    val borderModifier = if (position != SectionItemPosition.Single) {
        Modifier.sectionItemBorder(1.dp, borderColor, 12.dp, position)
    } else {
        Modifier.border(1.dp, borderColor, RoundedCornerShape(12.dp))
    }
    return fillMaxSize().then(clipModifier).then(borderModifier)
}

private fun transactionScamBlurModifier(isScam: Boolean): Modifier = when {
    isScam && supportsBlur -> Modifier.blur(3.dp)
    isScam -> Modifier.alpha(0.15f)
    else -> Modifier
}

@Composable
private fun TransactionCardBody(
    item: TransactionViewItem,
    showAmount: Boolean,
    previewMode: Boolean,
    callbacks: TransactionCardCallbacks,
) {
    val isScam = item.poisonStatus == PoisonStatus.SUSPICIOUS
    val blurModifier = transactionScamBlurModifier(isScam)
    val smartMiddleActive = item.smartMiddleEnabled && !isScam
    val onHighlightClick: (() -> Unit)? = if (!previewMode && !isScam) callbacks.onShowSmartMiddleInfo else null
    val onInfoClick: () -> Unit = { if (previewMode) callbacks.onPreviewClick() else callbacks.onShowStatusesInfo() }

    ColumnUniversal(modifier = Modifier.fillMaxSize()) {
        Row {
            TransactionIconBox(item)
            TransactionContentRow(
                item = item,
                showAmount = showAmount,
                onValueClick = callbacks.onValueClick,
                modifier = blurModifier,
            )
        }
        if (item.addressPoisoningViewMode == AddressPoisoningViewMode.STANDARD) {
            TransactionStandardSection(
                item = item,
                showAmount = showAmount,
                smartMiddleEnabled = smartMiddleActive,
                isScam = isScam,
                onHighlightClick = onHighlightClick,
                onInfoClick = onInfoClick,
            )
        } else {
            VSpacer(11.dp)
            TransactionCardDivider()
            VSpacer(6.dp)
            TransactionCompactFooter(
                item = item,
                showAmount = showAmount,
                smartMiddleEnabled = smartMiddleActive,
                onInfoClick = onInfoClick,
                onHighlightClick = onHighlightClick,
            )
        }
        if (item.speedUpWallet != null && callbacks.onSpeedUpClick != null) {
            GatedSpeedUpRow(wallet = item.speedUpWallet, onClick = callbacks.onSpeedUpClick)
        }
    }
}

/** Offline mode is read at the click: the row outlives its changes. */
@Composable
private fun GatedSpeedUpRow(wallet: Wallet, onClick: () -> Unit) {
    val offlineOperationGate = koinInject<OfflineOperationGate>()
    val offlineGatedAction = rememberOfflineGatedAction(wallet)
    SpeedUpRow(
        onClick = {
            offlineGatedAction.onClick(offlineOperationGate.availability(wallet, enabled = true), onClick)
        }
    )
    offlineGatedAction.Sheet()
}

@Composable
internal fun SpeedUpRow(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        ButtonSecondary(onClick = onClick, modifier = Modifier.height(32.dp)) {
            subhead2_leah(text = stringResource(Res.string.TransactionInfo_SpeedUp), maxLines = 1)
        }
    }
}

@Preview
@Composable
private fun SpeedUpRowPreview() {
    ComposeAppTheme {
        SpeedUpRow(onClick = {})
    }
}

@Composable
private fun TransactionCardDivider() {
    HorizontalDivider(
        thickness = 1.dp,
        color = ComposeAppTheme.colors.borderDivider,
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}

@Composable
private fun TransactionStandardSection(
    item: TransactionViewItem,
    showAmount: Boolean,
    smartMiddleEnabled: Boolean,
    isScam: Boolean,
    onHighlightClick: (() -> Unit)?,
    onInfoClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (!item.subtitleHidden) {
            VSpacer(6.dp)
            TransactionStandardSubtitle(
                item = item,
                showAmount = showAmount,
                smartMiddleEnabled = smartMiddleEnabled,
                onHighlightClick = onHighlightClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(transactionScamBlurModifier(isScam))
                    .padding(horizontal = 12.dp),
            )
        }
        VSpacer(11.dp)
        TransactionCardDivider()
        TransactionFooter(
            item = item,
            showAmount = showAmount,
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 5.dp),
            onInfoClick = onInfoClick,
        )
    }
}

@Composable
private fun SmartMiddleSubtitleText(
    addressSubtitle: TransactionAddressSubtitle,
    smartMiddleEnabled: Boolean,
    compact: Boolean,
    style: TextStyle,
    color: Color,
    onHighlightClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val parts = remember(addressSubtitle.rawAddress, smartMiddleEnabled, compact) {
        SmartMiddleFinder.formatShortened(
            address = addressSubtitle.rawAddress,
            smartMiddleEnabled = smartMiddleEnabled,
            compact = compact,
        )
    }
    SmartMiddleAddressText(
        parts = parts,
        style = style,
        color = color,
        prefix = addressSubtitle.prefix,
        suffix = addressSubtitle.suffix,
        compact = compact,
        maxLines = maxLines,
        overflow = overflow,
        onHighlightClick = onHighlightClick,
        modifier = modifier,
    )
}

@Composable
private fun TransactionStandardSubtitle(
    item: TransactionViewItem,
    showAmount: Boolean,
    smartMiddleEnabled: Boolean,
    onHighlightClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val addressSubtitle = item.subtitleAddress
    if (showAmount && addressSubtitle != null) {
        SmartMiddleSubtitleText(
            addressSubtitle = addressSubtitle,
            smartMiddleEnabled = smartMiddleEnabled,
            compact = false,
            style = ComposeAppTheme.typography.body,
            color = ComposeAppTheme.colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            onHighlightClick = onHighlightClick,
            modifier = modifier,
        )
    } else {
        body_leah(
            text = if (showAmount) item.subtitle else "*****",
            modifier = modifier,
            maxLines = 1,
        )
    }
}

@Composable
private fun TransactionCompactFooter(
    item: TransactionViewItem,
    showAmount: Boolean,
    smartMiddleEnabled: Boolean,
    onInfoClick: () -> Unit,
    onHighlightClick: (() -> Unit)?,
) {
    val addressSubtitle = item.subtitleAddress
    val smartMiddleContent: (@Composable () -> Unit)? = if (showAmount && addressSubtitle != null) {
        {
            SmartMiddleSubtitleText(
                addressSubtitle = addressSubtitle,
                smartMiddleEnabled = smartMiddleEnabled,
                compact = true,
                style = ComposeAppTheme.typography.subhead2,
                color = ComposeAppTheme.colors.textSecondary,
                onHighlightClick = onHighlightClick,
            )
        }
    } else {
        null
    }
    TransactionFooter(
        item = item,
        showAmount = showAmount,
        poisonText = when {
            item.subtitleHidden -> null
            showAmount -> item.subtitle
            else -> "*****"
        },
        modifier = Modifier.padding(horizontal = 12.dp),
        onInfoClick = onInfoClick,
        smartMiddleContent = smartMiddleContent,
    )
}

@Composable
private fun TransactionFooter(
    item: TransactionViewItem,
    showAmount: Boolean,
    onInfoClick: () -> Unit,
    modifier: Modifier = Modifier,
    poisonText: String? = null,
    smartMiddleContent: (@Composable () -> Unit)? = null,
) {
    val statusValue = item.statusValue
    if (statusValue != null) {
        Text(
            text = if (showAmount) statusValue.value else "*****",
            style = ComposeAppTheme.typography.subhead2,
            color = statusValue.color.compose(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier.fillMaxWidth(),
        )
        return
    }

    PoisonStatusBadge(
        poisonStatus = item.poisonStatus,
        text = poisonText,
        modifier = modifier,
        onInfoClick = onInfoClick,
        textContent = smartMiddleContent,
    )
}

@Composable
private fun Modifier.transactionIconShape(rectangle: Boolean): Modifier =
    if (rectangle) clip(RoundedCornerShape(CornerSize(4.dp))) else coinIconPlate()

@Composable
private fun TransactionIconBox(item: TransactionViewItem) {
    Box(
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .size(42.dp)
            .alpha(if (item.spam) 0.5f else 1f),
        contentAlignment = Alignment.Center
    ) {
        item.progress?.let { progress ->
            HSCircularProgressIndicator(progress)
        }
        when (val icon = item.icon) {
            TransactionViewItem.Icon.Failed -> {
                Icon(
                    painter = painterResource(Res.drawable.ic_attention_24),
                    tint = ComposeAppTheme.colors.statusError,
                    contentDescription = null
                )
            }

            is TransactionViewItem.Icon.Platform -> {
                Icon(
                    modifier = Modifier.size(32.dp).coinIconPlate(),
                    painter = icon.iconRes?.let { painterResource(it) }
                        ?: placeholderPainter(Res.drawable.coin_placeholder),
                    tint = ComposeAppTheme.colors.iconPrimary,
                    contentDescription = null
                )
            }

            is TransactionViewItem.Icon.Regular -> {
                HsImage(
                    modifier = Modifier
                        .size(32.dp)
                        .transactionIconShape(icon.rectangle),
                    url = icon.url,
                    alternativeUrl = icon.alternativeUrl,
                    placeholder = icon.placeholder
                )
            }

            is TransactionViewItem.Icon.Double -> {
                val frontShape =
                    if (icon.front.rectangle) RoundedCornerShape(CornerSize(4.dp)) else CircleShape
                HsImage(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(top = 4.dp, start = 6.dp)
                        .size(24.dp)
                        .transactionIconShape(icon.back.rectangle),
                    url = icon.back.url,
                    alternativeUrl = icon.back.alternativeUrl,
                    placeholder = icon.back.placeholder,
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bottom = 4.5.dp, end = 6.5.dp)
                        .size(24.dp)
                        .clip(frontShape)
                        .background(ComposeAppTheme.colors.backgroundBase)
                )

                HsImage(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bottom = 4.dp, end = 6.dp)
                        .size(24.dp)
                        .transactionIconShape(icon.front.rectangle),
                    url = icon.front.url,
                    alternativeUrl = icon.front.alternativeUrl,
                    placeholder = icon.front.placeholder,
                )
            }

            is TransactionViewItem.Icon.ImageResource -> {
                Icon(
                    modifier = Modifier.size(32.dp),
                    painter = painterResource(icon.resourceId),
                    tint = ComposeAppTheme.colors.iconPrimary,
                    contentDescription = null
                )
            }
        }
    }
}

@Composable
private fun TransactionContentRow(
    item: TransactionViewItem,
    showAmount: Boolean,
    onValueClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .padding(end = 16.dp)
            .alpha(if (item.spam) 0.5f else 1f),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            body_leah(
                text = item.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (showAmount) item.formattedTime else "*****",
                style = ComposeAppTheme.typography.subhead2,
                color = ComposeAppTheme.colors.textSecondaryDimmed,
                maxLines = 1,
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onValueClick,
                )
            )
        }
        Column(
            modifier = Modifier.wrapContentWidth(),
            verticalArrangement = Arrangement.spacedBy(1.dp),
            horizontalAlignment = Alignment.End
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                item.primaryValue?.let { coloredValue ->
                    Text(
                        text = if (showAmount) coloredValue.value else "*****",
                        style = ComposeAppTheme.typography.body,
                        color = coloredValue.color.compose(),
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 1,
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onValueClick,
                        )
                    )
                }

                if (item.doubleSpend) {
                    Image(
                        modifier = Modifier.padding(start = 6.dp),
                        painter = painterResource(Res.drawable.ic_double_spend_20),
                        contentDescription = null
                    )
                }
                item.locked?.let { locked ->
                    Image(
                        modifier = Modifier.padding(start = 6.dp),
                        painter = painterResource(if (locked) Res.drawable.ic_lock_20 else Res.drawable.ic_unlock_20),
                        contentDescription = null
                    )
                }
                if (item.sentToSelf) {
                    Image(
                        modifier = Modifier.padding(start = 6.dp),
                        painter = painterResource(Res.drawable.ic_arrow_return_20),
                        contentDescription = null
                    )
                }
            }
            if (item.primaryValue != null || item.secondaryValue != null) {
                Text(
                    text = if (showAmount) item.secondaryValue?.value.orEmpty() else "*****",
                    style = ComposeAppTheme.typography.subhead2,
                    color = item.secondaryValue?.color?.compose() ?: Color.Unspecified,
                    maxLines = 1,
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onValueClick,
                    )
                )
            }
        }
    }
}

@Composable
private fun AmlStatusStripe(
    status: AmlStatus
) {
    if (status == AmlStatus.Loading) return
    Box(
        modifier = Modifier
            .size(28.dp)
            .graphicsLayer {
                translationX = -14.dp.toPx()
                translationY = -14.dp.toPx()
                rotationZ = 45f
            }
            .clip(RoundedCornerShape(topStart = 12.dp))
            .background(status.riskColor())
    )
}

@Composable
private fun AmlLoadingIndicator() {
    Box(
        modifier = Modifier
            .padding(8.dp)
    ) {
        CircularProgressIndicator(
            modifier = Modifier
                .size(12.dp),
            color = ComposeAppTheme.colors.textSecondary,
            strokeWidth = 1.5.dp
        )
    }
}

@Composable
internal fun TransactionCellPreviewContent(item: TransactionViewItem) {
    ComposeAppTheme {
        Box(
            modifier = Modifier
                .wrapContentHeight()
                .padding(horizontal = 16.dp)
        ) {
            TransactionCell(
                item = item,
                position = SectionItemPosition.Middle,
                onValueClick = {},
                onClick = {}
            )
        }
    }
}



@Composable
fun FilterTypeTabs(
    filterTypes: List<Filter<FilterTransactionType>>,
    offlineSignedSelected: Boolean,
    onTransactionTypeClick: (FilterTransactionType) -> Unit,
    onOfflineSignedClick: (() -> Unit)? = null,
) {
    val tabItems = buildList<TabItem<TransactionsTab>> {
        filterTypes.forEach {
            add(
                TabItem(
                    title = stringResource(it.item.title),
                    selected = it.selected && !offlineSignedSelected,
                    item = TransactionsTab.Regular(it.item),
                )
            )
        }
        if (onOfflineSignedClick != null) {
            add(
                TabItem(
                    title = stringResource(Res.string.offline_signed_title),
                    selected = offlineSignedSelected,
                    item = TransactionsTab.OfflineSigned,
                )
            )
        }
    }

    ScrollableTabs(tabItems) { tab ->
        when (tab) {
            is TransactionsTab.Regular -> onTransactionTypeClick(tab.type)
            TransactionsTab.OfflineSigned -> onOfflineSignedClick?.invoke()
        }
    }
}

data class Filter<T>(val item: T, val selected: Boolean)

private sealed interface TransactionsTab {
    data class Regular(val type: FilterTransactionType) : TransactionsTab
    data object OfflineSigned : TransactionsTab
}

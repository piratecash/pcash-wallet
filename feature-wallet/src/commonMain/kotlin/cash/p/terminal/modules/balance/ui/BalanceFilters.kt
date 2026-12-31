package cash.p.terminal.modules.balance.ui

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.displayoptions.DisplayPricePeriod
import cash.p.terminal.resources.Balance_Sort_PopupTitle
import cash.p.terminal.resources.ManageCoins_title
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.display_options_price_period
import cash.p.terminal.resources.ic_balance_chevron_down_16
import cash.p.terminal.resources.ic_manage_2
import cash.p.terminal.resources.icon_binocule_24
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui_compose.Select
import cash.p.terminal.ui_compose.components.AlertGroup
import cash.p.terminal.ui_compose.components.AppSelectorDialog
import cash.p.terminal.ui_compose.components.AppSelectorItem
import cash.p.terminal.ui_compose.components.balanceSurfaceIndication
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.BalanceSortType
import java.util.Locale
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

internal data class BalanceSortMenu(val sort: Select<BalanceSortType>, val manualAvailable: Boolean)

@Composable
internal fun BalanceFilters(
    sortMenu: BalanceSortMenu,
    displayDiffOptionType: DisplayDiffOptionType,
    displayPricePeriod: DisplayPricePeriod,
    isWatchAccount: Boolean,
    onSelectSortType: (BalanceSortType) -> Unit,
    onDisplayPricePeriod: (DisplayPricePeriod) -> Unit,
    onSettingsClick: () -> Unit,
) {
    Surface(color = ComposeAppTheme.colors.backgroundBase) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BalanceSortingSelector(
                sortMenu = sortMenu,
                onSelectSortType = onSelectSortType,
            )
            Spacer(Modifier.weight(1f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isWatchAccount) {
                    Image(
                        modifier = Modifier.size(24.dp),
                        painter = painterResource(Res.drawable.icon_binocule_24),
                        contentDescription = null,
                    )
                    Spacer(
                        Modifier.size(
                            if (displayDiffOptionType == DisplayDiffOptionType.NONE) 4.dp else 8.dp
                        )
                    )
                }
                if (displayDiffOptionType != DisplayDiffOptionType.NONE) {
                    PricePeriodSelector(
                        displayPricePeriod = displayPricePeriod,
                        onDisplayPricePeriod = onDisplayPricePeriod,
                    )
                    Spacer(Modifier.size(4.dp))
                }
                FilterSettingsButton(onClick = onSettingsClick)
            }
        }
    }
}

@Composable
private fun BalanceSortingSelector(
    sortMenu: BalanceSortMenu,
    onSelectSortType: (BalanceSortType) -> Unit,
) {
    val sort = sortMenu.sort
    var showDialog by remember { mutableStateOf(false) }
    FilterButton(
        label = TranslatableString.ResString(sort.selected.getTitleRes()).getString(),
        onClick = { showDialog = true },
    )
    if (showDialog) {
        AppSelectorDialog(
            title = stringResource(Res.string.Balance_Sort_PopupTitle),
            items = sort.options.map {
                AppSelectorItem(TranslatableString.ResString(it.getTitleRes()).getString(), it == sort.selected, it)
            },
            onDismiss = { showDialog = false },
            onSelect = onSelectSortType,
            row = { BalanceSortRow(it, sortMenu.manualAvailable) },
        )
    }
}

@Composable
private fun BalanceSortRow(item: AppSelectorItem<BalanceSortType>, manualSortAvailable: Boolean) {
    val colors = ComposeAppTheme.colors
    val isManual = item.item == BalanceSortType.Manual
    Text(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        text = buildAnnotatedString {
            if (isManual) {
                withStyle(SpanStyle(color = colors.statusWarning)) { append("★ ") }
            }
            append(item.title)
        },
        style = ComposeAppTheme.typography.body,
        color = when {
            item.selected -> colors.brandDefault
            isManual && !manualSortAvailable -> colors.textDisabled
            else -> colors.textPrimary
        },
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun PricePeriodSelector(
    displayPricePeriod: DisplayPricePeriod,
    onDisplayPricePeriod: (DisplayPricePeriod) -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }
    val locale = Locale.getDefault()
    FilterButton(
        label = displayPricePeriod.shortForm.getString().lowercase(locale),
        onClick = { showDialog = true },
    )
    if (showDialog) {
        AlertGroup(
            title = Res.string.display_options_price_period,
            select = Select(displayPricePeriod, DisplayPricePeriod.entries),
            onSelect = { selected ->
                onDisplayPricePeriod(selected)
                showDialog = false
            },
            onDismiss = { showDialog = false },
        )
    }
}

@Composable
private fun FilterButton(
    label: String,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(100.dp))
                .background(ComposeAppTheme.colors.buttonSecondaryFilledBackground)
                .border(
                    width = 1.dp,
                    color = ComposeAppTheme.colors.buttonSecondaryFilledBorder,
                    shape = RoundedCornerShape(100.dp),
                )
                .balanceSurfaceIndication(interactionSource)
                .heightIn(min = 28.dp)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            subhead2_leah(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                modifier = Modifier.size(16.dp),
                painter = painterResource(Res.drawable.ic_balance_chevron_down_16),
                contentDescription = null,
                tint = ComposeAppTheme.colors.iconPrimary,
            )
        }
    }
}

@Composable
private fun FilterSettingsButton(onClick: () -> Unit) {
    FilterIconButton(
        icon = Res.drawable.ic_manage_2,
        contentDescription = stringResource(Res.string.ManageCoins_title),
        onClick = onClick,
    )
}

@Composable
private fun FilterIconButton(
    icon: DrawableResource,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(48.dp)
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(start = 4.dp, end = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(ComposeAppTheme.colors.buttonSecondaryFilledBackground)
                .border(1.dp, ComposeAppTheme.colors.buttonSecondaryFilledBorder, RoundedCornerShape(9.dp))
                .balanceSurfaceIndication(interactionSource),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                modifier = Modifier.size(16.dp),
                painter = painterResource(icon),
                contentDescription = contentDescription,
                tint = ComposeAppTheme.colors.iconPrimary,
            )
        }
    }
}

@Preview
@Composable
private fun BalanceSortRowPreview() {
    ComposeAppTheme {
        Column(Modifier.background(ComposeAppTheme.colors.surfaceElevated)) {
            BalanceSortRow(AppSelectorItem("Manual", true, BalanceSortType.Manual), manualSortAvailable = true)
            BalanceSortRow(AppSelectorItem("Manual", false, BalanceSortType.Manual), manualSortAvailable = true)
            BalanceSortRow(AppSelectorItem("Manual", false, BalanceSortType.Manual), manualSortAvailable = false)
        }
    }
}

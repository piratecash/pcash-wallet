@file:JvmName("SharedHsSettingCellKt")

package cash.p.terminal.ui_compose.components

import kotlin.jvm.JvmName

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import androidx.compose.material3.Text
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_arrow_right
import cash.p.terminal.resources.ic_rescan_24
import cash.p.terminal.resources.rescan_in_progress
import cash.p.terminal.resources.rescan_transaction
import cash.p.terminal.resources.rescan_transaction_awaiting_confirmation
import cash.p.terminal.resources.rescan_transaction_in_progress_description
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun HsSettingCell(
    title: String,
    arrowPainter: Painter?,
    modifier: Modifier = Modifier,
    leadingPainter: Painter? = null,
    iconTint: Color? = null,
    value: String? = null,
    counterBadge: String? = null,
    newBadgeText: String? = null,
    alertPainter: Painter? = null,
    onClick: (() -> Unit)? = null,
    onInfoClick: (() -> Unit)? = null,
    showAlertDot: Boolean = false,
) {
    RowUniversal(
        modifier = modifier.padding(horizontal = 16.dp),
        onClick = onClick,
    ) {
        SettingCellLeadingIcon(leadingPainter, iconTint)
        SettingCellTitle(title, leadingPainter != null, onInfoClick != null)
        onInfoClick?.let { InfoIconButton(onClick = it, modifier = Modifier.padding(end = 16.dp)) }
        Spacer(Modifier.weight(1f))
        SettingCellValue(counterBadge, value, onClick != null)
        SettingCellNewBadge(newBadgeText)
        SettingCellTrailingIcons(alertPainter, showAlertDot, arrowPainter)
    }
}

@Composable
fun HsSettingCell(
    title: StringResource,
    icon: DrawableResource? = null,
    iconTint: Color? = null,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    subtitle: StringResource? = null,
    trailing: (@Composable () -> Unit)? = null,
) = EnableableSettingCell(
    title = stringResource(title),
    iconPainter = icon?.let { painterResource(it) },
    iconTint = iconTint,
    value = value,
    onClick = onClick,
    enabled = enabled,
    subtitle = subtitle?.let { stringResource(it) },
    trailing = trailing,
)

@Composable
internal fun EnableableSettingCell(
    title: String,
    iconPainter: Painter?,
    iconTint: Color?,
    value: String?,
    onClick: (() -> Unit)?,
    enabled: Boolean,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val primaryColor = if (enabled) ComposeAppTheme.colors.textPrimary else ComposeAppTheme.colors.textDisabled
    val secondaryColor = if (enabled) ComposeAppTheme.colors.textSecondary else ComposeAppTheme.colors.textDisabled
    val iconColor = if (enabled) {
        iconTint ?: ComposeAppTheme.colors.iconSecondary
    } else {
        ComposeAppTheme.colors.iconDisabled
    }
    // Keeps long texts from squeezing the trailing slot.
    val textFillsRow = subtitle != null || trailing != null

    RowUniversal(
        modifier = Modifier.padding(horizontal = 16.dp),
        onClick = onClick,
        enabled = enabled,
    ) {
        iconPainter?.let {
            Icon(
                modifier = Modifier.size(24.dp),
                painter = it,
                contentDescription = null,
                tint = iconColor,
            )
        }
        SettingCellTexts(
            title = title,
            subtitle = subtitle,
            titleColor = primaryColor,
            subtitleColor = secondaryColor,
            modifier = (if (textFillsRow) Modifier.weight(1f) else Modifier)
                .padding(start = if (iconPainter != null) 16.dp else 0.dp, end = 16.dp),
        )
        if (!textFillsRow) Spacer(Modifier.weight(1f))

        if (value != null) {
            Text(
                text = value,
                color = secondaryColor,
                style = ComposeAppTheme.typography.subhead1,
                maxLines = 1,
                modifier = Modifier.padding(
                    horizontal = if (onClick != null) 8.dp else 0.dp
                ),
            )
        }

        if (trailing != null) {
            trailing()
        } else if (onClick != null) {
            Icon(
                modifier = Modifier.size(20.dp),
                painter = painterResource(Res.drawable.ic_arrow_right),
                contentDescription = null,
                tint = iconColor,
            )
        }
    }
}

@Composable
private fun SettingCellTexts(
    title: String,
    subtitle: String?,
    titleColor: Color,
    subtitleColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = title,
            color = titleColor,
            style = ComposeAppTheme.typography.body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        subtitle?.let {
            Text(
                text = it,
                color = subtitleColor,
                style = ComposeAppTheme.typography.subhead2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Spinner that takes the place of a 20 dp cell icon. */
@Composable
fun CellSpinner(modifier: Modifier = Modifier) {
    Box(modifier = modifier.size(20.dp), contentAlignment = Alignment.Center) {
        HSCircularProgressIndicator(
            progress = 0.75f,
            size = 16.dp,
            color = ComposeAppTheme.colors.iconSecondary,
        )
    }
}

@Composable
private fun SettingCellLeadingIcon(
    leadingPainter: Painter?,
    iconTint: Color?,
) {
    leadingPainter?.let { painter ->
        Icon(
            modifier = Modifier.size(24.dp),
            painter = painter,
            contentDescription = null,
            tint = iconTint ?: ComposeAppTheme.colors.iconSecondary,
        )
    }
}

@Composable
private fun SettingCellTitle(
    title: String,
    hasLeadingIcon: Boolean,
    hasInfoIcon: Boolean,
) {
    body_leah(
        text = title,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(
            start = if (hasLeadingIcon) 16.dp else 0.dp,
            end = if (hasInfoIcon) 8.dp else 16.dp,
        ),
    )
}

@Composable
private fun SettingCellValue(
    counterBadge: String?,
    value: String?,
    clickable: Boolean,
) {
    when {
        counterBadge != null -> BadgeText(
            text = counterBadge,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        value != null -> subhead1_grey(
            text = value,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = if (clickable) 8.dp else 0.dp),
        )
    }
}

@Composable
private fun SettingCellNewBadge(text: String?) {
    text?.let {
        BadgeText(
            text = it,
            modifier = Modifier.padding(horizontal = 8.dp),
            background = ComposeAppTheme.colors.brandDefault,
        )
    }
}

@Composable
private fun RowScope.SettingCellTrailingIcons(
    alertPainter: Painter?,
    showAlertDot: Boolean,
    arrowPainter: Painter?,
) {
    alertPainter?.let {
        SettingCellImage(it)
        Spacer(Modifier.width(12.dp))
    }
    if (showAlertDot) {
        AlertDot()
        Spacer(Modifier.width(12.dp))
    }
    arrowPainter?.let { SettingCellImage(it) }
}

@Composable
private fun SettingCellImage(painter: Painter) {
    Image(
        modifier = Modifier.size(20.dp),
        painter = painter,
        contentDescription = null,
    )
}

@Preview
@Composable
private fun HsSettingCellSubtitlePreview() {
    ComposeAppTheme {
        CellUniversalLawrenceSection(
            listOf(
                {
                    HsSettingCell(
                        title = Res.string.rescan_transaction,
                        icon = Res.drawable.ic_rescan_24,
                        onClick = {},
                    )
                },
                {
                    HsSettingCell(
                        title = Res.string.rescan_in_progress,
                        icon = Res.drawable.ic_rescan_24,
                        subtitle = Res.string.rescan_transaction_in_progress_description,
                        trailing = { CellSpinner() },
                    )
                },
                {
                    HsSettingCell(
                        title = Res.string.rescan_transaction,
                        icon = Res.drawable.ic_rescan_24,
                        enabled = false,
                        subtitle = Res.string.rescan_transaction_awaiting_confirmation,
                    )
                },
            )
        )
    }
}

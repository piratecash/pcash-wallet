package cash.p.terminal.modules.transactions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.components.HsSwitch
import cash.p.terminal.ui_compose.components.InfoIconButton
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.alpha_aml_title
import cash.p.terminal.resources.ic_star_filled_20
import org.jetbrains.compose.resources.DrawableResource

@Composable
fun AmlCheckRow(
    enabled: Boolean,
    onToggleChange: (Boolean) -> Unit,
    onInfoClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ToggleInfoRow(
        title = stringResource(Res.string.alpha_aml_title),
        checked = enabled,
        onCheckedChange = onToggleChange,
        onInfoClick = onInfoClick,
        modifier = modifier,
        leadingIcon = Res.drawable.ic_star_filled_20,
        borderColor = ComposeAppTheme.colors.statusWarning,
    )
}

/** A bordered row: optional leading icon, title, info button and a switch at the end. */
@Composable
fun ToggleInfoRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onInfoClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: DrawableResource? = null,
    borderColor: Color = ComposeAppTheme.colors.borderDefault,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        leadingIcon?.let {
            Icon(
                painter = painterResource(it),
                contentDescription = null,
                tint = borderColor,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = title,
            color = ComposeAppTheme.colors.textPrimary,
            style = ComposeAppTheme.typography.body
        )
        InfoIconButton(onClick = onInfoClick)
        Spacer(Modifier.weight(1f))
        HsSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Preview
@Composable
private fun ToggleInfoRowPreview() {
    ComposeAppTheme {
        Column(
            modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase).padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ToggleInfoRow(title = "High fee", checked = false, onCheckedChange = {}, onInfoClick = {})
            AmlCheckRow(enabled = true, onToggleChange = {}, onInfoClick = {})
        }
    }
}

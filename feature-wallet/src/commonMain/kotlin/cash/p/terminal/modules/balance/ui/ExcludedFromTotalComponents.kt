package cash.p.terminal.modules.balance.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.balance_excluded_info_body
import cash.p.terminal.resources.balance_not_in_total
import cash.p.terminal.ui_compose.components.ExcludedBadge
import cash.p.terminal.ui_compose.components.InfoBottomSheet
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ExcludedFromTotalBadge(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ExcludedBadge(
        modifier
            .clip(RoundedCornerShape(4.dp))
            .clickable(role = Role.Button, onClick = onClick),
    )
}

@Composable
internal fun ExcludedFromTotalInfoSheet(
    onDismiss: () -> Unit,
) {
    InfoBottomSheet(
        title = stringResource(Res.string.balance_not_in_total),
        text = stringResource(Res.string.balance_excluded_info_body),
        onDismiss = onDismiss,
    )
}

@Preview
@Composable
private fun ExcludedFromTotalBadgePreview() {
    ComposeAppTheme {
        ExcludedFromTotalBadge(onClick = {})
    }
}

@Preview
@Composable
private fun ExcludedFromTotalInfoSheetPreview() {
    ComposeAppTheme {
        ExcludedFromTotalInfoSheet(onDismiss = {})
    }
}

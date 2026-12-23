package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.balance_excluded_badge
import cash.p.terminal.resources.ic_eye_off
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Marks a balance that the total does not count, in full or in part. */
@Composable
fun ExcludedBadge(modifier: Modifier = Modifier) {
    BadgeBase(
        background = ComposeAppTheme.colors.badgeBackground,
        modifier = modifier,
        content = {
            Icon(
                painter = painterResource(Res.drawable.ic_eye_off),
                contentDescription = null,
                tint = ComposeAppTheme.colors.iconSecondary,
                modifier = Modifier.size(12.dp),
            )
            HSpacer(4.dp)
            Text(
                text = stringResource(Res.string.balance_excluded_badge),
                color = ComposeAppTheme.colors.textSecondary,
                style = ComposeAppTheme.typography.microSB,
                maxLines = 1,
            )
        },
    )
}

@Preview
@Composable
private fun ExcludedBadgePreview() {
    ComposeAppTheme { ExcludedBadge() }
}

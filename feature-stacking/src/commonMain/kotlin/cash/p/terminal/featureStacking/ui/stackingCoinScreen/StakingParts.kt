package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_info_20
import cash.p.terminal.ui_compose.components.InfoBottomSheet
import cash.p.terminal.ui_compose.components.plateBackground
import cash.p.terminal.ui_compose.components.plateOutline
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.painterResource

internal val COMPACT_WIDTH = 349.dp
internal val ROW_RADIUS = 12.dp

/** True on a narrow screen: paddings and gaps shrink so nothing is cut at 320 dp. */
internal val LocalStakingCompact = staticCompositionLocalOf { false }

internal class InfoSheetContent(val title: String, val text: String)

/** Tile with the app's plate fill and outline; rows inside are separated by dividers. */
@Composable
internal fun StakingTile(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(ROW_RADIUS))
            .background(plateBackground())
            .plateOutline(RoundedCornerShape(ROW_RADIUS))
    ) { content() }
}

/** Label with an optional info icon on the left, value (and a grey second line) on the right. */
@Composable
internal fun StakingValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    secondLine: String? = null,
    info: InfoSheetContent? = null,
) {
    var showInfo by rememberSaveable { mutableStateOf(false) }
    val horizontal = if (LocalStakingCompact.current) 12.dp else 16.dp
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .then(if (info != null) Modifier.clickable(role = Role.Button) { showInfo = true } else Modifier)
            .padding(horizontal = horizontal, vertical = 12.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = ComposeAppTheme.typography.subhead2,
                color = ComposeAppTheme.colors.textSecondary,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (info != null) {
                Icon(
                    painter = painterResource(Res.drawable.ic_info_20),
                    contentDescription = null,
                    tint = ComposeAppTheme.colors.iconSecondary,
                    modifier = Modifier.padding(start = 4.dp).size(20.dp),
                )
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = value,
                style = ComposeAppTheme.typography.subhead1,
                color = ComposeAppTheme.colors.textPrimary,
                textAlign = TextAlign.End,
            )
            secondLine?.let {
                Text(
                    text = it,
                    style = ComposeAppTheme.typography.subhead2,
                    color = ComposeAppTheme.colors.textSecondary,
                    textAlign = TextAlign.End,
                )
            }
        }
    }
    if (showInfo && info != null) {
        InfoBottomSheet(title = info.title, text = info.text, onDismiss = { showInfo = false })
    }
}

@Composable
internal fun StakingSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = ComposeAppTheme.typography.body,
        color = ComposeAppTheme.colors.textPrimary,
        modifier = modifier.padding(horizontal = 16.dp),
    )
}

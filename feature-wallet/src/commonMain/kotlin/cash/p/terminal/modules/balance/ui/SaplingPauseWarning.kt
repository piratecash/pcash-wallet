package cash.p.terminal.modules.balance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.managers.SaplingPauseWarning
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_attention_20
import cash.p.terminal.resources.zcash_sapling_pause_text
import cash.p.terminal.resources.zcash_sapling_pause_text_key_wallet
import cash.p.terminal.resources.zcash_sapling_pause_title
import cash.p.terminal.ui_compose.components.BorderedArrowBanner
import cash.p.terminal.ui_compose.components.InfoBottomSheet
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.helpers.formatUtcDay
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Instant

/** One line for the balance page; the full text opens on tap, in a window that must not cover the lock screen. */
@Composable
internal fun SaplingPauseBanner(warning: SaplingPauseWarning, isLocked: Boolean, modifier: Modifier = Modifier) {
    var showDetails by remember { mutableStateOf(false) }
    BorderedArrowBanner(
        text = stringResource(Res.string.zcash_sapling_pause_title),
        onClick = { showDetails = true },
        modifier = modifier,
    )
    if (showDetails && !isLocked) {
        InfoBottomSheet(
            title = stringResource(Res.string.zcash_sapling_pause_title),
            text = warning.text(),
            onDismiss = { showDetails = false },
        )
    }
}

@Composable
internal fun SaplingPauseNotice(warning: SaplingPauseWarning, modifier: Modifier = Modifier) {
    TextImportantWarning(
        modifier = modifier,
        icon = Res.drawable.ic_attention_20,
        title = stringResource(Res.string.zcash_sapling_pause_title),
        text = warning.text(),
    )
}

@Composable
private fun SaplingPauseWarning.text(): String = stringResource(
    if (keyOnly) Res.string.zcash_sapling_pause_text_key_wallet else Res.string.zcash_sapling_pause_text,
    formatUtcDay(day, "MMMMd"),
)

@Preview
@Composable
private fun SaplingPauseWarningPreview() {
    ComposeAppTheme {
        Column(
            modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val warning = SaplingPauseWarning("account", Instant.parse("2027-01-12T00:00:00Z"), keyOnly = false)
            SaplingPauseBanner(warning, isLocked = false)
            SaplingPauseNotice(warning)
            SaplingPauseNotice(warning.copy(keyOnly = true))
        }
    }
}

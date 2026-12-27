package cash.p.terminal.ui.compose.components.swapinput

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.multiswap.SwapFormStatus
import cash.p.terminal.modules.multiswap.SwapFormStatusAction
import cash.p.terminal.modules.multiswap.SwapStatusText
import cash.p.terminal.modules.multiswap.formattedExact
import cash.p.terminal.modules.multiswap.swapErrorText
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Swap_SelectTokenIn
import cash.p.terminal.resources.Swap_SelectTokenOut
import cash.p.terminal.resources.swap_checking_other_options
import cash.p.terminal.resources.swap_configure_providers
import cash.p.terminal.resources.swap_status_calculating
import cash.p.terminal.resources.swap_status_enter_amount
import cash.p.terminal.resources.swap_status_fee_short
import cash.p.terminal.resources.swap_status_insufficient
import cash.p.terminal.resources.swap_status_insufficient_hidden
import cash.p.terminal.resources.swap_status_invalid_amount
import cash.p.terminal.resources.swap_status_max_amount
import cash.p.terminal.resources.swap_status_min_amount
import cash.p.terminal.resources.swap_status_no_coin
import cash.p.terminal.resources.swap_status_whole_sats
import cash.p.terminal.resources.swap_status_zero_amount
import cash.p.terminal.ui_compose.components.HSCircularProgressIndicator
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

/** Reserves one caption line so the form below does not jump when a short status appears. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SwapStatusLine(
    status: SwapFormStatus,
    onConfigureProviders: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val verticalPadding = 8.dp
    val captionStyle = ComposeAppTheme.typography.caption
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Measured, not a constant: line height follows the font metrics and the user's font scale
    val oneLine = remember(captionStyle, density) {
        with(density) { textMeasurer.measure("1", captionStyle).size.height.toDp() }
    }
    Box(
        modifier = modifier.fillMaxWidth().defaultMinSize(minHeight = oneLine + verticalPadding * 2),
        contentAlignment = Alignment.CenterStart,
    ) {
        FlowRow(
            modifier = Modifier
                .padding(horizontal = 32.dp, vertical = verticalPadding)
                .semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            when (status) {
                SwapFormStatus.None -> Unit
                SwapFormStatus.Calculating -> StatusText(
                    text = stringResource(Res.string.swap_status_calculating),
                    color = ComposeAppTheme.colors.textSecondary,
                    progress = true,
                )
                is SwapFormStatus.Hint -> StatusText(
                    text = status.text.asString(),
                    color = ComposeAppTheme.colors.textSecondary,
                    progress = status.progress,
                )
                is SwapFormStatus.Error -> {
                    StatusText(status.text.asString(), ComposeAppTheme.colors.statusError)
                    status.actions.forEach { action ->
                        when (action) {
                            SwapFormStatusAction.ConfigureProviders ->
                                StatusAction(stringResource(Res.string.swap_configure_providers), onConfigureProviders)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusText(text: String, color: Color, progress: Boolean = false) {
    if (progress) {
        HSCircularProgressIndicator(progress = 0.15f, size = 14.dp)
    }
    Text(text = text, style = ComposeAppTheme.typography.caption, color = color)
}

@Composable
private fun StatusAction(title: String, onClick: () -> Unit) = Text(
    text = title,
    style = ComposeAppTheme.typography.captionSB,
    color = ComposeAppTheme.colors.brandDefault,
    modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
)

@Composable
private fun SwapStatusText.asString(): String = when (this) {
    SwapStatusText.SelectTokenIn -> stringResource(Res.string.Swap_SelectTokenIn)
    SwapStatusText.SelectTokenOut -> stringResource(Res.string.Swap_SelectTokenOut)
    SwapStatusText.EnterAmount -> stringResource(Res.string.swap_status_enter_amount)
    SwapStatusText.Zero -> stringResource(Res.string.swap_status_zero_amount)
    SwapStatusText.CheckingOtherOptions -> stringResource(Res.string.swap_checking_other_options)
    is SwapStatusText.InvalidAmount -> invalidAmountText(this)
    is SwapStatusText.NoCoin -> stringResource(Res.string.swap_status_no_coin, code)
    is SwapStatusText.InsufficientHidden -> stringResource(Res.string.swap_status_insufficient_hidden, code)
    is SwapStatusText.Insufficient -> stringResource(Res.string.swap_status_insufficient, available.formattedExact())
    is SwapStatusText.MinAmount -> stringResource(Res.string.swap_status_min_amount, value.formattedExact())
    is SwapStatusText.MaxAmount -> stringResource(Res.string.swap_status_max_amount, value.formattedExact())
    is SwapStatusText.FeeShort -> stringResource(Res.string.swap_status_fee_short, code.orEmpty())
    is SwapStatusText.FromError -> swapErrorText(error)
}

@Composable
private fun invalidAmountText(status: SwapStatusText.InvalidAmount): String = if (status.wholeSats) {
    stringResource(Res.string.swap_status_whole_sats)
} else {
    stringResource(Res.string.swap_status_invalid_amount, status.decimals)
}

@Preview
@Composable
private fun SwapStatusLinePreview() {
    ComposeAppTheme {
        Column(
            modifier = Modifier.padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SwapStatusLine(SwapFormStatus.None, {})
            SwapStatusLine(SwapFormStatus.Calculating, {})
            SwapStatusLine(SwapFormStatus.Hint(SwapStatusText.EnterAmount), {})
            SwapStatusLine(SwapFormStatus.Hint(SwapStatusText.CheckingOtherOptions, progress = true), {})
            SwapStatusLine(SwapFormStatus.Error(SwapStatusText.InvalidAmount(6)), {})
            SwapStatusLine(SwapFormStatus.Error(SwapStatusText.InvalidAmount(0, wholeSats = true)), {})
            SwapStatusLine(SwapFormStatus.Error(SwapStatusText.FeeShort("ETH")), {})
            SwapStatusLine(
                SwapFormStatus.Error(
                    SwapStatusText.Zero,
                    listOf(SwapFormStatusAction.ConfigureProviders),
                ),
                {},
            )
        }
    }
}

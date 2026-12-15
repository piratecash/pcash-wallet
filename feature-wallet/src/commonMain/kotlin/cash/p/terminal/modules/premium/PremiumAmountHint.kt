package cash.p.terminal.modules.premium

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.orHide
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.premium_amount_exceeds_free
import cash.p.terminal.resources.premium_amount_free_hint
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
fun PremiumAmountHint(
    state: PremiumAmountHintState,
    balanceHidden: Boolean,
    modifier: Modifier = Modifier,
    formatter: PremiumFormatter = rememberPremiumFormatter(),
) {
    Column(modifier = modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        if (state.amountExceedsFree) {
            Text(
                text = stringResource(Res.string.premium_amount_exceeds_free),
                style = ComposeAppTheme.typography.caption,
                color = ComposeAppTheme.colors.statusError,
            )
        }
        Text(
            text = boldArgs(
                stringResource(Res.string.premium_amount_free_hint),
                formatter.number(state.free).orHide(balanceHidden),
                formatter.number(state.reserve).orHide(balanceHidden),
                boldIndices = setOf(1),
            ),
            style = ComposeAppTheme.typography.caption,
            color = ComposeAppTheme.colors.textSecondary,
        )
    }
}

@Composable
fun PremiumAmountHintPreviewContent(
    state: PremiumAmountHintState,
    darkTheme: Boolean = true,
    balanceHidden: Boolean = false,
) {
    ComposeAppTheme(darkTheme = darkTheme) {
        PremiumAmountHint(state = state, balanceHidden = balanceHidden, formatter = previewPremiumFormatter())
    }
}

@Preview
@Composable
private fun PremiumAmountHintExceedsPreview() =
    PremiumAmountHintPreviewContent(PremiumPreviewStates.hintExceeds)

@Preview
@Composable
private fun PremiumAmountHintWithinPreview() =
    PremiumAmountHintPreviewContent(PremiumPreviewStates.hintWithin, darkTheme = false)

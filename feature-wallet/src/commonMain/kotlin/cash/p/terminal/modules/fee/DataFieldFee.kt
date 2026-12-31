package cash.p.terminal.modules.fee

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.orHide
import cash.p.terminal.ui_compose.components.InfoBottomSheet
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.FeeSettings_NetworkFee_Info
import cash.p.terminal.resources.fee
import cash.p.terminal.resources.ic_info_20

@Composable
fun DataFieldFee(
    primary: String,
    secondary: String,
    borderTop: Boolean = false,
    loading: Boolean = false,
    title: String = stringResource(Res.string.fee),
    balanceHidden: Boolean = false,
    onInfoClick: (() -> Unit)? = null,
) {
    QuoteInfoRow(
        borderTop = borderTop,
        title = {
            subhead2_grey(text = title)
            FeeInfoIcon(title, onInfoClick)
        },
        value = {
            if (loading) {
                FeeProgressIndicator()
            } else {
                Column(horizontalAlignment = Alignment.End) {
                    subhead2_leah(text = primary.orHide(balanceHidden))
                    if (secondary.isNotEmpty()) {
                        VSpacer(height = 1.dp)
                        subhead2_grey(text = secondary.orHide(balanceHidden))
                    }
                }
            }
        }
    )
}

@Composable
internal fun FeeProgressIndicator() {
    CircularProgressIndicator(
        modifier = Modifier.size(16.dp),
        color = ComposeAppTheme.colors.textSecondary,
        strokeWidth = 2.dp
    )
}

@Composable
internal fun FeeInfoIcon(title: String, onClick: (() -> Unit)? = null) {
    var showInfoDialog by remember { mutableStateOf(false) }

    Image(
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .clickable(
                onClick = onClick ?: { showInfoDialog = true },
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ),
        painter = painterResource(Res.drawable.ic_info_20),
        contentDescription = ""
    )

    if (showInfoDialog) {
        InfoBottomSheet(
            title = title,
            text = stringResource(Res.string.FeeSettings_NetworkFee_Info),
            onDismiss = { showInfoDialog = false }
        )
    }
}

@Preview
@Composable
private fun FeeProgressIndicatorPreview() {
    ComposeAppTheme {
        FeeProgressIndicator()
    }
}

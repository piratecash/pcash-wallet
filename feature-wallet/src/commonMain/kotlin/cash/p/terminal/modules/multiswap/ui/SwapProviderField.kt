package cash.p.terminal.modules.multiswap.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.ui.compose.components.HSRow
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsImage
import cash.p.terminal.ui_compose.components.subhead1_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.components.CellUniversal
import org.jetbrains.compose.resources.DrawableResource
import cash.p.terminal.resources.Swap_SwapProvider_Title

@Composable
fun SwapProviderField(
    title: String,
    iconId: DrawableResource,
    iconUrl: String? = null,
    borderTop: Boolean = true,
) {
    CellUniversal(borderTop = borderTop) {
        HSRow(
            verticalAlignment = Alignment.CenterVertically
        ) {
            subhead2_grey(text = stringResource(Res.string.Swap_SwapProvider_Title))
            Spacer(Modifier.weight(1f))
            HsImage(
                url = iconUrl,
                placeholder = iconId,
                modifier = Modifier.size(24.dp),
            )
            HSpacer(width = 8.dp)
            subhead1_leah(text = title)
        }
    }
}

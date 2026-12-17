package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.coin_placeholder
import cash.p.terminal.ui.compose.components.coinIconPlate
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource

/** A coin with its badge and a one-line note under it, and its amount with the fiat value on the right. */
@Composable
fun TransferAssetRow(
    title: String,
    subtitle: String,
    imageUrl: String?,
    alternativeImageUrl: String?,
    imagePlaceholder: DrawableResource?,
    amountFormatted: String?,
    fiatFormatted: String?,
    modifier: Modifier = Modifier,
    badge: String? = null,
    subtitleColor: Color = ComposeAppTheme.colors.textSecondary,
    subtitleLoading: Boolean = false,
    amountColor: Color = ComposeAppTheme.colors.textPrimary,
    borderTop: Boolean = true,
) = Box(modifier) {
    CellUniversal(borderTop = borderTop) {
        HsImageCircle(
            modifier = Modifier.size(32.dp).coinIconPlate(),
            url = imageUrl,
            alternativeUrl = alternativeImageUrl,
            placeholder = imagePlaceholder
        )
        HSpacer(width = 16.dp)
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                subhead2_leah(text = title)
                badge?.let {
                    HSpacer(width = 8.dp)
                    BadgeText(
                        text = it,
                        background = ComposeAppTheme.colors.badgeBackground,
                        textColor = ComposeAppTheme.colors.textSecondary,
                    )
                }
            }
            VSpacer(height = 1.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (subtitleLoading) {
                    CellSpinner()
                    HSpacer(width = 8.dp)
                }
                Text(text = subtitle, style = ComposeAppTheme.typography.caption, color = subtitleColor)
            }
        }
        HSpacer(width = 16.dp)
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = amountFormatted ?: "---",
                style = ComposeAppTheme.typography.subhead1,
                color = amountColor,
            )
            fiatFormatted?.let {
                VSpacer(height = 1.dp)
                caption_grey(text = it)
            }
        }
    }
}

@Preview
@Composable
private fun TransferAssetRowPreview() {
    ComposeAppTheme {
        Column(Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            TransferAssetRow(
                title = "USDT",
                badge = "BEP20",
                subtitle = "BNB Smart Chain",
                imageUrl = null,
                alternativeImageUrl = null,
                imagePlaceholder = Res.drawable.coin_placeholder,
                amountFormatted = "1 250 USDT",
                fiatFormatted = "$1 250",
                borderTop = false,
            )
            TransferAssetRow(
                title = "BTC",
                badge = "BIP84",
                subtitle = "Sending",
                imageUrl = null,
                alternativeImageUrl = null,
                imagePlaceholder = Res.drawable.coin_placeholder,
                amountFormatted = "0.0381 BTC",
                fiatFormatted = "$2 480",
                subtitleLoading = true,
            )
            TransferAssetRow(
                title = "ETH",
                subtitle = "Not confirmed",
                imageUrl = null,
                alternativeImageUrl = null,
                imagePlaceholder = Res.drawable.coin_placeholder,
                amountFormatted = "0.94 ETH",
                fiatFormatted = null,
                subtitleColor = ComposeAppTheme.colors.statusError,
            )
        }
    }
}

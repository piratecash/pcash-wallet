package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

@Composable
fun BorderedArrowBanner(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, ComposeAppTheme.colors.textSecondary, shape)
    ) {
        RowWithArrow(text = text, onClick = onClick)
    }
}

@Preview
@Composable
private fun BorderedArrowBannerPreview() {
    ComposeAppTheme {
        Column(Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            BorderedArrowBanner(
                text = "Transfers are being confirmed (3)",
                onClick = {},
                modifier = Modifier.padding(vertical = 22.dp, horizontal = 16.dp),
            )
        }
    }
}

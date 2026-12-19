package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

/** Segments `1..current` (1-based) of [total] are filled. */
@Composable
fun StepProgressBar(total: Int, current: Int, modifier: Modifier = Modifier) {
    val colors = ComposeAppTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 12.dp)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(current.toFloat(), 1f..total.toFloat()) },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        repeat(total) { index ->
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (index < current) colors.brandDefault else colors.controlTrack)
            )
        }
    }
}

@Preview
@Composable
private fun StepProgressBarPreview() {
    ComposeAppTheme {
        Column(Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            StepProgressBar(total = 5, current = 1)
            StepProgressBar(total = 5, current = 3)
            StepProgressBar(total = 4, current = 4)
        }
    }
}

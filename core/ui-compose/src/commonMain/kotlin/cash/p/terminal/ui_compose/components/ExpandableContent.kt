package cash.p.terminal.ui_compose.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

/** The body of a collapsible card: unfolds from under its header and folds back. */
@Composable
fun ExpandableContent(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = expanded,
        modifier = modifier,
        enter = expandVertically(tween(250, easing = FastOutSlowInEasing)) + fadeIn(tween(250)),
        exit = shrinkVertically(tween(250, easing = FastOutSlowInEasing)) + fadeOut(tween(200)),
    ) {
        Column { content() }
    }
}

/** The arrow in the header of an [ExpandableContent] turns to [degrees] in step with it. */
@Composable
fun animateArrowRotation(degrees: Float): Float {
    val rotation by animateFloatAsState(degrees, tween(200, easing = FastOutSlowInEasing))
    return rotation
}

@Preview
@Composable
private fun ExpandableContentPreview() {
    ComposeAppTheme {
        Column {
            body_leah(text = "Header")
            ExpandableContent(expanded = true) { subhead2_grey(text = "Content") }
        }
    }
}

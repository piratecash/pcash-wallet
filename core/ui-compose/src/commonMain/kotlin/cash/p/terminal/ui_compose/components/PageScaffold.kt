package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventState
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_close_24
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

/**
 * A page that desktop shows as a window. Outside a window it draws [screen] untouched; in one it draws
 * the window header and [content] ([modifier] applies to that window body), and Esc, a click outside or Back run [onClose] like its close icon.
 */
@Composable
fun PageScaffold(
    title: String,
    onClose: () -> Unit,
    screen: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    menuItems: List<MenuItem> = emptyList(),
    closeIcon: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!LocalInWindow.current) return screen()
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        onBackCompleted = onClose,
    )
    Column(modifier) {
        // Icon buttons carry their own touch padding; a bare title needs the card's full 24dp inset.
        val iconsShown = closeIcon || menuItems.isNotEmpty()
        Row(
            modifier = Modifier.fillMaxWidth().padding(
                start = 24.dp,
                top = if (iconsShown) 12.dp else 24.dp,
                end = 12.dp,
                bottom = 4.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            title3_leah(
                text = title,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            menuItems.forEach { MenuItemSimple(it) }
            if (closeIcon) {
                MenuItemSimple(
                    MenuItem(
                        title = TranslatableString.ResString(Res.string.Button_Close),
                        icon = Res.drawable.ic_close_24,
                        tint = ComposeAppTheme.colors.iconSecondary,
                        onClick = onClose,
                    )
                )
            }
        }
        Column(modifier = Modifier.weight(1f, fill = false), content = content)
    }
}

/** Previews a window body; a preview has no Back dispatcher of its own for the window to register with. */
@Composable
internal fun WindowPreview(content: @Composable () -> Unit) {
    ComposeAppTheme {
        CompositionLocalProvider(
            LocalInWindow provides true,
            LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
            content = content,
        )
    }
}

@Preview
@Composable
private fun PageScaffoldWindowPreview() {
    WindowPreview {
        PageScaffold(title = "Auto-lock", onClose = {}, screen = {}) {
            body_leah(text = "Window body", modifier = Modifier.padding(24.dp))
        }
    }
}

@Preview
@Composable
private fun PageScaffoldScreenPreview() {
    ComposeAppTheme {
        PageScaffold(
            title = "Auto-lock",
            onClose = {},
            screen = { AppBar(title = "Auto-lock") },
        ) {}
    }
}

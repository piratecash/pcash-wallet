package cash.p.terminal.modules.info.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.FeeInfo_Description
import cash.p.terminal.resources.FeeInfo_Title
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_close_24
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.components.PageScaffold
import cash.p.terminal.ui_compose.components.WindowPreview
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** An info page: a screen with a close button and [title] as its first heading; a window with [title] in its header. */
@Composable
fun InfoPage(
    title: StringResource,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    PageScaffold(
        title = stringResource(title),
        onClose = onClose,
        modifier = modifier,
        screen = {
            Surface(color = ComposeAppTheme.colors.backgroundBase) {
                Column {
                    AppBar(
                        menuItems = listOf(
                            MenuItem(
                                title = TranslatableString.ResString(Res.string.Button_Close),
                                icon = Res.drawable.ic_close_24,
                                onClick = onClose,
                            )
                        )
                    )
                    InfoColumn {
                        InfoHeader(title)
                        content()
                    }
                }
            }
        },
    ) {
        InfoColumn(content)
    }
}

@Composable
private fun InfoColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), content = content)
}

@Preview
@Composable
private fun InfoPageScreenPreview() {
    ComposeAppTheme {
        InfoPage(title = Res.string.FeeInfo_Title, onClose = {}) { InfoBody(Res.string.FeeInfo_Description) }
    }
}

@Preview
@Composable
private fun InfoPageWindowPreview() {
    WindowPreview {
        InfoPage(title = Res.string.FeeInfo_Title, onClose = {}) { InfoBody(Res.string.FeeInfo_Description) }
    }
}

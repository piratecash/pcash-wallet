package cash.p.terminal.ui.compose.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.Caution
import cash.p.terminal.resources.Button_Add
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_close_24
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.components.PageScaffold
import cash.p.terminal.ui_compose.entities.DataState
import cash.p.terminal.ui_compose.entities.FormsInputStateWarning
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun AddSourceScreen(
    title: String,
    onClose: () -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = NavigationBarDefaults.windowInsets,
    addTitle: StringResource = Res.string.Button_Add,
    fields: @Composable ColumnScope.() -> Unit,
) {
    PageScaffold(
        title = title,
        onClose = onClose,
        screen = {
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .windowInsetsPadding(windowInsets)
                    .background(ComposeAppTheme.colors.backgroundBase)
                    .imePadding()
            ) {
                AppBar(
                    title = title,
                    menuItems = listOf(
                        MenuItem(
                            title = TranslatableString.ResString(Res.string.Button_Close),
                            icon = Res.drawable.ic_close_24,
                            onClick = onClose
                        )
                    )
                )
                Fields(60.dp, Modifier.weight(1f), fields)

                ButtonsGroupWithShade {
                    AddButton(addTitle, onAdd, Modifier.padding(horizontal = 24.dp))
                }
            }
        },
    ) {
        Fields(0.dp, Modifier.weight(1f, fill = false), fields)
        AddButton(addTitle, onAdd, Modifier.padding(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 24.dp))
    }
}

@Composable
private fun Fields(bottomSpace: Dp, modifier: Modifier = Modifier, fields: @Composable ColumnScope.() -> Unit) {
    Column(modifier = modifier.verticalScroll(rememberScrollState())) {
        Spacer(modifier = Modifier.height(12.dp))
        fields()
        Spacer(Modifier.height(bottomSpace))
    }
}

@Composable
private fun AddButton(title: StringResource, onAdd: () -> Unit, modifier: Modifier = Modifier) {
    ButtonPrimaryYellow(
        modifier = Modifier.fillMaxWidth().then(modifier),
        title = stringResource(title),
        onClick = onAdd,
    )
}

fun Caution?.toInputState(): DataState.Error? = when (this?.type) {
    Caution.Type.Error -> DataState.Error(Exception(text))
    Caution.Type.Warning -> DataState.Error(FormsInputStateWarning(text))
    null -> null
}

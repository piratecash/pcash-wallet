package cash.p.terminal.shared.desktop.lock

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Settings_Language
import cash.p.terminal.resources.ic_down_arrow_20
import cash.p.terminal.shared.desktop.settings.DesktopLanguageSettingsViewModel
import cash.p.terminal.shared.settings.LanguageCell
import cash.p.terminal.shared.settings.LanguageSettingsItem
import cash.p.terminal.strings.helpers.LocaleType
import cash.p.terminal.ui_compose.components.AppSelectorDialog
import cash.p.terminal.ui_compose.components.AppSelectorItem
import cash.p.terminal.ui_compose.components.ButtonSecondaryWithIcon
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
private fun DesktopLanguageSelector(enabled: Boolean, modifier: Modifier = Modifier) {
    val viewModel: DesktopLanguageSettingsViewModel = koinViewModel()
    var showDialog by remember { mutableStateOf(false) }
    LanguageSelectorButton(
        name = viewModel.currentName,
        flag = viewModel.currentFlag,
        enabled = enabled,
        onClick = { showDialog = true },
        modifier = modifier,
    )
    if (showDialog) {
        LanguageSelectorDialog(
            items = viewModel.items,
            onSelect = viewModel::onSelectLocale,
            onDismiss = { showDialog = false },
        )
    }
}

/** A first-run screen with the language button in its top-end corner (top-start in RTL). */
@Composable
internal fun WithLanguageSelector(enabled: Boolean, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        content()
        DesktopLanguageSelector(enabled = enabled, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp))
    }
}

@Composable
private fun LanguageSelectorButton(
    name: String,
    flag: DrawableResource?,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ButtonSecondaryWithIcon(
        modifier = modifier,
        title = name,
        iconRight = painterResource(Res.drawable.ic_down_arrow_20),
        onClick = onClick,
        enabled = enabled,
        leadingImage = flag?.let { painterResource(it) },
    )
}

@Composable
private fun LanguageSelectorDialog(
    items: List<LanguageSettingsItem>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AppSelectorDialog(
        title = stringResource(Res.string.Settings_Language),
        items = items.map {
            AppSelectorItem(title = it.name, selected = it.current, item = it, subtitle = it.nativeName)
        },
        onSelect = { onSelect(it.tag) },
        onDismiss = onDismiss,
        width = 360.dp,
        row = { row ->
            LanguageCell(
                title = row.item.name,
                subtitle = row.item.nativeName,
                icon = row.item.flag,
                checked = row.selected,
                onClick = null,
            )
        },
    )
}

private val previewItems = listOf(
    LanguageSettingsItem("en", "English", "English", LocaleType.en.flag, current = true),
    LanguageSettingsItem("ru", "Russian", "Русский", LocaleType.ru.flag, current = false),
    LanguageSettingsItem("de", "German", "Deutsch", LocaleType.de.flag, current = false),
)

@Preview
@Composable
private fun LanguageSelectorButtonPreview() {
    ComposeAppTheme {
        LanguageSelectorButton(name = "English", flag = LocaleType.en.flag, enabled = true, onClick = {})
    }
}

@Preview
@Composable
private fun LanguageSelectorDialogPreview() {
    ComposeAppTheme {
        LanguageSelectorDialog(items = previewItems, onSelect = {}, onDismiss = {})
    }
}

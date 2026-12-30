package cash.p.terminal.modules.zcashnetwork.privatelookup

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.Caution
import cash.p.terminal.resources.Button_Reset
import cash.p.terminal.resources.Button_Save
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.zcash_network_server_url
import cash.p.terminal.resources.zcash_private_lookup_invalid_url
import cash.p.terminal.resources.zcash_private_lookup_server
import cash.p.terminal.ui.compose.components.AddSourceScreen
import cash.p.terminal.ui.compose.components.FormsInput
import cash.p.terminal.ui.compose.components.toInputState
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.zcash.DEFAULT_PRIVATE_LOOKUP_URL
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PrivateLookupServerScreen(
    uiState: PrivateLookupServerViewModel.UiState,
    onUrlChange: (String) -> Unit,
    onReset: () -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
    windowInsets: WindowInsets = NavigationBarDefaults.windowInsets,
) {
    AddSourceScreen(
        title = stringResource(Res.string.zcash_private_lookup_server),
        onClose = onClose,
        onAdd = onSave,
        windowInsets = windowInsets,
        addTitle = Res.string.Button_Save,
    ) {
        HeaderText(stringResource(Res.string.zcash_network_server_url))
        FormsInput(
            modifier = Modifier.padding(horizontal = 16.dp),
            initial = uiState.url,
            singleLine = true,
            hint = DEFAULT_PRIVATE_LOOKUP_URL,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            state = uiState.caution.toInputState(),
            onValueChange = onUrlChange
        )
        if (uiState.canReset) {
            VSpacer(12.dp)
            ButtonSecondaryDefault(
                modifier = Modifier.padding(horizontal = 16.dp),
                title = stringResource(Res.string.Button_Reset),
                onClick = onReset,
            )
        }
    }
}

@Preview
@Composable
private fun PrivateLookupServerScreenDefaultPreview() {
    PrivateLookupServerScreenPreview(PrivateLookupServerViewModel.UiState(DEFAULT_PRIVATE_LOOKUP_URL))
}

@Preview
@Composable
private fun PrivateLookupServerScreenErrorPreview() {
    PrivateLookupServerScreenPreview(
        PrivateLookupServerViewModel.UiState(
            url = "http://search.example.com",
            caution = Caution(stringResource(Res.string.zcash_private_lookup_invalid_url), Caution.Type.Error),
        )
    )
}

@Composable
private fun PrivateLookupServerScreenPreview(uiState: PrivateLookupServerViewModel.UiState) {
    ComposeAppTheme {
        PrivateLookupServerScreen(uiState, onUrlChange = {}, onReset = {}, onSave = {}, onClose = {})
    }
}

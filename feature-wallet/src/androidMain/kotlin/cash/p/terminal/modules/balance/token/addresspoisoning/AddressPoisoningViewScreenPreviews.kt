package cash.p.terminal.modules.balance.token.addresspoisoning

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

@Suppress("UnusedPrivateMember")
@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AddressPoisoningViewScreenPreview() {
    ComposeAppTheme {
        AddressPoisoningViewScreen(
            uiState = previewAddressPoisoningUiState(),
            onSelect = {},
            onToggleSmartMiddle = {},
            onClose = {},
        )
    }
}

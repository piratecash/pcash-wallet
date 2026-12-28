package cash.p.terminal.modules.walletconnect

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSBottomSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_Error_NoWallet
import cash.p.terminal.resources.WalletConnect_Title
import cash.p.terminal.resources.ic_wallet_connect_24
import cash.p.terminal.resources.wallet_connect_unavailable
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

class WCErrorNoAccountSheet : HSBottomSheet(DesktopPresentation.Window(closeOnClickOutside = true)) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        WalletConnectWarning(Res.string.WalletConnect_Error_NoWallet, onCloseClick = navigation::navigateUpSafely)
    }
}

class WCUnavailableSheet : HSBottomSheet(DesktopPresentation.Window(closeOnClickOutside = true)) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        WalletConnectWarning(Res.string.wallet_connect_unavailable, onCloseClick = navigation::navigateUpSafely)
    }
}

@Composable
private fun WalletConnectWarning(text: StringResource, onCloseClick: () -> Unit) {
    BottomSheetHeader(
        iconPainter = painterResource(Res.drawable.ic_wallet_connect_24),
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.brandDefault),
        title = stringResource(Res.string.WalletConnect_Title),
        onCloseClick = onCloseClick
    ) {
        TextImportantWarning(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 16.dp),
            text = stringResource(text)
        )
        ButtonPrimaryYellow(
            modifier = Modifier
                .padding(vertical = 20.dp, horizontal = 24.dp)
                .fillMaxWidth(),
            title = stringResource(Res.string.Button_Close),
            onClick = onCloseClick
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Preview
@Composable
private fun WalletConnectErrorNoAccountPreview() {
    ComposeAppTheme {
        WalletConnectWarning(Res.string.WalletConnect_Error_NoWallet, onCloseClick = {})
    }
}

@Preview
@Composable
private fun WalletConnectUnavailablePreview() {
    ComposeAppTheme {
        WalletConnectWarning(Res.string.wallet_connect_unavailable, onCloseClick = {})
    }
}

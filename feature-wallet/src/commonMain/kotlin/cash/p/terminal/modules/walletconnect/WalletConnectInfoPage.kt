package cash.p.terminal.modules.walletconnect

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.feature.wallet.WalletPlatformPages
import cash.p.terminal.modules.markdown.MarkdownContent
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_info
import cash.p.terminal.resources.ic_close_24
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.entities.ViewState
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

class WalletConnectInfoPage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val platformPages = koinInject<WalletPlatformPages>()
        WalletConnectInfoScreen(
            onCloseClick = navigation::navigateUpSafely,
            onUrlClick = { url -> platformPages.openMarkdownOrWeblink(navigation, url) },
        )
    }
}

@Composable
private fun WalletConnectInfoScreen(
    onCloseClick: () -> Unit,
    onUrlClick: (String) -> Unit,
) {
    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                menuItems = listOf(
                    MenuItem(
                        title = TranslatableString.ResString(Res.string.Button_Close),
                        icon = Res.drawable.ic_close_24,
                        onClick = onCloseClick
                    )
                )
            )
        }
    ) {
        MarkdownContent(
            modifier = Modifier.padding(it),
            viewState = ViewState.Success,
            markdownContent = stringResource(Res.string.WalletConnect_info),
            addFooter = true,
            onRetryClick = {},
            onUrlClick = onUrlClick
        )
    }
}

@Preview
@Composable
private fun WalletConnectInfoScreenPreview() {
    ComposeAppTheme {
        WalletConnectInfoScreen(onCloseClick = {}, onUrlClick = {})
    }
}

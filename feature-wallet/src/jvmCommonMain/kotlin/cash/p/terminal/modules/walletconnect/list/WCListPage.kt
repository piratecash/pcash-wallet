package cash.p.terminal.modules.walletconnect.list

import androidx.compose.runtime.Composable
import cash.p.terminal.modules.walletconnect.list.ui.WCSessionsScreen
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage

class WCListPage(val input: Input?) : HSPage(requiresUnlockedWallet = true) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        WCSessionsScreen(
            navigation,
            input?.deepLinkUri
        )
    }

    data class Input(val deepLinkUri: String)
}

package cash.p.terminal.modules.addtoken.blockchainselector

import androidx.compose.runtime.Composable
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.modules.contacts.screen.BlockchainSelectorContent
import cash.p.terminal.navigation.navigateUpSafely
import io.horizontalsystems.core.entities.Blockchain

class AddTokenBlockchainSelectorPage(
    private val blockchains: List<Blockchain>,
    private val selectedBlockchain: Blockchain,
) : HSPage(desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = true)) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        BlockchainSelectorContent(
            blockchains = blockchains,
            selectedItem = selectedBlockchain,
            onSelect = { blockchain ->
                navigation.setResult(this, Result(blockchain))
                navigation.navigateUpSafely()
            },
            onNavigateToBack = navigation::navigateUpSafely,
        )
    }

    data class Result(val blockchain: Blockchain)
}

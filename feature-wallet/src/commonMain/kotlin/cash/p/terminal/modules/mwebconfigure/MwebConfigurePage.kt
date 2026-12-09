package cash.p.terminal.modules.mwebconfigure

import io.horizontalsystems.core.common.CommonParcelable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import cash.p.terminal.core.title
import cash.p.terminal.modules.enablecoin.restoresettings.TokenConfig
import cash.p.terminal.modules.moneroconfigure.MoneroConfigureRoute
import cash.p.terminal.modules.moneroconfigure.OneShotBackHandler
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.common.CommonParcelize
import org.koin.compose.viewmodel.koinViewModel
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.restoreheight_hint_block_only

class MwebConfigurePage(val input: Input) : HSPage(
    desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = false),
) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        OneShotBackHandler { close(navigation) }
        val initialConfig = input.initialConfig
        val viewModel: MwebConfigureViewModel = koinViewModel()

        LaunchedEffect(initialConfig) {
            viewModel.setInitialConfig(initialConfig)
        }

        MoneroConfigureRoute(
            title = TokenType.Mweb.title,
            blockchainType = BlockchainType.Litecoin,
            heightHintRes = Res.string.restoreheight_hint_block_only,
            onCloseWithResult = {
                viewModel.onClosed()
                closeWithConfig(it, navigation)
            },
            onCloseClick = { close(navigation) },
            onModeSelect = viewModel::onModeSelect,
            onSetBirthdayHeight = viewModel::setBirthdayHeight,
            onDoneClick = viewModel::onDoneClick,
            uiState = viewModel.uiState,
        )
    }

    private fun closeWithConfig(config: TokenConfig, navigation: HSNavigation) {
        navigation.setResult(this, Result(config))
        navigation.navigateUp()
    }

    private fun close(navigation: HSNavigation) {
        navigation.setResult(this, Result(null))
        navigation.navigateUpSafely()
    }

    @CommonParcelize
    data class Result(val config: TokenConfig?) : CommonParcelable

    @CommonParcelize
    data class Input(val initialConfig: TokenConfig?) : CommonParcelable
}

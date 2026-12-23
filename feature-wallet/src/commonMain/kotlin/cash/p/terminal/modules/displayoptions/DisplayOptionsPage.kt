package cash.p.terminal.modules.displayoptions

import io.horizontalsystems.core.common.CommonParcelable
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import io.horizontalsystems.core.common.CommonParcelize
import org.koin.compose.viewmodel.koinViewModel

class DisplayOptionsPage : HSPage(
    desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = false),
    requiresUnlockedWallet = true,
) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel: DisplayOptionsViewModel = koinViewModel()
        val uiState = viewModel.uiState.collectAsStateWithLifecycle()

        navigation.setResult(this, Result())
        DisplayOptionsScreen(
            navigation = navigation,
            uiState = uiState.value,
            onPricePeriodChanged = viewModel::onPricePeriodChanged,
            onPercentChangeToggled = viewModel::onPercentChangeToggled,
            onPriceChangeToggled = viewModel::onPriceChangeToggled,
            onRoundingAmountMainPageToggled = viewModel::onRoundingAmountMainPageToggled,
            onShowNftCollectionsToggle = viewModel::onShowNftCollectionsToggled,
        )
    }

    @CommonParcelize
    class Result : CommonParcelable
}

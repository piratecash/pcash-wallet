package cash.p.terminal.modules.market.finance

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.modules.coin.CoinPage
import cash.p.terminal.modules.market.MarketPages
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSBottomSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.slideFromRightSafely
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.ui_compose.CoinFragmentInput
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.StackingType
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** [onShowWallet] brings the list in "Markets" back to the wallet coins once the sheet is closed. */
class FinancePage(
    private val initialTab: FinanceTab,
    private val onShowWallet: () -> Unit,
) : HSBottomSheet(DesktopPresentation.Window(closeOnClickOutside = true)) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = koinViewModel<FinanceViewModel> { parametersOf(initialTab) }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        val marketPages = koinInject<MarketPages>()
        val cardLock by koinInject<HardwareCardVerificationManager>().activeAccountLockStateFlow
            .collectAsStateWithLifecycle()
        val isUnlocked = cardLock == HardwareCardLockState.UNLOCKED
        val actions = remember(viewModel, navigation, marketPages, isUnlocked) {
            val onOpenStaking = { coin: StackingType -> openStaking(navigation, marketPages, coin) }
            financeActions(viewModel, navigation, onOpenStaking.takeIf { isUnlocked }, onShowWallet)
        }
        ComposeAppTheme { FinanceScreen(state, actions) }
    }
}

private fun financeActions(
    viewModel: FinanceViewModel,
    navigation: HSNavigation,
    onOpenStaking: ((StackingType) -> Unit)?,
    onShowWallet: () -> Unit,
) =
    FinanceActions(
        onSelectTab = viewModel::onSelectTab,
        onSelectStakingCoin = viewModel::onSelectStakingCoin,
        onStakeInput = viewModel::onStakeInput,
        onInsertBalance = viewModel::onInsertBalance,
        onCalculateStaking = viewModel::onCalculateStaking,
        onOpenStaking = onOpenStaking,
        onOpenCoin = { id -> openCoin(navigation, CoinFragmentInput(id)) },
        onCompare = { id, withId ->
            openCoin(navigation, CoinFragmentInput(id, compareUid = withId, period = ChartPeriod.DAY.name))
        },
        onShowWallet = {
            if (navigation.navigateUpSafely()) onShowWallet()
        },
        onRetry = viewModel::onRetry,
        onClose = navigation::navigateUpSafely,
    )

private fun openCoin(navigation: HSNavigation, input: CoinFragmentInput) {
    navigation.slideFromRightSafely(CoinPage(input))
}

private fun openStaking(navigation: HSNavigation, marketPages: MarketPages, coin: StackingType) {
    marketPages.staking(coin.coinUid)?.let(navigation::slideFromRightSafely)
}

package cash.p.terminal.modules.coin.page

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.modules.market.converter.ConverterSide
import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.home.labelRes
import cash.p.terminal.modules.market.picker.CoinPickerViewModel
import cash.p.terminal.modules.market.picker.PickerPurpose
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSBottomSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.coin_compare_with
import cash.p.terminal.resources.coin_pick_from
import cash.p.terminal.resources.coin_pick_to
import cash.p.terminal.resources.coin_picker_all_crypto
import cash.p.terminal.resources.coin_picker_crypto
import cash.p.terminal.resources.coin_picker_popular
import cash.p.terminal.resources.coin_replace_coin
import cash.p.terminal.resources.market_pick_pcash_title
import cash.p.terminal.resources.market_rank_limit_title
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

private val SheetPresentation = DesktopPresentation.Window(closeOnClickOutside = true)

/** What a picked coin is for; the title and the purpose of the list follow from it. */
internal sealed interface PickerGoal {
    data object Rank : PickerGoal
    data class Compare(val side: PairSide?) : PickerGoal
    data class Converter(val side: ConverterSide) : PickerGoal
}

internal class CoinPickerSheet(
    private val goal: PickerGoal,
    private val purpose: PickerPurpose,
    private val state: CoinPageState,
    private val onPick: (ConverterUnit) -> Unit,
) : HSBottomSheet(SheetPresentation) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = koinViewModel<CoinPickerViewModel> { parametersOf(purpose) }
        val pickerState by viewModel.uiState.collectAsStateWithLifecycle()
        ComposeAppTheme {
            CoinPickerSheetContent(
                title = title(),
                state = pickerState,
                titles = if (purpose is PickerPurpose.ByRank) {
                    null
                } else {
                    PickerTitles(popularTitle(), cryptoTitle(), hasPrices = purpose is PickerPurpose.CompareWith)
                },
                onQueryChange = viewModel::onQueryChange,
                onPick = {
                    onPick(it)
                    navigation.navigateUpSafely()
                },
                onRetry = viewModel::onRetry,
                onClose = navigation::navigateUpSafely,
            )
        }
    }

    @Composable
    private fun popularTitle() = stringResource(
        if (goal is PickerGoal.Compare) Res.string.market_pick_pcash_title else Res.string.coin_picker_popular,
    )

    @Composable
    private fun cryptoTitle() = if (goal is PickerGoal.Converter) {
        stringResource(Res.string.coin_picker_all_crypto)
    } else {
        stringResource(Res.string.coin_picker_crypto, stringResource(state.key.period.labelRes()))
    }

    @Composable
    private fun title(): String = when (goal) {
        PickerGoal.Rank -> stringResource(Res.string.market_rank_limit_title)
        is PickerGoal.Compare -> when (goal.side) {
            null -> stringResource(Res.string.coin_compare_with, state.coin.symbol)
            else -> stringResource(
                Res.string.coin_replace_coin,
                if (goal.side == PairSide.A) state.coin.symbol else state.comparison?.coinB?.symbol.orEmpty(),
            )
        }

        is PickerGoal.Converter -> stringResource(
            if (goal.side == ConverterSide.Top) Res.string.coin_pick_from else Res.string.coin_pick_to,
        )
    }
}

/** Each sheet below reads the live state, so a network that was just added shows as added. */
internal abstract class CoinStateSheet(
    private val viewModel: CoinPageViewModel,
    private val ui: CoinPageUi,
) : HSBottomSheet(SheetPresentation) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        val actions = rememberCoinPageActions(navigation, viewModel, ui, state.coin.id)
        ComposeAppTheme { Content(state, actions, navigation) }
    }

    @Composable
    abstract fun Content(state: CoinPageState, actions: CoinPageActions, navigation: HSNavigation)
}

internal class ChartSettingsSheet(viewModel: CoinPageViewModel, private val ui: CoinPageUi) :
    CoinStateSheet(viewModel, ui) {
    @Composable
    override fun Content(state: CoinPageState, actions: CoinPageActions, navigation: HSNavigation) =
        ChartSettingsSheetContent(ui, navigation::navigateUpSafely)
}

internal class NetworksSheet(viewModel: CoinPageViewModel, ui: CoinPageUi) : CoinStateSheet(viewModel, ui) {
    @Composable
    override fun Content(state: CoinPageState, actions: CoinPageActions, navigation: HSNavigation) =
        NetworksSheetContent(state, actions, navigation::navigateUpSafely)
}

internal class NetworkSheet(viewModel: CoinPageViewModel, ui: CoinPageUi, private val networkId: String) :
    CoinStateSheet(viewModel, ui) {
    @Composable
    override fun Content(state: CoinPageState, actions: CoinPageActions, navigation: HSNavigation) {
        state.networks.firstOrNull { it.id == networkId }?.let {
            NetworkSheetContent(it, state, actions, navigation::navigateUpSafely)
        }
    }
}

internal class WalletSheet(private val viewModel: CoinPageViewModel, private val ui: CoinPageUi) :
    CoinStateSheet(viewModel, ui) {
    @Composable
    override fun Content(state: CoinPageState, actions: CoinPageActions, navigation: HSNavigation) {
        val converter by viewModel.converter.uiState.collectAsStateWithLifecycle()
        val convertBalance = {
            actions.onConvertBalance()
            ui.requestConverter()
            navigation.navigateUpSafely()
            Unit
        }
        WalletSheetContent(
            state, actions,
            onToConverter = convertBalance.takeIf { converter != null },
            onClose = navigation::navigateUpSafely,
        )
    }
}

/** Keeps the operation it was opened for: the state of the network may change while the user decides. */
internal class ConfirmNetworkSheet(
    private val viewModel: CoinPageViewModel,
    ui: CoinPageUi,
    private val networkId: String,
    private val isHide: Boolean,
    private val onOpenCoinManager: () -> Unit,
) : CoinStateSheet(viewModel, ui) {
    @Composable
    override fun Content(state: CoinPageState, actions: CoinPageActions, navigation: HSNavigation) {
        val row = state.networks.firstOrNull { it.id == networkId } ?: return
        ConfirmNetworkSheetContent(
            row = row,
            symbol = state.coin.symbol,
            isHide = isHide,
            onConfirm = {
                val needsCoinManager = if (isHide) {
                    viewModel.hideNetwork(row.id)
                    false
                } else {
                    viewModel.addNetwork(row.id)
                }
                navigation.navigateUpSafely()
                if (needsCoinManager) onOpenCoinManager()
            },
            onClose = navigation::navigateUpSafely,
            needsScan = viewModel.needsScan(row.id),
        )
    }
}

internal class LinksSheet(viewModel: CoinPageViewModel, ui: CoinPageUi, private val group: LinkGroup) :
    CoinStateSheet(viewModel, ui) {
    @Composable
    override fun Content(state: CoinPageState, actions: CoinPageActions, navigation: HSNavigation) =
        LinksSheetContent(group, state.coin.name ?: state.coin.symbol, actions.onOpenLink, navigation::navigateUpSafely)
}

internal class ExplainSheet(viewModel: CoinPageViewModel, ui: CoinPageUi) : CoinStateSheet(viewModel, ui) {
    @Composable
    override fun Content(state: CoinPageState, actions: CoinPageActions, navigation: HSNavigation) {
        val second = remember(state.comparison) { state.comparison?.coinB?.symbol.orEmpty() }
        ExplainSheetContent(state.coin.symbol, second, navigation::navigateUpSafely)
    }
}

package cash.p.terminal.featureStacking.ui.staking

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cash.p.terminal.featureStacking.ui.calculatorScreen.CalculatorActions
import cash.p.terminal.featureStacking.ui.calculatorScreen.CalculatorScreen
import cash.p.terminal.featureStacking.ui.calculatorScreen.CalculatorUIState
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StackingCoinScreen
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StackingCoinUIState
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StackingCoinViewModel
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.stacking
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.BottomSheetSurface
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.Tabs
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.StackingType
import cash.p.terminal.wallet.Token
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StackingScreen(
    uiState: StackingUIState,
    calculatorUIState: CalculatorUIState,
    calculatorActions: CalculatorActions,
    onTabChanged: (StackingType) -> Unit,
    onBuyClicked: (Token) -> Unit,
    onChartClicked: (String) -> Unit,
    onClickClose: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    var calculatorType by remember { mutableStateOf<StackingType?>(null) }
    // One retained view model per tab: the key keeps the three coins apart.
    val viewModels = StackingType.entries.associateWith { type ->
        koinViewModel<StackingCoinViewModel>(key = type.name) { parametersOf(type) }
    }
    calculatorType?.let { type ->
        CalculatorSheet(
            uiState = calculatorUIState,
            actions = calculatorActions,
            coinState = viewModels.getValue(type).uiState.value,
            onDismiss = { calculatorType = null },
        )
    }
    Scaffold(
        topBar = {
            AppBar(
                title = stringResource(Res.string.stacking),
                navigationIcon = {
                    HsBackButton(onClick = onClickClose)
                }
            )
        },
        containerColor = ComposeAppTheme.colors.backgroundBase,
    ) {
        Column(Modifier.padding(it)) {
            val pagerState =
                rememberPagerState(
                    initialPage = uiState.tabs.indexOfFirst { tab -> tab.selected }
                ) { uiState.tabs.size }

            Tabs(tabs = uiState.tabs, onClick = { tab ->
                onTabChanged(tab)
                coroutineScope.launch {
                    pagerState.scrollToPage(tab.ordinal)
                }
            })
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = false
            ) { page ->
                val type = uiState.tabs[page].item
                StackingCoinScreen(
                    onBuyClicked = onBuyClicked,
                    onCalculatorClicked = { prefill ->
                        calculatorActions.onOpen(type, prefill)
                        calculatorType = type
                    },
                    onChartClicked = onChartClicked,
                    viewModel = viewModels.getValue(type),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalculatorSheet(
    uiState: CalculatorUIState,
    actions: CalculatorActions,
    coinState: StackingCoinUIState,
    onDismiss: () -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val currentActions by rememberUpdatedState(actions)
    // The prefill of a hidden balance is the example amount, so no hidden amount stays in the sheet.
    LaunchedEffect(coinState.balanceHidden) {
        if (coinState.balanceHidden) currentActions.onOpen(coinState.type, coinState.calculatorPrefill)
    }
    TransparentModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss,
        closeOnClickOutside = false,
    ) {
        BottomSheetSurface {
            CalculatorScreen(
                uiState = uiState,
                onValueChanged = actions.onValueChange,
                onDoneClicked = {
                    coroutineScope.launch { sheetState.hide() }.invokeOnCompletion {
                        if (!sheetState.isVisible) onDismiss()
                    }
                })
        }
    }
}

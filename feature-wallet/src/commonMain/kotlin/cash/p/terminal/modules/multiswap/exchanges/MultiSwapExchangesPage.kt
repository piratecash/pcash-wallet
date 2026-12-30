package cash.p.terminal.modules.multiswap.exchanges

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import org.jetbrains.compose.resources.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.usecase.ResolveTransactionItemUseCase
import cash.p.terminal.feature.wallet.WalletPlatformPages
import cash.p.terminal.modules.multiswap.MultiSwapLegInfo
import cash.p.terminal.modules.multiswap.SwapAmountDirection
import cash.p.terminal.modules.multiswap.SwapConfirmBalanceParams
import cash.p.terminal.modules.multiswap.SwapConfirmNavigation
import cash.p.terminal.modules.multiswap.SwapConfirmQuoteParams
import cash.p.terminal.modules.multiswap.SwapConfirmScreen
import cash.p.terminal.modules.multiswap.SwapProviderQuote
import cash.p.terminal.modules.multiswap.SwapSelectProviderScreen
import cash.p.terminal.modules.multiswap.SwapSelectProviderViewModel
import cash.p.terminal.modules.multiswap.SwapTransactionSettingsPage
import cash.p.terminal.modules.multiswap.swapConfirmViewModel
import cash.p.terminal.modules.multiswap.providers.SwapProvidersRepository
import cash.p.terminal.modules.multiswap.exchange.MultiSwapExchangeScreen
import cash.p.terminal.modules.multiswap.exchange.MultiSwapExchangeViewModel
import cash.p.terminal.modules.multiswap.providersettings.SwapProvidersSettingsPage
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.transactionInfo.TransactionInfoPage
import cash.p.terminal.modules.transactions.TransactionsViewModel
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import cash.p.terminal.ui.compose.components.ErrorHudEffect
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.reflect.KClass
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Swap
import cash.p.terminal.resources.swap_create_wallets
import cash.p.terminal.resources.swap_creating_wallets
import cash.p.terminal.ui_compose.components.rememberHudMessenger

class MultiSwapExchangesPage(
    val pendingMultiSwapId: String? = null,
) : HSPage(requiresUnlockedWallet = true) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        if (pendingMultiSwapId != null) {
            ExchangeDetailContent(
                swapId = pendingMultiSwapId,
                detailPage = this,
                navigation = navigation,
            )
        } else {
            ExchangesListContent(
                viewModel = koinViewModel<MultiSwapExchangesViewModel>(),
                navigation = navigation,
                page = this,
            )
        }
    }
}

private class MultiSwapExchangeDetailPage(private val swapId: String) : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        ExchangeDetailContent(
            swapId = swapId,
            detailPage = this,
            navigation = navigation,
        )
    }
}

private class MultiSwapLeg2SelectProviderPage(
    private val swapId: String,
    private val detailOwner: KClass<out HSPage>,
) : HSPage(desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = true)) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.exchangeViewModel(swapId, detailOwner)
        CloseDetailEffect(viewModel, navigation, this, detailOwner)
        val quotes = viewModel.leg2Quotes
        if (quotes.isEmpty()) {
            LaunchedEffect(Unit) {
                navigation.navigateUpFrom(this@MultiSwapLeg2SelectProviderPage)
            }
            return
        }
        val selectProviderViewModel = viewModel<SwapSelectProviderViewModel>(
            factory = SwapSelectProviderViewModel.Factory(quotes, SwapAmountDirection.In)
        )
        val swapProvidersRepository = remember { getKoinInstance<SwapProvidersRepository>() }
        val disabledIds by swapProvidersRepository.disabledIds.collectAsStateWithLifecycle()
        val hud = rememberHudMessenger()
        SwapSelectProviderScreen(
            onClickClose = navigation::navigateUpSafely,
            onClickSettings = {
                navigation.slideFromRight(SwapProvidersSettingsPage())
            },
            quotes = selectProviderViewModel.uiState.quoteViewItems,
            currentQuote = viewModel.selectedLeg2Quote,
            mandatoryProviderIds = SwapProvidersRepository.MANDATORY_IDS,
            disabledProviderIds = disabledIds,
            sortType = selectProviderViewModel.uiState.sortType,
            onSortTypeChange = selectProviderViewModel::setSortType,
            onToggleProvider = swapProvidersRepository::setDisabled,
            swapRates = {
                hud.vibrate()
                selectProviderViewModel.swapRates()
            },
            onSelectQuote = { quote ->
                viewModel.onSelectLeg2Quote(quote)
                navigation.navigateUpSafely()
            }
        )
    }
}

internal class MultiSwapLeg2ConfirmPage(
    private val swapId: String,
    private val detailOwner: KClass<out HSPage>,
) : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.exchangeViewModel(swapId, detailOwner)
        val quote = viewModel.selectedLeg2Quote ?: run {
            LaunchedEffect(Unit) { navigation.navigateUpFrom(this@MultiSwapLeg2ConfirmPage) }
            return
        }
        val confirmNavigation = SwapConfirmNavigation(navigation, MultiSwapExchangesPage::class)
        val quoteParams = leg2QuoteParams(quote)
        // The route is deleted after an unknown outcome too, but its warning has to stay until the user leaves.
        if (swapConfirmViewModel(confirmNavigation, quoteParams).sendResult !is SendResult.MaybeSent) {
            CloseDetailEffect(viewModel, navigation, this, detailOwner)
        }
        val balanceState by viewModel.leg2BalanceStateFlow.collectAsStateWithLifecycle(
            viewModel.leg2BalanceStateFlow.value
        )
        SwapConfirmScreen(
            navigation = confirmNavigation,
            quoteParams = quoteParams,
            balanceParams = SwapConfirmBalanceParams(
                provider = quote.provider,
                displayBalance = balanceState.displayBalance,
                balanceHidden = viewModel.leg2BalanceHidden,
                feeToken = balanceState.feeToken,
                feeCoinBalance = balanceState.feeCoinBalance,
            ),
            onToggleHideBalance = viewModel::toggleLeg2BalanceHidden,
            onReapprove = {},
            changeAmountSupported = false,
            onOpenSettings = {
                navigation.slideFromRight(SwapTransactionSettingsPage(MultiSwapLeg2ConfirmPage::class))
            },
        )
    }

    private fun leg2QuoteParams(quote: SwapProviderQuote) = SwapConfirmQuoteParams(
        quote = quote,
        settings = emptyMap(),
        direction = SwapAmountDirection.In,
        requestedAmountOut = null,
        multiSwapLegInfo = MultiSwapLegInfo.Leg2(swapId),
    )
}

@Composable
private fun HSNavigation.exchangeViewModel(
    swapId: String,
    detailOwner: KClass<out HSPage>,
): MultiSwapExchangeViewModel = koinViewModel(
    viewModelStoreOwner = viewModelStoreOwnerForPage(detailOwner),
) { parametersOf(swapId) }

// The detail and its leg-2 pages close together, as they did inside one nested host.
@Composable
private fun CloseDetailEffect(
    viewModel: MultiSwapExchangeViewModel,
    navigation: HSNavigation,
    caller: HSPage,
    detailOwner: KClass<out HSPage>,
) {
    LaunchedEffect(viewModel.closeScreen) {
        // An exiting caller must not pop another instance of detailOwner.
        if (viewModel.closeScreen && navigation.backStack.any { it === caller }) {
            navigation.removeLastUntil(detailOwner, inclusive = true)
        }
    }
}

@Composable
private fun ExchangesListContent(
    viewModel: MultiSwapExchangesViewModel,
    navigation: HSNavigation,
    page: HSPage,
) {
    LaunchedEffect(Unit) {
        snapshotFlow { viewModel.uiState.items }
            .drop(1)
            .filter { it.isEmpty() }
            .collect { navigation.navigateUpFrom(page) }
    }

    MultiSwapExchangesScreen(
        uiState = viewModel.uiState,
        onSelect = { item -> navigation.slideFromRight(MultiSwapExchangeDetailPage(item.id)) },
        onDelete = viewModel::onDelete,
        onBack = navigation::navigateUpSafely,
    )
}

@Composable
private fun ExchangeDetailContent(
    swapId: String,
    detailPage: HSPage,
    navigation: HSNavigation,
) {
    val detailOwner = detailPage::class
    val transactionsViewModel = koinViewModel<TransactionsViewModel>(
        viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(koinInject<WalletPlatformPages>().mainPage),
    )
    val viewModel = koinViewModel<MultiSwapExchangeViewModel> {
        parametersOf(swapId)
    }
    val resolveTransactionItem = koinInject<ResolveTransactionItemUseCase>()
    val coroutineScope = rememberCoroutineScope()

    CloseDetailEffect(viewModel, navigation, detailPage, detailOwner)
    ErrorHudEffect(viewModel.errorEvent, viewModel::onErrorShown)

    LifecycleResumeEffect(Unit) {
        viewModel.resumeTimer()
        onPauseOrDispose { viewModel.pauseTimer() }
    }
    MultiSwapExchangeScreen(
        uiState = viewModel.uiState,
        timeRemainingProgress = { viewModel.timeRemainingProgress },
        onSwap = {
            val action = viewModel.uiState?.actionCreate
            if (action != null && !action.inProgress) {
                viewModel.createMissingWallets(action.tokensToAdd)
            } else if (action == null && viewModel.selectedLeg2Quote != null) {
                navigation.slideFromRight(MultiSwapLeg2ConfirmPage(swapId, detailOwner))
            }
        },
        swapButtonTitle = when {
            viewModel.uiState?.actionCreate?.inProgress == true ->
                stringResource(Res.string.swap_creating_wallets)

            viewModel.uiState?.actionCreate != null ->
                stringResource(Res.string.swap_create_wallets)

            else -> stringResource(Res.string.Swap)
        },
        onRefresh = viewModel::refreshQuotes,
        onContinueLater = viewModel::onContinueLater,
        onDeleteAndClose = viewModel::onDeleteAndClose,
        onBack = navigation::navigateUpSafely,
        onClickProvider = {
            if (viewModel.leg2Quotes.isNotEmpty()) {
                navigation.slideFromBottom(MultiSwapLeg2SelectProviderPage(swapId, detailOwner))
            }
        },
        onClickLeg1 = {
            coroutineScope.launch {
                val recordUid = viewModel.leg1NavigationRecordUid ?: return@launch
                val transactionItem = resolveTransactionItem(recordUid) ?: return@launch
                transactionsViewModel.tmpItemToShow = transactionItem
                navigation.slideFromBottom(TransactionInfoPage())
            }
        },
    )
}

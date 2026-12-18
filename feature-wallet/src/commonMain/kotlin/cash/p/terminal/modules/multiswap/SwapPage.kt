package cash.p.terminal.modules.multiswap

import cash.p.terminal.modules.premium.PremiumAmountHint
import cash.p.terminal.modules.premium.rememberPremiumLossCheck
import cash.p.terminal.premium.domain.rule.PremiumCoin
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import cash.p.terminal.core.userMessage
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.modules.multiswap.action.ActionCreate
import cash.p.terminal.modules.multiswap.action.ISwapProviderAction
import cash.p.terminal.modules.fee.FeeInfoSection
import cash.p.terminal.modules.fee.feeBalanceMayBeShortText
import cash.p.terminal.modules.send.tron.TronResourcesSection
import cash.p.terminal.modules.fee.QuoteInfoRow
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.isOffChain
import cash.p.terminal.modules.multiswap.settings.SwapTransactionSettingsScreen
import cash.p.terminal.modules.multiswap.exchange.MultiSwapExchangeScreen
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.rememberResultLauncher
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SwapSettings_Title
import cash.p.terminal.resources.ic_manage_2_24
import cash.p.terminal.ui.compose.Keyboard
import cash.p.terminal.ui.compose.components.CardsSwapInfo
import cash.p.terminal.ui.compose.components.CoinImage
import cash.p.terminal.ui.compose.components.HSRow
import cash.p.terminal.ui.compose.components.SuggestionsBar
import cash.p.terminal.ui.compose.components.keepTextFieldFocus
import cash.p.terminal.ui.compose.observeKeyboardState
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui.compose.components.SwapDirectionIndicator
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.HsImage
import cash.p.terminal.ui_compose.components.MenuItemTimeoutIndicator
import cash.p.terminal.ui_compose.components.TextImportantError
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_grey
import cash.p.terminal.ui_compose.components.headline1_grey
import cash.p.terminal.ui_compose.components.micro_grey
import cash.p.terminal.ui_compose.components.subhead1_brand
import cash.p.terminal.ui_compose.components.subhead1_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.theme.ColoredTextStyle
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.badge
import io.horizontalsystems.core.entities.Currency
import cash.p.terminal.core.ethereum.toCautionViewItem
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.modules.multiswap.providers.SwapProvidersRepository
import cash.p.terminal.modules.evmfee.Cautions
import cash.p.terminal.modules.multiswap.providersettings.SwapProvidersSettingsPage
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui_compose.components.MenuItem
import io.horizontalsystems.core.toBigDecimalOrNullExt
import java.math.BigDecimal
import java.net.UnknownHostException
import cash.p.terminal.modules.managewallets.ManageWalletsModule
import cash.p.terminal.modules.managewallets.MoneroRestoreHeightRequests
import cash.p.terminal.modules.managewallets.ManageWalletsViewModel
import cash.p.terminal.modules.enablecoin.restoresettings.RestoreSettingsViewModel
import cash.p.terminal.modules.enablecoin.restoresettings.openRestoreSettingsDialog
import cash.p.terminal.ui_compose.components.InfoBottomSheet
import cash.p.terminal.modules.multiswap.settings.SwapSettingsScreen
import cash.p.terminal.modules.offline.OfflineBlockedBottomSheet
import cash.p.terminal.modules.offline.OfflineOperationGate
import androidx.annotation.Keep
import kotlin.reflect.KClass
import cash.p.terminal.resources.ic_attention_20
import cash.p.terminal.resources.tron_controlled_by_others_warning
import cash.p.terminal.resources.CoinPlatforms_Native
import cash.p.terminal.resources.Hud_Text_NoInternet
import cash.p.terminal.resources.Swap
import cash.p.terminal.resources.SwapInfo_PriceImpactDescription
import cash.p.terminal.resources.SwapInfo_PriceImpactTitle
import cash.p.terminal.resources.Swap_EnterAmount
import cash.p.terminal.resources.Swap_ErrorHighPriceImpact
import cash.p.terminal.resources.Swap_ErrorInsufficientBalance
import cash.p.terminal.modules.balance.monero.MoneroAwaitingBalance
import cash.p.terminal.modules.balance.monero.formatAmounts
import cash.p.terminal.resources.Swap_ErrorNoProviders
import cash.p.terminal.resources.Swap_ErrorNoQuote
import cash.p.terminal.resources.Swap_ErrorWalletNotSynced
import cash.p.terminal.resources.Swap_ErrorWalletSyncing
import cash.p.terminal.resources.Swap_FiatPriceImpact
import cash.p.terminal.resources.Swap_Percent
import cash.p.terminal.resources.Swap_Price
import cash.p.terminal.resources.Swap_PriceImpact
import cash.p.terminal.resources.Swap_PriceImpactTooHigh
import cash.p.terminal.resources.Swap_Proceed
import cash.p.terminal.resources.Swap_Quoting
import cash.p.terminal.resources.Swap_SelectTokenIn
import cash.p.terminal.resources.Swap_SelectTokenOut
import cash.p.terminal.resources.Swap_TokenSelectorTitle
import cash.p.terminal.resources.Swap_YouGet
import cash.p.terminal.resources.Swap_YouPay
import cash.p.terminal.resources.estimated_fee
import cash.p.terminal.resources.ic_arrow_big_down_20
import cash.p.terminal.resources.ic_arrow_right
import cash.p.terminal.resources.ic_arrow_swap3_20
import cash.p.terminal.resources.ic_info_20
import cash.p.terminal.resources.swap_checking_other_options
import cash.p.terminal.resources.swap_estimated_amount_warning
import cash.p.terminal.resources.swap_no_enabled_providers
import cash.p.terminal.resources.swap_no_providers_for_this_amount
import cash.p.terminal.resources.swap_out_of_min_amount
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.zec_refund_address_error
import io.horizontalsystems.core.IAppNumberFormatter
import cash.p.terminal.ui_compose.components.rememberHudMessenger

class SwapPage(val tokenIn: Token? = null, val tokenOut: Token? = null) : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        SwapScreen(navigation = navigation, tokenIn = tokenIn, tokenOut = tokenOut)
    }
}

/** The flow's SwapViewModel, created by [SwapPage]. */
@Composable
private fun HSNavigation.swapViewModel(): SwapViewModel = viewModel(
    viewModelStoreOwner = viewModelStoreOwnerForPage(SwapPage::class),
    factory = SwapViewModel.Factory(null, null),
)

private class SwapSelectCoinPage(private val direction: SwapCoinDirection) : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.swapViewModel()
        val otherToken = viewModel.uiState.otherToken(direction)
        val titleResId = direction.titleResId()
        val offlineGate = remember { getKoinInstance<OfflineOperationGate>() }
        val walletManager = remember { getKoinInstance<IWalletManager>() }
        var blockedWallet by remember { mutableStateOf<Wallet?>(null) }

        val selectToken: (Token) -> Unit = { token ->
            when (direction) {
                SwapCoinDirection.From -> viewModel.onSelectTokenIn(token)
                SwapCoinDirection.To -> viewModel.onSelectTokenOut(token)
            }
            navigation.navigateUpSafely()
        }

        SwapSelectCoinScreen(
            navigation = navigation,
            token = otherToken,
            title = stringResource(titleResId)
        ) { token ->
            // Only the spent side is gated: an offline output token cannot move funds.
            val offlineWallet = if (direction == SwapCoinDirection.From) {
                walletManager.activeWallets
                    .firstOrNull { it.token == token }
                    ?.takeIf(offlineGate::isBlocked)
            } else {
                null
            }
            if (offlineWallet != null) blockedWallet = offlineWallet else selectToken(token)
        }

        blockedWallet?.let { wallet ->
            OfflineBlockedBottomSheet(
                wallet = wallet,
                onWentOnline = {
                    blockedWallet = null
                    selectToken(wallet.token)
                },
                onDismiss = { blockedWallet = null },
            )
        }
    }
}

private class SwapSelectProviderPage :
    HSPage(desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = true)) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.swapViewModel()
        val quotes = viewModel.uiState.quotes
        if (quotes.isEmpty()) {
            LaunchedEffect(Unit) {
                navigation.navigateUpFrom(this@SwapSelectProviderPage)
            }
            return
        }
        val selectProviderViewModel = viewModel<SwapSelectProviderViewModel>(
            factory = SwapSelectProviderViewModel.Factory(
                quotes = quotes,
                direction = viewModel.uiState.direction,
                quoteUpdates = viewModel.quotesFlow,
            )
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
            currentQuote = viewModel.uiState.quote,
            mandatoryProviderIds = SwapProvidersRepository.MANDATORY_IDS,
            disabledProviderIds = disabledIds,
            sortType = selectProviderViewModel.uiState.sortType,
            onSortTypeChange = selectProviderViewModel::setSortType,
            onToggleProvider = swapProvidersRepository::setDisabled,
            swapRates = {
                hud.vibrate()
                selectProviderViewModel.swapRates()
            },
            onSelectQuote = viewModel::onSelectQuote
        )
    }
}

internal class SwapRouteInfoPage : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.swapViewModel()
        val uiState = viewModel.uiState
        val routeState = viewModel.multiSwapRouteInfoUiState(uiState) ?: run {
            LaunchedEffect(Unit) { navigation.navigateUpFrom(this@SwapRouteInfoPage) }
            return
        }
        LifecycleResumeEffect(uiState.timeout) {
            viewModel.refreshExpiredMultiSwapRoute()
            onPauseOrDispose { }
        }
        MultiSwapExchangeScreen(
            uiState = routeState,
            timeRemainingProgress = { viewModel.timeRemainingProgress },
            onSwap = {
                if (viewModel.canContinueMultiSwapRoute()) navigation.slideFromRight(SwapConfirmPage())
            },
            onRefresh = viewModel::refreshMultiSwapRoute,
            onContinueLater = navigation::navigateUp,
            onDeleteAndClose = navigation::navigateUp,
            onBack = navigation::navigateUp,
            onClickProvider = { navigation.slideFromBottom(SwapSelectLeg2ProviderPage()) },
        )
    }
}

private class SwapSelectLeg2ProviderPage :
    HSPage(desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = true)) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.swapViewModel()
        val uiState = viewModel.uiState
        val route = uiState.multiSwapRoute
        if (route == null || !viewModel.canContinueMultiSwapRoute() || route.leg2Quotes.isEmpty()) {
            LaunchedEffect(Unit) { navigation.navigateUpFrom(this@SwapSelectLeg2ProviderPage) }
            return
        }
        val selectProviderViewModel = viewModel<SwapSelectProviderViewModel>(
            factory = SwapSelectProviderViewModel.Factory(route.leg2Quotes, SwapAmountDirection.In),
        )
        val swapProvidersRepository = remember { getKoinInstance<SwapProvidersRepository>() }
        val disabledIds by swapProvidersRepository.disabledIds.collectAsStateWithLifecycle()
        SwapSelectProviderScreen(
            onClickClose = navigation::navigateUpSafely,
            onClickSettings = { navigation.slideFromRight(SwapProvidersSettingsPage()) },
            quotes = selectProviderViewModel.uiState.quoteViewItems,
            currentQuote = route.selectedLeg2Quote,
            mandatoryProviderIds = SwapProvidersRepository.MANDATORY_IDS,
            disabledProviderIds = disabledIds,
            sortType = selectProviderViewModel.uiState.sortType,
            onSortTypeChange = selectProviderViewModel::setSortType,
            onToggleProvider = swapProvidersRepository::setDisabled,
            swapRates = selectProviderViewModel::swapRates,
            onSelectQuote = {
                if (viewModel.onSelectLeg2Quote(it)) navigation.navigateUpSafely()
            },
        )
    }
}

internal class SwapConfirmPage : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.swapViewModel()
        val multiSwapLegInfo = remember { buildMultiSwapLeg1Info(viewModel) }
        val quote = remember { viewModel.getCurrentQuote() } ?: run {
            LaunchedEffect(Unit) { navigation.navigateUpFrom(this@SwapConfirmPage) }
            return
        }
        val settings = remember { viewModel.getSettings() }
        val hud = rememberHudMessenger()
        SwapConfirmScreen(
            navigation = SwapConfirmNavigation(navigation, SwapPage::class),
            quoteParams = SwapConfirmQuoteParams(
                quote = quote,
                settings = settings,
                direction = viewModel.uiState.direction,
                requestedAmountOut = viewModel.uiState.requestedAmountOut,
                multiSwapLegInfo = multiSwapLegInfo,
                acceptedPremiumLoss = viewModel.acceptedPremiumLoss,
            ),
            balanceParams = SwapConfirmBalanceParams(
                provider = viewModel.uiState.quote?.provider,
                displayBalance = viewModel.uiState.displayBalance,
                balanceHidden = viewModel.uiState.balanceHidden,
                feeToken = viewModel.uiState.feeToken,
                feeCoinBalance = viewModel.uiState.feeCoinBalance,
                otherBalanceHidden = viewModel.isOtherPremiumBalanceHidden(quote.tokenIn),
            ),
            onToggleHideBalance = {
                hud.vibrate()
                viewModel.toggleHideBalance()
            },
            onReapprove = {
                if (navigation.navigateUpSafely()) viewModel.reQuote()
            },
            onOpenSettings = {
                navigation.slideFromRight(SwapTransactionSettingsPage(SwapConfirmPage::class))
            },
            onSendFree = { coin, free ->
                applySwapConfirmFreeAmount(viewModel, navigation, coin, free)
            },
            onChangeAmount = {
                returnSwapConfirmToForm(navigation)
            },
        )
    }
}

internal fun returnSwapConfirmToForm(navigation: HSNavigation) {
    navigation.removeLastUntil(SwapPage::class, inclusive = false)
}

internal fun applySwapConfirmFreeAmount(
    viewModel: SwapViewModel,
    navigation: HSNavigation,
    coin: PremiumCoin,
    free: BigDecimal,
) {
    viewModel.onEnterFreeAmount(coin, free)
    returnSwapConfirmToForm(navigation)
}

private class SwapSettingsPage : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        SwapSettingsScreen(
            navigation = navigation,
            swapViewModel = navigation.swapViewModel()
        )
    }
}

/** Transaction settings of the SwapConfirmViewModel owned by [confirmPage]. */
internal class SwapTransactionSettingsPage(private val confirmPage: KClass<out HSPage>) : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        SwapTransactionSettingsScreen(navigation = navigation, confirmPage = confirmPage)
    }
}

/** Listed in r8-critical-classes.txt; navigation no longer resolves it by name. */
@Keep
private enum class SwapCoinDirection { From, To }

private enum class SwapInputFocus { None, AmountIn, FiatAmountIn, AmountOut, FiatAmountOut }

@Composable
fun SwapScreen(navigation: HSNavigation, tokenIn: Token?, tokenOut: Token?) {
    val viewModel = viewModel<SwapViewModel>(
        factory = SwapViewModel.Factory(tokenIn, tokenOut)
    )
    SwapMainScreen(
        navigation = navigation,
        viewModel = viewModel
    )
}

internal fun buildNextPage(uiState: SwapUiState): HSPage =
    if (uiState.multiSwapRoute != null) SwapRouteInfoPage() else SwapConfirmPage()

private fun SwapUiState.otherToken(direction: SwapCoinDirection): Token? = when (direction) {
    SwapCoinDirection.From -> tokenOut
    SwapCoinDirection.To -> tokenIn
}

private fun SwapCoinDirection.titleResId(): StringResource = when (this) {
    SwapCoinDirection.From -> Res.string.Swap_YouPay
    SwapCoinDirection.To -> Res.string.Swap_YouGet
}

private fun buildMultiSwapLeg1Info(viewModel: SwapViewModel): MultiSwapLegInfo? {
    val route = viewModel.uiState.multiSwapRoute ?: return null
    val uiState = viewModel.uiState
    val tokenIn = uiState.tokenIn ?: return null
    val tokenOut = uiState.tokenOut ?: return null
    val amountIn = uiState.amountIn ?: return null
    val leg2Provider = route.selectedLeg2Quote.provider
    return MultiSwapLegInfo.Leg1(
        coinUidIn = tokenIn.coin.uid,
        blockchainTypeIn = tokenIn.blockchainType.uid,
        tokenQueryIdIn = tokenIn.swapSideTokenQueryId,
        amountIn = amountIn,
        coinUidIntermediate = route.intermediateCoin.coin.uid,
        blockchainTypeIntermediate = route.intermediateCoin.blockchainType.uid,
        tokenQueryIdIntermediate = route.intermediateCoin.swapSideTokenQueryId,
        coinUidOut = tokenOut.coin.uid,
        blockchainTypeOut = tokenOut.blockchainType.uid,
        tokenQueryIdOut = tokenOut.swapSideTokenQueryId,
        leg1ProviderId = route.selectedLeg1Quote.provider.id,
        leg2ProviderId = leg2Provider.id,
        leg2IsOffChain = leg2Provider.isOffChain,
        expectedAmountOut = route.selectedLeg2Quote.amountOut,
    )
}

@Composable
private fun SwapMainScreen(
    navigation: HSNavigation,
    viewModel: SwapViewModel
) {
    val uiState = viewModel.uiState
    val hud = rememberHudMessenger()
    val manageWalletsFactory = remember { ManageWalletsModule.Factory() }
    val restoreSettingsViewModel =
        viewModel<RestoreSettingsViewModel>(factory = manageWalletsFactory)
    val manageWalletsViewModel = viewModel<ManageWalletsViewModel>(factory = manageWalletsFactory)
    MoneroRestoreHeightRequests(manageWalletsViewModel, navigation)

    navigation.openRestoreSettingsDialog(
        token = restoreSettingsViewModel.openTokenConfigure,
        restoreSettingsViewModel = restoreSettingsViewModel
    )

    LaunchedEffect(manageWalletsViewModel.errorMsg) {
        manageWalletsViewModel.errorMsg?.let {
            hud.showError(it)
        }
    }

    val openSettings = remember(navigation) {
        { navigation.slideFromRight(SwapSettingsPage()) }
    }
    val actionLauncher = navigation.rememberResultLauncher<Any, ISwapProviderAction> { result, action ->
        if (action.isCompleted(result)) viewModel.onActionCompleted()
    }
    val premiumLossCheck = navigation.rememberPremiumLossCheck(onSendFree = viewModel::onEnterFreeAmount)
    val controller = remember(viewModel, navigation, manageWalletsViewModel, hud, actionLauncher, premiumLossCheck) {
        SwapScreenController(
            input = SwapInputController(
                enterAmount = viewModel::onEnterAmount,
                enterAmountOut = viewModel::onEnterAmountOut,
                enterFiatAmount = viewModel::onEnterFiatAmount,
                enterFiatAmountOut = viewModel::onEnterFiatAmountOut,
                enterAmountPercentage = viewModel::onEnterAmountPercentage,
            ),
            navigation = SwapNavigationController(
                close = navigation::navigateUpSafely,
                selectCoinFrom = { navigation.slideFromBottom(SwapSelectCoinPage(SwapCoinDirection.From)) },
                selectCoinTo = { navigation.slideFromBottom(SwapSelectCoinPage(SwapCoinDirection.To)) },
                openProvider = { navigation.slideFromBottom(SwapSelectProviderPage()) },
                openSettings = openSettings,
            ),
            operations = SwapOperationsController(
                timeRemainingProgress = { viewModel.timeRemainingProgress },
                switchPairs = viewModel::onSwitchPairs,
                selectTokenOut = viewModel::onSelectTokenOut,
                refreshQuote = viewModel::reQuote,
                retryRefundAddress = viewModel::onRetryRefundAddress,
                proceed = {
                    val draft = viewModel.premiumDraft()
                    premiumLossCheck.run(
                        lossSheet = { viewModel.premiumLossSheet(draft) },
                        balanceHidden = viewModel.uiState.balanceHidden,
                        proceed = {
                            if (viewModel.isCurrent(draft)) {
                                viewModel.onPremiumChecked()
                                navigation.slideFromRight(buildNextPage(viewModel.uiState))
                            }
                        },
                        otherBalanceHidden = viewModel.isOtherPremiumBalanceHidden(),
                    )
                },
                premiumChecking = { premiumLossCheck.checking },
                toggleBalance = {
                    hud.vibrate()
                    viewModel.toggleHideBalance()
                },
                executeAction = { action ->
                    viewModel.onActionStarted()
                    when (action) {
                        is ActionCreate -> {
                            action.tokensToAdd.forEach(manageWalletsViewModel::enable)
                            if (manageWalletsViewModel.showScanToAddButton) {
                                manageWalletsViewModel.requestScanToAddTokens(false)
                            }
                            viewModel.createMissingTokens(action.tokensToAdd)
                        }
                        else -> action.execute(actionLauncher)
                    }
                },
            ),
        )
    }

    SwapScreenInner(
        uiState = uiState,
        controller = controller,
        navigation = navigation,
    )
}

private class SwapScreenController(
    private val input: SwapInputController,
    private val navigation: SwapNavigationController,
    private val operations: SwapOperationsController,
) {
    val timeRemainingProgress: Float?
        get() = operations.timeRemainingProgress()

    fun close() = navigation.close()
    fun selectCoinFrom() = navigation.selectCoinFrom()
    fun selectCoinTo() = navigation.selectCoinTo()
    fun switchPairs() = operations.switchPairs()
    fun enterAmount(amount: BigDecimal?) = input.enterAmount(amount)
    fun enterAmountOut(amount: BigDecimal?) = input.enterAmountOut(amount)
    fun enterFiatAmount(amount: BigDecimal?) = input.enterFiatAmount(amount)
    fun enterFiatAmountOut(amount: BigDecimal?) = input.enterFiatAmountOut(amount)
    fun enterAmountPercentage(percentage: Int) = input.enterAmountPercentage(percentage)
    fun openProvider() = navigation.openProvider()
    fun openSettings() = navigation.openSettings()
    val selectTokenOut: (Token) -> Unit
        get() = operations.selectTokenOut
    val refreshQuote: () -> Unit
        get() = operations.refreshQuote
    val retryRefundAddress: () -> Unit
        get() = operations.retryRefundAddress
    fun proceed() = operations.proceed()
    val premiumChecking: Boolean
        get() = operations.premiumChecking()
    fun toggleBalance() = operations.toggleBalance()

    fun executeAction(action: ISwapProviderAction) = operations.executeAction(action)
}

private data class SwapInputController(
    val enterAmount: (BigDecimal?) -> Unit,
    val enterAmountOut: (BigDecimal?) -> Unit,
    val enterFiatAmount: (BigDecimal?) -> Unit,
    val enterFiatAmountOut: (BigDecimal?) -> Unit,
    val enterAmountPercentage: (Int) -> Unit,
)

private data class SwapNavigationController(
    val close: () -> Unit,
    val selectCoinFrom: () -> Unit,
    val selectCoinTo: () -> Unit,
    val openProvider: () -> Unit,
    val openSettings: () -> Unit,
)

private data class SwapOperationsController(
    val timeRemainingProgress: () -> Float?,
    val switchPairs: () -> Unit,
    val selectTokenOut: (Token) -> Unit,
    val refreshQuote: () -> Unit,
    val retryRefundAddress: () -> Unit,
    val proceed: () -> Unit,
    val premiumChecking: () -> Boolean,
    val toggleBalance: () -> Unit,
    val executeAction: (ISwapProviderAction) -> Unit,
)

@Composable
private fun SwapScreenInner(
    uiState: SwapUiState,
    controller: SwapScreenController,
    navigation: HSNavigation,
) {
    LifecycleResumeEffect(uiState.timeout) {
        if (uiState.timeout) {
            controller.refreshQuote()
        }

        onPauseOrDispose { }
    }

    Scaffold(
        topBar = { SwapAppBar(uiState, controller) },
        containerColor = ComposeAppTheme.colors.backgroundBase,
    ) { contentPadding ->
        val keyboardState by observeKeyboardState()
        var inputFocus by remember { mutableStateOf(SwapInputFocus.None) }
        Box(modifier = Modifier.fillMaxSize()) {
            SwapScreenContent(
                uiState = uiState,
                controller = controller,
                navigation = navigation,
                modifier = Modifier.padding(contentPadding),
                onFocusChange = { focus, state ->
                    inputFocus = if (state.isFocused) focus else SwapInputFocus.None
                },
            )
            SwapSuggestions(
                uiState = uiState,
                controller = controller,
                inputFocus = inputFocus,
                keyboardOpen = keyboardState == Keyboard.Opened,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun SwapAppBar(uiState: SwapUiState, controller: SwapScreenController) {
    AppBar(
        title = stringResource(Res.string.Swap),
        navigationIcon = { HsBackButton(onClick = controller::close) },
        menuItems = buildList {
            controller.timeRemainingProgress?.let { add(MenuItemTimeoutIndicator(it)) }
            if (uiState.quote?.swapQuote?.settings?.isNotEmpty() == true) {
                add(
                    MenuItem(
                        title = TranslatableString.ResString(Res.string.SwapSettings_Title),
                        icon = Res.drawable.ic_manage_2_24,
                        onClick = controller::openSettings,
                    )
                )
            }
        },
    )
}

@Composable
private fun SwapScreenContent(
    uiState: SwapUiState,
    controller: SwapScreenController,
    navigation: HSNavigation,
    modifier: Modifier = Modifier,
    onFocusChange: (SwapInputFocus, FocusState) -> Unit = { _, _ -> },
) {
    Column(
        modifier = modifier
            .imePadding()
            .verticalScroll(rememberScrollState())
    ) {
        VSpacer(height = 12.dp)
        SwapInput(uiState, controller, onFocusChange)
        VSpacer(height = 12.dp)
        SwapStepButton(uiState, controller)
        VSpacer(height = 12.dp)
        SwapFeeInfo(uiState, controller)
        VSpacer(height = 12.dp)
        SwapQuoteInfo(uiState, controller, navigation)
        SwapWarnings(uiState, controller.retryRefundAddress)
        VSpacer(height = 32.dp)
    }
}

@Composable
private fun SwapStepButton(
    uiState: SwapUiState,
    controller: SwapScreenController,
) {
    when (val currentStep = uiState.currentStep) {
        is SwapStep.InputRequired -> DisabledSwapButton(inputRequiredTitle(currentStep.inputType))
        is SwapStep.Quoting -> QuotingButton(currentStep.searchingOtherOptions)
        is SwapStep.Error -> SwapErrorStep(uiState, currentStep.error, controller)
        is SwapStep.ActionRequired -> {
            val action = currentStep.action
            ButtonPrimaryDefault(
                modifier = swapButtonModifier(),
                title = if (action.inProgress) action.getTitleInProgress() else action.getTitle(),
                enabled = !action.inProgress,
                onClick = { controller.executeAction(action) },
            )
        }
        SwapStep.Proceed -> ButtonPrimaryYellow(
            modifier = swapButtonModifier(),
            title = stringResource(Res.string.Swap_Proceed),
            enabled = uiState.canProceed && !controller.premiumChecking,
            loadingIndicator = controller.premiumChecking,
            onClick = controller::proceed,
        )
    }
}

@Composable
private fun SwapErrorStep(uiState: SwapUiState, error: Throwable, controller: SwapScreenController) {
    val hint = uiState.addressHint
    val tokenIn = uiState.tokenIn
    val tokenOut = uiState.tokenOut
    if (hint != null && tokenIn != null && tokenOut != null) {
        SwapAddressHintSection(hint, tokenIn, tokenOut, uiState.direction, onSelect = controller.selectTokenOut)
    } else {
        DisabledSwapButton(swapErrorText(error))
    }
}

@Composable
private fun QuotingButton(searchingOtherOptions: Boolean) = DisabledSwapButton(
    title = stringResource(
        if (searchingOtherOptions) Res.string.swap_checking_other_options else Res.string.Swap_Quoting
    ),
    loading = true,
)

@Preview
@Composable
private fun QuotingButtonPreview() {
    ComposeAppTheme {
        Column {
            QuotingButton(searchingOtherOptions = false)
            VSpacer(height = 12.dp)
            QuotingButton(searchingOtherOptions = true)
        }
    }
}

@Composable
private fun DisabledSwapButton(title: String, loading: Boolean = false) {
    ButtonPrimaryYellow(
        modifier = swapButtonModifier(),
        title = title,
        enabled = false,
        loadingIndicator = loading,
        onClick = {},
    )
}

private fun swapButtonModifier(): Modifier =
    Modifier.padding(horizontal = 16.dp).fillMaxWidth()

@Composable
private fun inputRequiredTitle(inputType: InputType): String = stringResource(
    when (inputType) {
        InputType.TokenIn -> Res.string.Swap_SelectTokenIn
        InputType.TokenOut -> Res.string.Swap_SelectTokenOut
        InputType.Amount -> Res.string.Swap_EnterAmount
    }
)

@Composable
private fun swapErrorText(error: Throwable): String = when (error) {
    SwapError.InsufficientBalanceFrom -> stringResource(Res.string.Swap_ErrorInsufficientBalance)
    is NoSupportedSwapProvider -> stringResource(Res.string.Swap_ErrorNoProviders)
    is NoEnabledSwapProvider -> stringResource(Res.string.swap_no_enabled_providers)
    is NoExactOutSwapProvider -> stringResource(Res.string.Swap_ErrorNoQuote)
    is SwapRouteNotFound -> stringResource(Res.string.Swap_ErrorNoQuote)
    is SwapDepositTooSmall -> stringResource(Res.string.swap_out_of_min_amount, error.minValue.toPlainString())
    is SwapAmountOutOfRange -> stringResource(Res.string.swap_no_providers_for_this_amount)
    is PriceImpactTooHigh -> stringResource(Res.string.Swap_ErrorHighPriceImpact)
    is UnknownHostException -> stringResource(Res.string.Hud_Text_NoInternet)
    is WalletSyncing -> stringResource(Res.string.Swap_ErrorWalletSyncing)
    is WalletNotSynced -> stringResource(Res.string.Swap_ErrorWalletNotSynced)
    else -> error.userMessage
}

@Composable
private fun SwapFeeInfo(uiState: SwapUiState, controller: SwapScreenController) {
    val feeToken = uiState.feeToken
    val networkFee = uiState.networkFee
    TronResourcesSection(uiState.tronResources, uiState.balanceHidden)
    val awaiting = uiState.moneroAwaiting
    val tokenIn = uiState.tokenIn
    val awaitingAmounts = remember(awaiting, tokenIn) {
        if (awaiting == null || tokenIn == null) return@remember null
        awaiting.formatAmounts(getKoinInstance(), tokenIn.coin.code, tokenIn.decimals)
    }
    MoneroAwaitingBalance(awaiting, awaitingAmounts, uiState.balanceHidden) { awaitingRow ->
        FeeInfoSection(
            tokenIn = uiState.tokenIn,
            displayBalance = uiState.displayBalance,
            balanceHidden = uiState.balanceHidden,
            feeToken = feeToken,
            feeCoinBalance = uiState.feeCoinBalance,
            feePrimary = if (feeToken != null && networkFee != null) {
                CoinValue(feeToken, networkFee).getFormattedFull()
            } else {
                "---"
            },
            feeSecondary = uiState.networkFeeFiatAmount?.let {
                getKoinInstance<IAppNumberFormatter>().formatFiatFull(it, uiState.currency.symbol)
            }.orEmpty(),
            insufficientFeeBalance = uiState.insufficientFeeBalance,
            onBalanceClicked = controller::toggleBalance,
            feeTitle = stringResource(Res.string.estimated_fee),
            feeLoading = uiState.networkFeeLoading,
            warningText = feeBalanceMayBeShortText(feeToken, uiState.feeBalanceRequired, uiState.balanceHidden),
            awaitingBalance = awaitingRow,
        )
    }
}

@Composable
private fun SwapQuoteInfo(
    uiState: SwapUiState,
    controller: SwapScreenController,
    navigation: HSNavigation,
) {
    val quote = uiState.quote ?: return
    CardsSwapInfo {
        ProviderField(quote.provider, quote.estimationTime, controller::openProvider)
        val finalTokenOut = uiState.tokenOut ?: quote.tokenOut
        val finalAmountOut = uiState.multiSwapRoute?.selectedLeg2Quote?.amountOut ?: quote.amountOut
        PriceField(quote.tokenIn, finalTokenOut, quote.amountIn, finalAmountOut)
        PriceImpactField(uiState.priceImpact, uiState.priceImpactLevel)
        quote.fields.forEach { it.GetContent(navigation, true) }
    }
}

@Composable
private fun SwapWarnings(uiState: SwapUiState, onRetryRefundAddress: () -> Unit) {
    Column {
        uiState.premiumHint?.let { PremiumAmountHint(it, uiState.balanceHidden) }
        uiState.refundNotice?.let { notice ->
            var sheetOpened by remember { mutableStateOf(false) }
            VSpacer(height = 12.dp)
            ZcashRefundPlate(
                address = notice.address,
                onInfoClick = { sheetOpened = true },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            if (sheetOpened) {
                ZcashRefundAddressSheet(notice = notice, onDismiss = { sheetOpened = false })
            }
        }
        if (uiState.refundAddressError) {
            VSpacer(height = 12.dp)
            RefundAddressErrorRow(onRetryRefundAddress)
        }
        if (uiState.tronAccountControlledByOthers) {
            VSpacer(height = 12.dp)
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = stringResource(Res.string.tron_controlled_by_others_warning),
                icon = Res.drawable.ic_attention_20,
            )
        }
        if (uiState.quoteCautions.isNotEmpty()) {
            Cautions(uiState.quoteCautions.map { it.toCautionViewItem() })
        }
        if (uiState.direction == SwapAmountDirection.Out &&
            uiState.amountOutAccuracy == SwapAmountAccuracy.Estimated
        ) {
            VSpacer(height = 12.dp)
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = stringResource(Res.string.swap_estimated_amount_warning),
                icon = Res.drawable.ic_attention_20,
            )
        }
        SwapStepWarning(uiState)
    }
}

@Composable
private fun RefundAddressErrorRow(onRetry: () -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        TextImportantError(
            text = stringResource(Res.string.zec_refund_address_error),
            icon = Res.drawable.ic_attention_20,
        )
        VSpacer(height = 12.dp)
        ButtonSecondaryDefault(title = stringResource(Res.string.Button_Retry), onClick = onRetry)
    }
}

@Preview
@Composable
private fun RefundAddressErrorRowPreview() {
    ComposeAppTheme {
        RefundAddressErrorRow(onRetry = {})
    }
}

@Composable
private fun SwapStepWarning(uiState: SwapUiState) {
    val action = (uiState.currentStep as? SwapStep.ActionRequired)?.action
    if (uiState.error is PriceImpactTooHigh) {
        VSpacer(height = 12.dp)
        TextImportantError(
            modifier = Modifier.padding(horizontal = 16.dp),
            icon = Res.drawable.ic_attention_20,
            title = stringResource(Res.string.Swap_PriceImpact),
            text = stringResource(Res.string.Swap_PriceImpactTooHigh, uiState.error.providerTitle.orEmpty()),
        )
    } else {
        action?.getDescription()?.let {
            VSpacer(height = 12.dp)
            TextImportantWarning(modifier = Modifier.padding(horizontal = 16.dp), text = it)
        }
    }
}

@Composable
private fun SwapSuggestions(
    uiState: SwapUiState,
    controller: SwapScreenController,
    inputFocus: SwapInputFocus,
    keyboardOpen: Boolean,
    modifier: Modifier = Modifier,
) {
    if (inputFocus == SwapInputFocus.None || !keyboardOpen) return
    val focusManager = LocalFocusManager.current
    SwapSuggestionsBar(
        percentagesEnabled = inputFocus == SwapInputFocus.AmountIn,
        hasBalance = uiState.availableBalance?.signum() == 1,
        deleteEnabled = inputFocus.hasValue(uiState),
        onSelect = {
            focusManager.clearFocus()
            controller.enterAmountPercentage(it)
        },
        onDelete = { inputFocus.clear(controller) },
        modifier = modifier,
    )
}

@Composable
internal fun SwapSuggestionsBar(
    percentagesEnabled: Boolean,
    hasBalance: Boolean,
    deleteEnabled: Boolean,
    onSelect: (Int) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SuggestionsBar(
        modifier = modifier.imePadding().keepTextFieldFocus(),
        onDelete = onDelete,
        onSelect = onSelect,
        percents = if (percentagesEnabled) listOf(25, 50, 75, 100) else emptyList(),
        selectEnabled = hasBalance && percentagesEnabled,
        deleteEnabled = deleteEnabled,
    )
}

@Preview
@Composable
private fun SwapSuggestionsBarPreview() {
    ComposeAppTheme {
        Column {
            SwapSuggestionsBar(
                percentagesEnabled = true,
                hasBalance = true,
                deleteEnabled = true,
                onSelect = {},
                onDelete = {},
            )
            SwapSuggestionsBar(
                percentagesEnabled = false,
                hasBalance = true,
                deleteEnabled = true,
                onSelect = {},
                onDelete = {},
            )
        }
    }
}

private fun SwapInputFocus.clear(controller: SwapScreenController) {
    when (this) {
        SwapInputFocus.None -> Unit
        SwapInputFocus.AmountIn -> controller.enterAmount(null)
        SwapInputFocus.FiatAmountIn -> controller.enterFiatAmount(null)
        SwapInputFocus.AmountOut -> controller.enterAmountOut(null)
        SwapInputFocus.FiatAmountOut -> controller.enterFiatAmountOut(null)
    }
}

private fun SwapInputFocus.hasValue(uiState: SwapUiState): Boolean = when (this) {
    SwapInputFocus.None -> false
    SwapInputFocus.AmountIn -> uiState.amountIn != null
    SwapInputFocus.FiatAmountIn -> uiState.fiatAmountIn != null
    SwapInputFocus.AmountOut -> uiState.displayAmountOut != null
    SwapInputFocus.FiatAmountOut -> uiState.fiatAmountOut != null
}

@Composable
fun PriceImpactField(
    priceImpact: BigDecimal?,
    priceImpactLevel: PriceImpactLevel?,
    borderTop: Boolean = true
) {
    if (priceImpact == null || priceImpactLevel == null) return

    val infoTitle = stringResource(Res.string.SwapInfo_PriceImpactTitle)
    val infoText = stringResource(Res.string.SwapInfo_PriceImpactDescription)
    var showInfoDialog by remember { mutableStateOf(false) }

    QuoteInfoRow(
        borderTop = borderTop,
        title = {
            subhead2_grey(text = stringResource(Res.string.Swap_PriceImpact))

            Image(
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .clickable(
                        onClick = { showInfoDialog = true },
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ),
                painter = painterResource(Res.drawable.ic_info_20),
                contentDescription = ""
            )
        },
        value = {
            Text(
                text = stringResource(
                    Res.string.Swap_Percent,
                    priceImpact.toPlainString()
                ),
                style = ComposeAppTheme.typography.subhead2,
                color = getPriceImpactColor(priceImpactLevel),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    )

    if (showInfoDialog) {
        InfoBottomSheet(
            title = infoTitle,
            text = infoText,
            onDismiss = { showInfoDialog = false }
        )
    }
}

@Composable
private fun ProviderField(
    swapProvider: IMultiSwapProvider,
    estimationTime: Long?,
    onClickProvider: () -> Unit,
) {
    HSRow(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClickProvider,
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        borderBottom = true,
    ) {
        HsImage(
            url = swapProvider.iconUrl,
            placeholder = swapProvider.icon,
            modifier = Modifier.size(32.dp),
        )
        HSpacer(width = 8.dp)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            subhead1_leah(text = swapProvider.title)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                estimationTime?.let { EstimationTimeBadge(seconds = it) }
                ProviderRiskBadge(riskType = swapProvider.riskType)
            }
        }
        HSpacer(width = 8.dp)
        Icon(
            painter = painterResource(Res.drawable.ic_arrow_right),
            contentDescription = null,
            tint = ComposeAppTheme.colors.iconSecondary
        )
    }
}

@Composable
fun PriceField(
    tokenIn: Token,
    tokenOut: Token,
    amountIn: BigDecimal,
    amountOut: BigDecimal,
    borderTop: Boolean = false,
) {
    if (amountIn <= BigDecimal.ZERO || amountOut <= BigDecimal.ZERO) return

    var showRegularPrice by remember { mutableStateOf(true) }
    val swapPriceUIHelper = SwapPriceUIHelper(tokenIn, tokenOut, amountIn, amountOut)

    QuoteInfoRow(
        borderTop = borderTop,
        title = {
            subhead2_grey(text = stringResource(Res.string.Swap_Price))
        },
        value = {
            Row(
                modifier = Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            showRegularPrice = !showRegularPrice
                        }
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                subhead2_leah(
                    text = if (showRegularPrice) {
                        swapPriceUIHelper.priceStr
                    } else {
                        swapPriceUIHelper.priceInvStr
                    }
                )
                HSpacer(width = 8.dp)
                Icon(
                    painter = painterResource(Res.drawable.ic_arrow_swap3_20),
                    contentDescription = "invert price",
                    tint = ComposeAppTheme.colors.iconSecondary
                )
            }
        }
    )
}

@Composable
private fun SwapInput(
    uiState: SwapUiState,
    controller: SwapScreenController,
    onFocusChange: (SwapInputFocus, FocusState) -> Unit,
) {
    Box(
        modifier = Modifier.padding(horizontal = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(ComposeAppTheme.colors.surfacePrimary)
        ) {
            SwapCoinInputIn(
                uiState = uiState,
                controller = controller,
                onFocusChange = onFocusChange,
            )
            SwapCoinInputTo(
                state = SwapOutputInputState.from(uiState),
                onAmountChange = controller::enterAmountOut,
                onFiatAmountChange = controller::enterFiatAmountOut,
                onSelectCoin = controller::selectCoinTo,
                onFocusChange = onFocusChange,
            )
        }
        HorizontalDivider(
            modifier = Modifier.align(Alignment.Center),
            thickness = 1.dp,
            color = ComposeAppTheme.colors.borderDivider
        )
        SwapDirectionIndicator(
            modifier = Modifier.align(Alignment.Center),
            intermediateToken = uiState.multiSwapRoute?.intermediateCoin,
            onClick = controller::switchPairs
        )
    }
}

@Composable
private fun SwapCoinInputIn(
    uiState: SwapUiState,
    controller: SwapScreenController,
    onFocusChange: (SwapInputFocus, FocusState) -> Unit,
) {
    Row(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            AmountInput(
                value = uiState.amountIn,
                accessibilityLabel = stringResource(Res.string.Swap_YouPay),
                onValueChange = controller::enterAmount,
                onFocusChange = { onFocusChange(SwapInputFocus.AmountIn, it) },
            )
            VSpacer(height = 3.dp)
            FiatAmountInput(
                value = uiState.fiatAmountIn,
                currency = uiState.currency,
                onValueChange = controller::enterFiatAmount,
                enabled = uiState.fiatAmountInInputEnabled,
                onFocusChange = { onFocusChange(SwapInputFocus.FiatAmountIn, it) },
            )
        }
        HSpacer(width = 8.dp)
        CoinSelector(uiState.tokenIn, controller::selectCoinFrom)
    }
}

@Composable
private fun SwapCoinInputTo(
    state: SwapOutputInputState,
    onAmountChange: (BigDecimal?) -> Unit,
    onFiatAmountChange: (BigDecimal?) -> Unit,
    onSelectCoin: () -> Unit,
    onFocusChange: (SwapInputFocus, FocusState) -> Unit,
) {
    Row(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            AmountInput(
                value = state.amount,
                accessibilityLabel = stringResource(Res.string.Swap_YouGet),
                onValueChange = onAmountChange,
                onFocusChange = { onFocusChange(SwapInputFocus.AmountOut, it) },
            )
            VSpacer(height = 3.dp)
            Row {
                FiatAmountInput(
                    value = state.fiatAmount,
                    currency = state.currency,
                    onValueChange = onFiatAmountChange,
                    enabled = state.fiatAmountInputEnabled,
                    onFocusChange = { onFocusChange(SwapInputFocus.FiatAmountOut, it) },
                    modifier = Modifier.weight(1f, fill = false),
                    fillWidth = state.fiatPriceImpact == null,
                )
                state.fiatPriceImpact?.let { diff ->
                    HSpacer(width = 4.dp)
                    Text(
                        text = stringResource(
                            Res.string.Swap_FiatPriceImpact,
                            diff.toPlainString()
                        ),
                        style = ComposeAppTheme.typography.body,
                        color = getPriceImpactColor(state.fiatPriceImpactLevel),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        HSpacer(width = 8.dp)
        CoinSelector(state.token, onSelectCoin)
    }
}

private data class SwapOutputInputState(
    val amount: BigDecimal?,
    val fiatAmount: BigDecimal?,
    val fiatPriceImpact: BigDecimal?,
    val currency: Currency,
    val token: Token?,
    val fiatAmountInputEnabled: Boolean,
    val fiatPriceImpactLevel: PriceImpactLevel?,
) {
    companion object {
        fun from(uiState: SwapUiState) = SwapOutputInputState(
            amount = uiState.displayAmountOut,
            fiatAmount = uiState.fiatAmountOut,
            fiatPriceImpact = uiState.fiatPriceImpact,
            currency = uiState.currency,
            token = uiState.tokenOut,
            fiatAmountInputEnabled = uiState.fiatAmountOutInputEnabled,
            fiatPriceImpactLevel = uiState.fiatPriceImpactLevel,
        )
    }
}

@Composable
fun SwapOutputInputPreview(
    amount: BigDecimal,
    fiatAmount: BigDecimal?,
    fiatPriceImpact: BigDecimal?,
) {
    ComposeAppTheme {
        SwapCoinInputTo(
            state = SwapOutputInputState(
                amount = amount,
                fiatAmount = fiatAmount,
                fiatPriceImpact = fiatPriceImpact,
                currency = Currency("usd", "$", 6),
                token = null,
                fiatAmountInputEnabled = true,
                fiatPriceImpactLevel = PriceImpactLevel.Normal,
            ),
            onAmountChange = {},
            onFiatAmountChange = {},
            onSelectCoin = {},
            onFocusChange = { _, _ -> },
        )
    }
}

@Composable
private fun CoinSelector(
    token: Token?,
    onClickCoin: () -> Unit,
) {
    Selector(
        icon = {
            CoinImage(
                token = token,
                modifier = Modifier.size(32.dp)
            )
        },
        text = {
            if (token != null) {
                Column {
                    subhead1_leah(text = token.coin.code)
                    VSpacer(height = 1.dp)
                    micro_grey(
                        text = token.badge ?: stringResource(Res.string.CoinPlatforms_Native)
                    )
                }
            } else {
                subhead1_brand(text = stringResource(Res.string.Swap_TokenSelectorTitle))
            }
        },
        onClickSelect = onClickCoin
    )
}

@Composable
private fun FiatAmountInput(
    value: BigDecimal?,
    currency: Currency,
    onValueChange: (BigDecimal?) -> Unit,
    enabled: Boolean,
    onFocusChange: (FocusState) -> Unit,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = true,
) {
    var text by remember(value) {
        mutableStateOf(value?.toPlainString() ?: "")
    }
    val textStyle = ColoredTextStyle(
        color = ComposeAppTheme.colors.textSecondary,
        textStyle = ComposeAppTheme.typography.body
    )
    val inputModifier = if (fillWidth) {
        Modifier.fillMaxWidth()
    } else {
        val textWidth = with(LocalDensity.current) {
            rememberTextMeasurer()
                .measure(text.ifEmpty { "0" }, textStyle, maxLines = 1)
                .size.width
                .toDp()
        }
        Modifier.width(textWidth)
    }
    Row(modifier = modifier) {
        body_grey(text = currency.symbol)
        BasicTextField(
            modifier = inputModifier.onFocusChanged(onFocusChange),
            value = text,
            onValueChange = onTextChange@{ updatedText ->
                val amount = if (updatedText.isBlank()) {
                    null
                } else {
                    parseAmount(updatedText) ?: return@onTextChange
                }
                text = updatedText
                onValueChange(amount)
            },
            enabled = enabled,
            textStyle = textStyle,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal
            ),
            cursorBrush = SolidColor(ComposeAppTheme.colors.brandDefault),
            decorationBox = { innerTextField ->
                if (text.isEmpty()) {
                    body_grey(text = "0")
                }
                innerTextField()
            },
        )
    }
}

@Composable
private fun Selector(
    icon: @Composable() (RowScope.() -> Unit),
    text: @Composable() (RowScope.() -> Unit),
    onClickSelect: () -> Unit,
) {
    Row(
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClickSelect,
        ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon.invoke(this)
        HSpacer(width = 8.dp)
        text.invoke(this)
        HSpacer(width = 8.dp)
        Icon(
            painter = painterResource(Res.drawable.ic_arrow_big_down_20),
            contentDescription = "",
            tint = ComposeAppTheme.colors.iconSecondary
        )
    }
}

@Composable
private fun AmountInput(
    value: BigDecimal?,
    accessibilityLabel: String,
    onValueChange: (BigDecimal?) -> Unit,
    onFocusChange: (FocusState) -> Unit,
) {
    var amount by rememberSaveable { mutableStateOf(value) }
    var textFieldValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(text = amount?.toPlainString() ?: ""))
    }
    LaunchedEffect(value) {
        if (value?.stripTrailingZeros() != amount?.stripTrailingZeros()) {
            amount = value
            textFieldValue = TextFieldValue(text = amount?.toPlainString() ?: "")
        }
    }
    var setCursorToEndOnFocused by remember { mutableStateOf(false) }
    BasicTextField(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = accessibilityLabel }
            .onFocusChanged {
                onFocusChange(it)
                setCursorToEndOnFocused = it.isFocused
                if (!it.isFocused) {
                    textFieldValue = textFieldValue.copy(selection = TextRange.Zero)
                }
            },
        value = textFieldValue,
        onValueChange = { newValue ->
            val text = newValue.text
            val parsedAmount = parseAmount(text)
            val negative = parsedAmount?.let { it < BigDecimal.ZERO } == true
            amount = parsedAmount?.takeUnless { negative }

            if (negative) {
                textFieldValue = TextFieldValue()
            } else if (!setCursorToEndOnFocused) {
                textFieldValue = newValue
            } else {
                textFieldValue = newValue.copy(selection = TextRange(text.length))
                setCursorToEndOnFocused = false
            }

            onValueChange(amount)
        },
        textStyle = ColoredTextStyle(
            color = ComposeAppTheme.colors.textPrimary,
            textStyle = ComposeAppTheme.typography.headline1
        ),
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal
        ),
        cursorBrush = SolidColor(ComposeAppTheme.colors.brandDefault),
        decorationBox = { innerTextField ->
            if (textFieldValue.text.isEmpty()) {
                headline1_grey(text = "0")
            }
            innerTextField()
        },
    )
}

private fun parseAmount(value: String): BigDecimal? =
    value.takeUnless(String::isBlank)?.let { tryOrNull { it.toBigDecimalOrNullExt() } }

@Composable
fun getPriceImpactColor(priceImpactLevel: PriceImpactLevel?): Color {
    return when (priceImpactLevel) {
        PriceImpactLevel.Warning -> ComposeAppTheme.colors.statusError
        PriceImpactLevel.Good -> ComposeAppTheme.colors.statusSuccess
        else -> ComposeAppTheme.colors.textSecondary
    }
}

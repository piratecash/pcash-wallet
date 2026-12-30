package cash.p.terminal.modules.multiswap

import cash.p.terminal.modules.premium.AcceptedPremiumLoss
import cash.p.terminal.modules.premium.PremiumLossCheck
import cash.p.terminal.modules.premium.rememberPremiumLossCheck
import cash.p.terminal.premium.domain.rule.PremiumCoin
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import cash.p.terminal.core.MoneroSpendReadiness
import cash.p.terminal.core.requiresTrezorPreparation
import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.core.iconPlaceholder
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.modules.confirm.ConfirmTransactionScreen
import cash.p.terminal.modules.evmfee.Cautions
import cash.p.terminal.modules.fee.FeeInfoSection
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.ui.SwapProviderField
import cash.p.terminal.modules.multiswap.exchanges.MultiSwapExchangesPage
import cash.p.terminal.modules.multiswap.support.SwapProviderSupportRow
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.SendResultHud
import cash.p.terminal.modules.send.sentButtonTitle
import cash.p.terminal.modules.send.isInFlightOrSent
import cash.p.terminal.modules.send.hasInsufficientFeeTokenBalance
import cash.p.terminal.modules.send.fee.NetworkFeeWarningOverlay
import cash.p.terminal.modules.send.fee.NetworkFeeWarningData
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui.compose.components.CoinImage
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.CellUniversal
import cash.p.terminal.ui_compose.components.HFillSpacer
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.TransferAssetRow
import cash.p.terminal.ui_compose.components.HsSwitch
import cash.p.terminal.ui_compose.components.SectionUniversalLawrence
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.caption_grey
import cash.p.terminal.ui_compose.components.subhead1_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.alternativeImageUrl
import cash.p.terminal.wallet.badge
import cash.p.terminal.wallet.imageUrl
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.entities.CurrencyValue
import kotlinx.coroutines.delay
import java.math.BigDecimal
import kotlin.reflect.KClass
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import cash.p.terminal.resources.Hud_Text_Done
import cash.p.terminal.resources.Swap_Swapping
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Alert_Loading
import cash.p.terminal.resources.Button_Refresh
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.CoinPlatforms_Native
import cash.p.terminal.resources.Send_Confirmation_YouSend
import cash.p.terminal.resources.Swap
import cash.p.terminal.resources.SwapConfirm_FetchingFinalQuote
import cash.p.terminal.resources.SwapConfirm_QuoteExpired
import cash.p.terminal.resources.SwapConfirm_QuoteExpiresIn
import cash.p.terminal.resources.SwapConfirm_QuoteIsInvalid
import cash.p.terminal.resources.Swap_MinimumReceived
import cash.p.terminal.resources.Swap_ToAmountTitle
import cash.p.terminal.resources.Transaction_Unlimited
import cash.p.terminal.resources.ic_change_now
import cash.p.terminal.resources.ic_shield_24
import cash.p.terminal.resources.mev_protection
import cash.p.terminal.resources.monero_prepare_trezor_description
import cash.p.terminal.resources.monero_updating_with_trezor
import cash.p.terminal.resources.send_confirmation_sync_error_warning
import cash.p.terminal.resources.send_confirmation_syncing_warning
import cash.p.terminal.resources.swap_fixed_rate_confirm_notice
import cash.p.terminal.resources.swap_fixed_rate_expired_notice
import cash.p.terminal.resources.swap_order_created_tap_card_again
import cash.p.terminal.resources.swap_rate_type
import cash.p.terminal.resources.swap_rate_type_fixed
import cash.p.terminal.resources.swap_reapprove_action
import cash.p.terminal.resources.swap_review_title
import cash.p.terminal.ui_compose.components.rememberHudMessenger

data class SwapConfirmNavigation(
    val navigation: HSNavigation,
    val flowRoot: KClass<out HSPage>,
) {
    fun exitFlow() = navigation.removeLastUntil(flowRoot, inclusive = true)
}

data class SwapConfirmQuoteParams(
    val quote: SwapProviderQuote,
    val settings: Map<String, Any?>,
    val direction: SwapAmountDirection,
    val requestedAmountOut: BigDecimal?,
    val multiSwapLegInfo: MultiSwapLegInfo?,
    val acceptedPremiumLoss: AcceptedPremiumLoss? = null,
)

data class SwapConfirmBalanceParams(
    val provider: IMultiSwapProvider?,
    val displayBalance: BigDecimal?,
    val balanceHidden: Boolean,
    val feeToken: Token?,
    val feeCoinBalance: BigDecimal?,
    val otherBalanceHidden: Boolean? = null,
)

@Composable
fun SwapConfirmScreen(
    navigation: SwapConfirmNavigation,
    quoteParams: SwapConfirmQuoteParams,
    balanceParams: SwapConfirmBalanceParams,
    onToggleHideBalance: () -> Unit,
    onReapprove: () -> Unit,
    changeAmountSupported: Boolean = true,
    onOpenSettings: (() -> Unit)? = null,
    onSendFree: ((PremiumCoin, BigDecimal) -> Unit)? = null,
    onChangeAmount: (() -> Unit)? = null,
) {
    val viewModel = swapConfirmViewModel(navigation, quoteParams)
    val premiumLossCheck = navigation.navigation.rememberPremiumLossCheck(
        changeAmountSupported = changeAmountSupported,
        onSendFree = onSendFree,
        onChangeAmount = onChangeAmount,
    )
    val uiState = viewModel.uiState
    val hasFeeProblem = swapConfirmHasFeeProblem(viewModel, balanceParams, uiState)
    val actions = rememberSwapConfirmActions(
        viewModel, balanceParams, premiumLossCheck, onReapprove, onToggleHideBalance
    )
    val runtime = SwapConfirmRuntime(
        isSynced = viewModel.isSynced,
        hasAdapterError = viewModel.hasAdapterError,
        sendResult = viewModel.sendResult,
        inlineFeeWarningData = viewModel.inlineFeeWarningData,
        premiumChecking = premiumLossCheck.checking,
    )

    SwapResultEffects(viewModel, navigation, quoteParams.multiSwapLegInfo)

    SwapConfirmLayout(
        uiState = uiState,
        navigation = navigation,
        balanceParams = balanceParams,
        runtime = runtime,
        actions = actions,
        hasFeeProblem = hasFeeProblem,
        onOpenSettings = onOpenSettings,
    )

    NetworkFeeWarningOverlay(
        feeWarningData = viewModel.feeWarningData,
        onConfirm = viewModel::onFeeWarningConfirmed,
        onCancel = viewModel::onFeeWarningCancelled,
    )
}

@Composable
private fun SwapConfirmLayout(
    uiState: SwapConfirmUiState,
    navigation: SwapConfirmNavigation,
    balanceParams: SwapConfirmBalanceParams,
    runtime: SwapConfirmRuntime,
    actions: SwapConfirmActions,
    hasFeeProblem: Boolean,
    onOpenSettings: (() -> Unit)?,
) {
    ConfirmTransactionScreen(
        title = stringResource(Res.string.swap_review_title),
        onClickBack = navigation.navigation::navigateUpSafely,
        onClickSettings = onOpenSettings.takeIf { uiState.isAdvancedSettingsAvailable },
        onClickClose = null,
        buttonsSlot = {
            SwapConfirmButtons(uiState, runtime, actions, hasFeeProblem)
        }
    ) {
        SwapConfirmContent(
            uiState,
            navigation,
            balanceParams,
            runtime.inlineFeeWarningData,
            actions,
            hasFeeProblem,
            actions.toggleBalance,
        )
    }
}

/** Renders the review screen without a ViewModel; every action is a no-op (Roborazzi snapshots). */
@Composable
fun SwapConfirmScreenSnapshot(
    uiState: SwapConfirmUiState,
    navigation: SwapConfirmNavigation,
    balanceParams: SwapConfirmBalanceParams,
) {
    SwapConfirmLayout(
        uiState = uiState,
        navigation = navigation,
        balanceParams = balanceParams,
        runtime = SwapConfirmRuntime(
            isSynced = true,
            hasAdapterError = false,
            sendResult = null,
            inlineFeeWarningData = null,
            premiumChecking = false,
        ),
        actions = SwapConfirmActions({}, {}, {}, {}, {}, {}, {}),
        hasFeeProblem = false,
        onOpenSettings = {},
    )
}

private fun swapConfirmHasFeeProblem(
    viewModel: SwapConfirmViewModel,
    balanceParams: SwapConfirmBalanceParams,
    uiState: SwapConfirmUiState,
): Boolean {
    val hasInsufficientFeeBalance = hasInsufficientFeeTokenBalance(
        token = uiState.tokenIn,
        fee = uiState.networkFee?.primary?.value,
        feeTokenBalance = balanceParams.feeCoinBalance,
    ) || viewModel.isInsufficientFeeBalance(uiState.networkFee?.primary?.value)
    return hasSwapConfirmFeeProblem(
        hasInsufficientFeeBalance = hasInsufficientFeeBalance,
        hasFeeCaution = uiState.feeCaution != null,
    )
}

private fun rememberSwapConfirmActions(
    viewModel: SwapConfirmViewModel,
    balanceParams: SwapConfirmBalanceParams,
    premiumLossCheck: PremiumLossCheck,
    onReapprove: () -> Unit,
    onToggleHideBalance: () -> Unit,
) = SwapConfirmActions(
    refresh = viewModel::refresh,
    reapprove = onReapprove,
    retryAdapter = viewModel::retryAdapterSync,
    send = {
        premiumLossCheck.run(
            lossSheet = viewModel::premiumLossSheet,
            balanceHidden = balanceParams.balanceHidden,
            proceed = viewModel::sendIfQuoteFresh,
            otherBalanceHidden = balanceParams.otherBalanceHidden ?: viewModel.otherPremiumBalanceHidden,
        )
    },
    retryMoneroPreparation = viewModel::retryMoneroPreparation,
    toggleMevProtection = viewModel::toggleMevProtection,
    toggleBalance = onToggleHideBalance,
)

@Composable
internal fun swapConfirmViewModel(
    navigation: SwapConfirmNavigation,
    params: SwapConfirmQuoteParams,
): SwapConfirmViewModel {
    val hud = rememberHudMessenger()
    return viewModel(
        factory = SwapConfirmViewModel.provideFactory(
            quote = params.quote,
            settings = params.settings,
            navigation = navigation,
            hud = hud,
            direction = params.direction,
            requestedAmountOut = params.requestedAmountOut,
            multiSwapLegInfo = params.multiSwapLegInfo,
            acceptedPremiumLoss = params.acceptedPremiumLoss,
        ),
    )
}

@Composable
private fun SwapResultEffects(
    viewModel: SwapConfirmViewModel,
    navigation: SwapConfirmNavigation,
    multiSwapLegInfo: MultiSwapLegInfo?,
) {
    val sendResult = viewModel.sendResult
    SendResultHud(
        sendResult = sendResult,
        sendingTextRes = Res.string.Swap_Swapping,
        successTextRes = Res.string.Hud_Text_Done,
    )

    // Handle navigation after success
    LaunchedEffect(sendResult) {
        if (sendResult !is SendResult.Sent && sendResult !is SendResult.SentButQueued) return@LaunchedEffect
        delay(1200)
        val multiSwapId = viewModel.completedMultiSwapId
        when {
            multiSwapId != null && multiSwapLegInfo is MultiSwapLegInfo.Leg1 -> {
                navigation.navigation.removeLastUntil(SwapPage::class, inclusive = true)
                navigation.navigation.slideFromRight(MultiSwapExchangesPage(pendingMultiSwapId = multiSwapId))
            }
            multiSwapLegInfo is MultiSwapLegInfo.Leg2 ->
                navigation.navigation.removeLastUntil(MultiSwapExchangesPage::class, inclusive = true)
            else -> navigation.exitFlow()
        }
    }
}

@Composable
private fun ColumnScope.SwapConfirmButtons(
    uiState: SwapConfirmUiState,
    runtime: SwapConfirmRuntime,
    actions: SwapConfirmActions,
    hasFeeProblem: Boolean,
) {
    val hasErrorCaution = swapConfirmHasErrorCaution(uiState.cautions, uiState.feeCaution)
    when (uiState.quoteStatus) {
        SwapQuoteStatus.Loading -> SwapLoadingButton()
        SwapQuoteStatus.Failed -> RefreshSwapButton(stringResource(Res.string.Button_Refresh), actions.refresh)
        SwapQuoteStatus.MoneroNotReady ->
            MoneroSpendReadinessStatus(
                spendReadiness = checkNotNull(uiState.moneroSpendReadiness),
                preparationInProgress = uiState.moneroPreparationInProgress,
                preparationError = uiState.moneroPreparationError,
                preparationRetryAvailable = uiState.moneroPreparationRetryAvailable,
                onRetry = actions.retryMoneroPreparation,
            )
        SwapQuoteStatus.Invalid -> InvalidQuoteButton(uiState, hasErrorCaution, actions)
        SwapQuoteStatus.Expired -> ExpiredQuoteButton(actions.refresh)
        SwapQuoteStatus.Sending, SwapQuoteStatus.Ready ->
            ReadySwapButton(uiState, runtime, actions, hasFeeProblem, hasErrorCaution)
    }
}

@Composable
private fun SwapLoadingButton() {
    ButtonPrimaryYellow(
        modifier = Modifier.fillMaxWidth(),
        title = stringResource(Res.string.Alert_Loading),
        enabled = false,
        onClick = {},
    )
    VSpacer(height = 12.dp)
    subhead1_leah(text = stringResource(Res.string.SwapConfirm_FetchingFinalQuote))
}

@Composable
private fun RefreshSwapButton(title: String, onRefresh: () -> Unit) {
    ButtonPrimaryDefault(modifier = Modifier.fillMaxWidth(), title = title, onClick = onRefresh)
    VSpacer(height = 12.dp)
}

@Composable
private fun InvalidQuoteButton(
    uiState: SwapConfirmUiState,
    hasErrorCaution: Boolean,
    actions: SwapConfirmActions,
) {
    val title = if (uiState.reapprovalRequired) Res.string.swap_reapprove_action else Res.string.Button_Refresh
    ButtonPrimaryDefault(
        modifier = Modifier.fillMaxWidth(),
        title = stringResource(title),
        onClick = if (uiState.reapprovalRequired) actions.reapprove else actions.refresh,
    )
    VSpacer(height = 12.dp)
    // A concrete estimation error is already shown by Cautions in the scrollable content; fall
    // back to the generic text only when there is none, so the real reason is not obscured.
    if (!hasErrorCaution) {
        subhead1_leah(text = stringResource(Res.string.SwapConfirm_QuoteIsInvalid))
    }
}

@Composable
private fun ExpiredQuoteButton(onRefresh: () -> Unit) {
    RefreshSwapButton(stringResource(Res.string.Button_Refresh), onRefresh)
    subhead1_leah(text = stringResource(Res.string.SwapConfirm_QuoteExpired))
}

@Composable
private fun ColumnScope.MoneroSpendReadinessStatus(
    spendReadiness: MoneroSpendReadiness,
    preparationInProgress: Boolean,
    preparationError: StringResource?,
    preparationRetryAvailable: Boolean,
    onRetry: () -> Unit,
) {
    TextImportantWarning(
        modifier = Modifier.fillMaxWidth(),
        text = stringResource(
            if (spendReadiness.requiresTrezorPreparation()) {
                Res.string.monero_prepare_trezor_description
            } else {
                Res.string.send_confirmation_syncing_warning
            },
        ),
    )
    when {
        preparationInProgress -> {
            VSpacer(height = 8.dp)
            ButtonPrimaryYellow(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.monero_updating_with_trezor),
                enabled = false,
                loadingIndicator = true,
                onClick = {},
            )
        }

        preparationRetryAvailable -> {
            preparationError?.let { error ->
                TextImportantWarning(
                    modifier = Modifier.fillMaxWidth(),
                    text = TranslatableString.ResString(error).getString(),
                )
            }
            VSpacer(height = 8.dp)
            ButtonPrimaryDefault(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.Button_Retry),
                onClick = onRetry,
            )
        }
    }
    VSpacer(height = 12.dp)
}

@Composable
private fun ReadySwapButton(
    uiState: SwapConfirmUiState,
    runtime: SwapConfirmRuntime,
    actions: SwapConfirmActions,
    hasFeeProblem: Boolean,
    hasErrorCaution: Boolean,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        AdapterStatus(runtime, actions.retryAdapter)
        // Disable button during swap and navigation delay (allow retry only on Failed).
        val swapInProgress = runtime.sendResult.isInFlightOrSent
        if (uiState.tapCardAgainHintVisible) {
            TextImportantWarning(text = stringResource(Res.string.swap_order_created_tap_card_again))
            VSpacer(height = 12.dp)
        }
        ButtonPrimaryYellow(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(runtime.sendResult.sentButtonTitle(Res.string.Swap)),
            enabled = isSwapConfirmButtonEnabled(
                isSynced = runtime.isSynced,
                swapInProgress = swapInProgress,
                hasRequiredQuoteData = uiState.hasRequiredQuoteData,
                hasBlockingFeeState = hasFeeProblem,
                hasErrorCaution = hasErrorCaution,
            ) && !runtime.premiumChecking,
            loadingIndicator = runtime.premiumChecking,
            onClick = actions.send,
        )
        uiState.expiresIn?.let {
            VSpacer(height = 12.dp)
            subhead1_leah(text = stringResource(Res.string.SwapConfirm_QuoteExpiresIn, it.toMinutesAndSeconds()))
        }
    }
}

private fun Long.toMinutesAndSeconds() = "${this / 60}:${(this % 60).toString().padStart(2, '0')}"

@Composable
private fun AdapterStatus(runtime: SwapConfirmRuntime, onRetry: () -> Unit) {
    Column {
        when {
            runtime.hasAdapterError -> {
                TextImportantWarning(
                    modifier = Modifier.fillMaxWidth(),
                    text = stringResource(Res.string.send_confirmation_sync_error_warning),
                )
                VSpacer(height = 8.dp)
                ButtonPrimaryDefault(
                    modifier = Modifier.fillMaxWidth(),
                    title = stringResource(Res.string.Button_Retry),
                    onClick = onRetry,
                )
                VSpacer(height = 12.dp)
            }
            !runtime.isSynced -> {
                TextImportantWarning(
                    modifier = Modifier.fillMaxWidth(),
                    text = stringResource(Res.string.send_confirmation_syncing_warning),
                )
                VSpacer(height = 12.dp)
            }
        }
    }
}

@Composable
private fun SwapConfirmContent(
    uiState: SwapConfirmUiState,
    navigation: SwapConfirmNavigation,
    balanceParams: SwapConfirmBalanceParams,
    inlineFeeWarningData: NetworkFeeWarningData?,
    actions: SwapConfirmActions,
    hasFeeProblem: Boolean,
    onToggleHideBalance: () -> Unit,
) {
    Column {
        SwapAmountsSection(uiState)
        SwapQuoteSection(uiState, balanceParams.provider, navigation.navigation)
        SwapTransactionFields(uiState, navigation.navigation)
        SwapConfirmFeeInfo(
            uiState,
            navigation.navigation,
            balanceParams,
            inlineFeeWarningData,
            hasFeeProblem,
            onToggleHideBalance,
        )
        uiState.totalDebit?.let { SwapTotalDebitSection(it, uiState.currency, balanceParams.balanceHidden) }
        MevProtectionSection(uiState, actions.toggleMevProtection)
        uiState.support?.let {
            VSpacer(height = 16.dp)
            SectionUniversalLawrence { SwapProviderSupportRow(it) }
        }
        SwapFixedRateNotice(uiState, balanceParams.provider)
        if (uiState.cautions.isNotEmpty()) Cautions(cautions = uiState.cautions)
    }
}

@Composable
private fun SwapAmountsSection(uiState: SwapConfirmUiState) {
    SectionUniversalLawrence {
        TokenRow(
            token = uiState.tokenIn,
            amount = uiState.amountIn,
            fiatAmount = uiState.fiatAmountIn,
            currency = uiState.currency,
            borderTop = false,
            title = stringResource(Res.string.Send_Confirmation_YouSend),
            amountColor = ComposeAppTheme.colors.textPrimary,
        )
        TokenRow(
            token = uiState.tokenOut,
            amount = uiState.amountOut,
            fiatAmount = uiState.fiatAmountOut,
            currency = uiState.currency,
            title = stringResource(Res.string.Swap_ToAmountTitle),
            amountColor = ComposeAppTheme.colors.statusSuccess,
        )
    }
}

@Composable
private fun SwapQuoteSection(
    uiState: SwapConfirmUiState,
    provider: IMultiSwapProvider?,
    navigation: HSNavigation,
) {
    val amountOut = uiState.amountOut ?: return
    VSpacer(height = 16.dp)
    SectionUniversalLawrence {
        PriceField(uiState.tokenIn, uiState.tokenOut, uiState.amountIn, amountOut)
        PriceImpactField(uiState.priceImpact, uiState.priceImpactLevel)
        uiState.amountOutMin?.let {
            val fiat = uiState.fiatAmountOutMin?.let { value ->
                CurrencyValue(uiState.currency, value).getFormattedFull()
            } ?: "---"
            SwapInfoRow(
                borderTop = true,
                title = stringResource(Res.string.Swap_MinimumReceived),
                value = CoinValue(uiState.tokenOut, it).getFormattedFull(),
                subvalue = fiat,
            )
        }
        provider?.let { SwapProviderField(title = it.title, iconId = it.icon, iconUrl = it.iconUrl) }
        if (uiState.fixedRate) FixedRateTypeRow()
        uiState.quoteFields.forEach { it.GetContent(navigation, true) }
    }
}

@Composable
private fun FixedRateTypeRow() {
    SwapInfoRow(
        borderTop = true,
        title = stringResource(Res.string.swap_rate_type),
        value = stringResource(Res.string.swap_rate_type_fixed),
        emphasized = true,
    )
}

@Composable
private fun SwapFixedRateNotice(uiState: SwapConfirmUiState, provider: IMultiSwapProvider?) {
    // Without an order there is no rate to speak about, and a withdrawn order does not hold it any more.
    if (!uiState.fixedRate || uiState.amountOut == null || provider == null) return
    if (uiState.quoteStatus == SwapQuoteStatus.Failed) return
    FixedRateNotice(providerTitle = provider.title, expired = uiState.expired)
}

@Composable
private fun FixedRateNotice(providerTitle: String, expired: Boolean) {
    VSpacer(height = 16.dp)
    TextImportantWarning(
        modifier = Modifier.padding(horizontal = 16.dp),
        text = if (expired) {
            stringResource(Res.string.swap_fixed_rate_expired_notice)
        } else {
            stringResource(Res.string.swap_fixed_rate_confirm_notice, providerTitle)
        },
    )
}

@Preview
@Composable
private fun FixedRateActivePreview() {
    FixedRatePreview(expired = false)
}

@Preview
@Composable
private fun FixedRateExpiredPreview() {
    FixedRatePreview(expired = true)
}

@Composable
private fun FixedRatePreview(expired: Boolean) {
    ComposeAppTheme {
        Column {
            SectionUniversalLawrence {
                SwapProviderField(title = "ChangeNow", iconId = Res.drawable.ic_change_now)
                FixedRateTypeRow()
            }
            FixedRateNotice(providerTitle = "ChangeNow", expired = expired)
        }
    }
}

@Composable
private fun SwapTransactionFields(uiState: SwapConfirmUiState, navigation: HSNavigation) {
    if (uiState.transactionFields.isEmpty()) return
    VSpacer(height = 16.dp)
    SectionUniversalLawrence {
        uiState.transactionFields.forEachIndexed { index, field ->
            field.GetContent(navigation, index != 0)
        }
    }
}

@Composable
private fun SwapConfirmFeeInfo(
    uiState: SwapConfirmUiState,
    navigation: HSNavigation,
    balance: SwapConfirmBalanceParams,
    inlineFeeWarningData: NetworkFeeWarningData?,
    hasFeeProblem: Boolean,
    onToggleHideBalance: () -> Unit,
) {
    VSpacer(height = 16.dp)
    FeeInfoSection(
        tokenIn = uiState.tokenIn,
        displayBalance = balance.displayBalance,
        balanceHidden = balance.balanceHidden,
        feeToken = balance.feeToken,
        feeCoinBalance = balance.feeCoinBalance,
        feePrimary = uiState.networkFee?.primary?.getFormattedPlain() ?: "---",
        feeSecondary = uiState.networkFee?.secondary?.getFormattedPlain() ?: "---",
        insufficientFeeBalance = hasFeeProblem,
        onBalanceClicked = onToggleHideBalance,
        feeWarningData = inlineFeeWarningData,
        showBalanceToggleIcon = true,
        // Services put the caution message in the title.
        insufficientFeeText = uiState.feeCaution?.title,
        feeDetails = { uiState.feeDetails.forEach { it.GetContent(navigation, true) } },
    )
}

@Composable
private fun MevProtectionSection(
    uiState: SwapConfirmUiState,
    onToggleMevProtection: (Boolean) -> Unit,
) {
    if (!uiState.mevProtectionAvailable) return
    VSpacer(16.dp)
    SectionUniversalLawrence {
        CellUniversal {
            Icon(
                modifier = Modifier.size(24.dp),
                painter = painterResource(Res.drawable.ic_shield_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.brandDefault,
            )
            HSpacer(width = 16.dp)
            body_leah(text = stringResource(Res.string.mev_protection))
            HFillSpacer(minWidth = 8.dp)
            HsSwitch(
                checked = uiState.mevProtectionEnabled,
                onCheckedChange = onToggleMevProtection,
            )
        }
    }
}

private data class SwapConfirmActions(
    val refresh: () -> Unit,
    val reapprove: () -> Unit,
    val retryAdapter: () -> Unit,
    val send: () -> Unit,
    val retryMoneroPreparation: () -> Unit,
    val toggleMevProtection: (Boolean) -> Unit,
    val toggleBalance: () -> Unit,
)

private data class SwapConfirmRuntime(
    val isSynced: Boolean,
    val hasAdapterError: Boolean,
    val sendResult: SendResult?,
    val inlineFeeWarningData: NetworkFeeWarningData?,
    val premiumChecking: Boolean,
)

// A fee shortage is shown in the fee section, so the generic "quote is invalid" must not hide it.
internal fun swapConfirmHasErrorCaution(cautions: List<CautionViewItem>, feeCaution: CautionViewItem?): Boolean =
    cautions.any { it.type == CautionViewItem.Type.Error } || feeCaution?.type == CautionViewItem.Type.Error

internal fun hasSwapConfirmFeeProblem(
    hasInsufficientFeeBalance: Boolean,
    hasFeeCaution: Boolean,
): Boolean {
    return hasInsufficientFeeBalance || hasFeeCaution
}

internal fun isSwapConfirmButtonEnabled(
    isSynced: Boolean,
    swapInProgress: Boolean,
    hasRequiredQuoteData: Boolean,
    hasBlockingFeeState: Boolean,
    hasErrorCaution: Boolean,
): Boolean {
    return isSynced &&
        !swapInProgress &&
        hasRequiredQuoteData &&
        !hasBlockingFeeState &&
        !hasErrorCaution
}

@Composable
internal fun SwapInfoRow(
    borderTop: Boolean,
    title: String,
    value: String,
    subvalue: String? = null,
    emphasized: Boolean = false,
) {
    CellUniversal(borderTop = borderTop) {
        subhead2_grey(text = title)
        HFillSpacer(minWidth = 16.dp)
        Column(horizontalAlignment = Alignment.End) {
            // A line break may fall between amounts, never between an amount and its ticker
            val unbrokenValue = value.replace(Regex("(\\d) (?=\\S)"), "$1\u00A0")
            if (emphasized) {
                subhead1_leah(text = unbrokenValue, textAlign = TextAlign.End)
            } else {
                subhead2_leah(text = unbrokenValue, textAlign = TextAlign.End)
            }
            subvalue?.let {
                VSpacer(height = 1.dp)
                caption_grey(text = it)
            }
        }
    }
}

@Composable
fun TokenRow(
    token: Token,
    amount: BigDecimal?,
    fiatAmount: BigDecimal?,
    currency: Currency,
    borderTop: Boolean = true,
    title: String,
    amountColor: Color,
) = TokenRowPure(
    fiatAmount,
    borderTop,
    currency,
    title,
    amountColor,
    token.coin.imageUrl,
    token.coin.alternativeImageUrl,
    token.iconPlaceholder,
    token.badge,
    amount?.let { CoinValue(token, it).getFormattedFull() }
)

@Composable
fun TokenRowPure(
    fiatAmount: BigDecimal?,
    borderTop: Boolean = true,
    currency: Currency,
    title: String,
    amountColor: Color,
    imageUrl: String?,
    alternativeImageUrl: String?,
    imagePlaceholder: DrawableResource?,
    badge: String?,
    amountFormatted: String?,
) = TransferAssetRow(
    title = title,
    subtitle = badge ?: stringResource(Res.string.CoinPlatforms_Native),
    imageUrl = imageUrl,
    alternativeImageUrl = alternativeImageUrl,
    imagePlaceholder = imagePlaceholder,
    amountFormatted = amountFormatted,
    fiatFormatted = fiatAmount?.let { CurrencyValue(currency, it).getFormattedFull() },
    amountColor = amountColor,
    borderTop = borderTop,
)

@Composable
fun TokenRowUnlimited(
    token: Token,
    borderTop: Boolean = true,
    title: String,
    amountColor: Color,
) {
    CellUniversal(borderTop = borderTop) {
        CoinImage(
            token = token,
            modifier = Modifier.size(32.dp)
        )
        HSpacer(width = 16.dp)
        Column {
            subhead2_leah(text = title)
            VSpacer(height = 1.dp)
            caption_grey(text = token.badge ?: stringResource(Res.string.CoinPlatforms_Native))
        }
        HFillSpacer(minWidth = 16.dp)
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "∞ ${token.coin.code}",
                style = ComposeAppTheme.typography.subhead1,
                color = amountColor,
            )
            VSpacer(height = 1.dp)
            caption_grey(text = stringResource(Res.string.Transaction_Unlimited))
        }
    }
}

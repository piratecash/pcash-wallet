package cash.p.terminal.modules.send.ton

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import cash.p.terminal.core.HSCaution
import cash.p.terminal.modules.send.SendConfirmationData
import cash.p.terminal.modules.send.SendConfirmationScreen
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.fee.NetworkFeeWarningData
import cash.p.terminal.modules.send.fee.NetworkFeeWarningOverlay
import cash.p.terminal.modules.send.offline.OfflineSignableConfirmationHost
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.wallet.Token
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.CurrencyValue
import java.math.BigDecimal
import kotlin.reflect.KClass
import cash.p.terminal.modules.send.rememberBalanceToggle

@Composable
fun SendTonConfirmationScreen(
    navigation: HSNavigation,
    sendViewModel: SendTonViewModel,
    sendEntryPoint: KClass<out HSPage>?
) {
    OfflineSignableConfirmationHost(
        navigation = navigation,
        sendViewModel = sendViewModel,
        sourceChangeable = false,
        onChangeSourceClick = {},
    ) { onRequestOfflineSign ->
        TonOnlineConfirmation(
            navigation = navigation,
            sendViewModel = sendViewModel,
            sendEntryPoint = sendEntryPoint,
            onRequestOfflineSign = onRequestOfflineSign,
        )
    }
}

@Composable
private fun TonOnlineConfirmation(
    navigation: HSNavigation,
    sendViewModel: SendTonViewModel,
    sendEntryPoint: KClass<out HSPage>?,
    onRequestOfflineSign: (() -> Unit)?,
) {
    var confirmationData by remember { mutableStateOf(sendViewModel.tonConfirmationData()) }
    var refresh by remember { mutableStateOf(false) }

    TonConfirmationRefreshEffect(
        isSynced = sendViewModel.isSynced,
        refresh = refresh,
        onRefreshData = { confirmationData = sendViewModel.tonConfirmationData() },
        onPause = { refresh = true },
    )

    TonConfirmationForm(
        navigation = navigation,
        sendEntryPoint = sendEntryPoint,
        state = sendViewModel.confirmationState(
            tonData = confirmationData,
            insufficientFeeText = sendViewModel.insufficientRequiredTonText(confirmationData.requiredTon),
        ),
        onRequestOfflineSign = onRequestOfflineSign,
        callbacks = TonConfirmationCallbacks(
            onClickSend = sendViewModel::onClickSendWithWarningCheck,
            onRetrySync = sendViewModel::retryAdapterSync,
            onBalanceClick = rememberBalanceToggle(sendViewModel::toggleHideBalance),
            onFeeWarningConfirm = sendViewModel::onFeeWarningConfirmed,
            onFeeWarningCancel = sendViewModel::onFeeWarningCancelled,
        ),
    )
}

@Composable
private fun TonConfirmationRefreshEffect(
    isSynced: Boolean,
    refresh: Boolean,
    onRefreshData: () -> Unit,
    onPause: () -> Unit,
) {
    val currentRefresh by rememberUpdatedState(refresh)
    val currentOnRefreshData by rememberUpdatedState(onRefreshData)
    val currentOnPause by rememberUpdatedState(onPause)

    LifecycleResumeEffect(Unit) {
        if (currentRefresh) {
            currentOnRefreshData()
        }
        onPauseOrDispose {
            currentOnPause()
        }
    }
    LaunchedEffect(isSynced) {
        if (isSynced) {
            currentOnRefreshData()
        }
    }
}

@Composable
private fun TonConfirmationForm(
    navigation: HSNavigation,
    sendEntryPoint: KClass<out HSPage>?,
    state: TonConfirmationState,
    onRequestOfflineSign: (() -> Unit)?,
    callbacks: TonConfirmationCallbacks,
) {
    SendConfirmationScreen(
        navigation = navigation,
        coinMaxAllowedDecimals = state.coinMaxAllowedDecimals,
        feeCoinMaxAllowedDecimals = state.feeCoinMaxAllowedDecimals,
        rate = state.rate,
        feeCoinRate = state.feeCoinRate,
        sendResult = state.sendResult,
        sendCaution = state.sendCaution,
        blockchainType = state.blockchainType,
        coin = state.confirmationData.coin,
        feeCoin = state.confirmationData.feeCoin,
        amount = state.confirmationData.amount,
        address = state.confirmationData.address,
        contact = state.confirmationData.contact,
        fee = state.confirmationData.fee,
        lockTimeInterval = state.confirmationData.lockTimeInterval,
        memo = state.confirmationData.memo,
        memoEncrypted = state.memoEncrypted,
        rbfEnabled = state.confirmationData.rbfEnabled,
        onClickSend = callbacks.onClickSend,
        sendEntryPoint = sendEntryPoint,
        isSynced = state.isSynced,
        hasAdapterError = state.hasAdapterError,
        onRetrySync = callbacks.onRetrySync,
        sendEnabled = state.sendEnabled,
        onSignOfflineOnFailure = onRequestOfflineSign,
        sendToken = state.sendToken,
        feeToken = state.feeToken,
        feeCoinBalance = state.feeCoinBalance,
        displayBalance = state.displayBalance,
        insufficientFeeBalance = state.insufficientFeeBalance,
        balanceHidden = state.balanceHidden,
        onBalanceClicked = callbacks.onBalanceClick,
        feeWarningData = state.inlineFeeWarningData,
        insufficientFeeText = state.insufficientFeeText,
    )

    NetworkFeeWarningOverlay(
        feeWarningData = state.feeWarningData,
        // The balance can drop while the warning is open; close it instead of sending past the gate.
        onConfirm = if (state.sendEnabled) callbacks.onFeeWarningConfirm else callbacks.onFeeWarningCancel,
        onCancel = callbacks.onFeeWarningCancel,
    )
}

private data class TonConfirmationData(
    val data: SendConfirmationData,
    val requiredTon: BigDecimal?,
    val memoEncrypted: Boolean,
)

private fun SendTonViewModel.tonConfirmationData() =
    TonConfirmationData(getConfirmationData(), uiState.requiredTon, memoEncrypted)

private fun SendTonViewModel.confirmationState(
    tonData: TonConfirmationData,
    insufficientFeeText: String?,
) =
    TonConfirmationState(
        confirmationData = tonData.data,
        memoEncrypted = tonData.memoEncrypted,
        coinMaxAllowedDecimals = coinMaxAllowedDecimals,
        feeCoinMaxAllowedDecimals = feeTokenMaxAllowedDecimals,
        rate = coinRate,
        feeCoinRate = feeCoinRate,
        sendResult = sendResult,
        sendCaution = sendCaution,
        blockchainType = blockchainType,
        isSynced = isSynced,
        isEffectivelySynced = isEffectivelySynced,
        hasAdapterError = hasAdapterError,
        sendToken = wallet.token,
        feeToken = feeToken,
        feeCoinBalance = feeCoinBalance,
        displayBalance = displayBalance,
        insufficientFeeBalance = isInsufficientFeeBalance(tonData.requiredTon),
        insufficientFeeText = insufficientFeeText,
        balanceHidden = balanceHidden,
        inlineFeeWarningData = inlineFeeWarningData,
        feeWarningData = feeWarningData,
    )

private data class TonConfirmationState(
    val confirmationData: SendConfirmationData,
    val memoEncrypted: Boolean,
    val coinMaxAllowedDecimals: Int,
    val feeCoinMaxAllowedDecimals: Int,
    val rate: CurrencyValue?,
    val feeCoinRate: CurrencyValue?,
    val sendResult: SendResult?,
    val sendCaution: HSCaution?,
    val blockchainType: BlockchainType,
    val isSynced: Boolean,
    val isEffectivelySynced: Boolean,
    val hasAdapterError: Boolean,
    val sendToken: Token,
    val feeToken: Token?,
    val feeCoinBalance: BigDecimal?,
    val displayBalance: BigDecimal?,
    val insufficientFeeBalance: Boolean,
    val insufficientFeeText: String?,
    val balanceHidden: Boolean,
    val inlineFeeWarningData: NetworkFeeWarningData?,
    val feeWarningData: NetworkFeeWarningData?,
) {
    val sendEnabled: Boolean
        get() = isEffectivelySynced && !insufficientFeeBalance
}

private data class TonConfirmationCallbacks(
    val onClickSend: () -> Unit,
    val onRetrySync: () -> Unit,
    val onBalanceClick: () -> Unit,
    val onFeeWarningConfirm: () -> Unit,
    val onFeeWarningCancel: () -> Unit,
)

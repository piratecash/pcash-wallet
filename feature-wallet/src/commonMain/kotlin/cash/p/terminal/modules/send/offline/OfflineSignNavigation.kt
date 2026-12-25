package cash.p.terminal.modules.send.offline

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.ViewModel
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.entities.OfflineSignedTransaction
import cash.p.terminal.modules.send.SendConfirmationData
import cash.p.terminal.modules.send.SendPage
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.rememberExistingViewModel
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.amount.AmountUnit
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import io.horizontalsystems.core.entities.CurrencyValue
import kotlinx.coroutines.delay
import kotlin.reflect.KClass
import org.koin.compose.koinInject

private const val RetryProgressMinVisibleMillis = 1200L

internal data class OfflineSignRouteState(
    val confirmationData: SendConfirmationData,
    val blockchainName: String,
    val unit: AmountUnit,
    val feeUnit: AmountUnit,
    val rate: CurrencyValue?,
    val signState: OfflineSignState,
    val canSign: Boolean = true,
    val caution: HSCaution? = null,
)

internal interface OfflineSignCapableViewModel {
    val wallet: Wallet
    val coinMaxAllowedDecimals: Int
    val feeCoinMaxAllowedDecimals: Int
    val coinRate: CurrencyValue?
    val offlineSigningController: OfflineSigningController<*>

    // Inputs the shared confirmation gate needs. isSynced/hasAdapterError/syncRetrying/
    // retryAdapterSync are provided by BaseSendViewModel; offlineSignSupported and
    // sendResult are concrete properties on each send view model.
    val offlineSignSupported: Boolean
    val canSignOffline: Boolean
        get() = true
    val offlineSignCaution: HSCaution?
        get() = null

    /**
     * Send progress, which [shouldShowOfflineSyncBlocker] reads to keep the confirmation screen
     * in place once a send is in flight.
     *
     * Implementations MUST publish [SendResult.Sending] synchronously in their click handler,
     * before launching the send coroutine. Setting it inside the coroutine leaves a window in
     * which the send is already under way while this still reads null — losing connectivity in
     * that window shows the blocker and its offline-sign button, which can broadcast the same
     * transaction twice.
     */
    val sendResult: SendResult?
    val isSynced: Boolean
    val hasAdapterError: Boolean
    val syncRetrying: Boolean
    val isEffectivelySynced: Boolean
    fun retryAdapterSync()

    val offlineSignState: OfflineSignState
        get() = offlineSigningController.signState
    val offlineSignedTransaction: OfflineSignedTransaction?
        get() = offlineSigningController.signedTransaction

    fun getConfirmationData(): SendConfirmationData
    fun onClickSignOffline(format: OfflineTransactionFormat)

    fun resetOfflineSignState() = offlineSigningController.resetSignState()
    fun onOfflineTransferClosed() = offlineSigningController.closeTransfer()
}

internal fun OfflineSignCapableViewModel.offlineSignRouteState(formatter: CoinAmountFormatter): OfflineSignRouteState? =
    tryOrNull { getConfirmationData() }?.let { confirmationData ->
        val blockchainType = wallet.token.blockchainType
        OfflineSignRouteState(
            confirmationData = confirmationData,
            blockchainName = wallet.token.blockchain.name,
            unit = formatter.unit(blockchainType, confirmationData.coin.code, coinMaxAllowedDecimals),
            feeUnit = formatter.unit(blockchainType, confirmationData.feeCoin.code, feeCoinMaxAllowedDecimals),
            rate = coinRate,
            signState = offlineSignState,
            canSign = canSignOffline,
            caution = offlineSignCaution,
        )
    }

class OfflineSignPage(val sendViewModel: KClass<out ViewModel>) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.rememberOfflineSignViewModel(sendViewModel) ?: return
        val onLeave: () -> Unit = {
            viewModel.resetOfflineSignState()
            navigation.navigateUpSafely()
        }
        OfflineSignPageContent(
            page = this,
            navigation = navigation,
            state = viewModel.offlineSignRouteState(koinInject()),
            callbacks = OfflineSignCallbacks(
                onBackClick = onLeave,
                onCancelClick = onLeave,
                onSignClick = viewModel::onClickSignOffline,
                onSignStateConsumed = viewModel::resetOfflineSignState,
                onSigned = { format ->
                    navigation.slideFromRight(OfflineTransactionTransferPage(sendViewModel, format))
                },
            ),
        )
    }
}

class OfflineTransactionTransferPage(
    val sendViewModel: KClass<out ViewModel>,
    val format: OfflineTransactionFormat,
) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.rememberOfflineSignViewModel(sendViewModel) ?: return
        OfflineTransactionTransferPageContent(navigation, viewModel.offlineSignedTransaction, format) {
            viewModel.onOfflineTransferClosed()
            navigation.removeLastUntil(SendPage::class, true)
        }
    }
}

@Composable
internal fun OfflineSignPageContent(
    page: HSPage,
    navigation: HSNavigation,
    state: OfflineSignRouteState?,
    callbacks: OfflineSignCallbacks,
) {
    if (state == null) {
        LaunchedEffect(Unit) {
            navigation.navigateUpFrom(page)
        }
        return
    }

    OfflineSignScreen(
        confirmationData = state.confirmationData,
        blockchainName = state.blockchainName,
        unit = state.unit,
        feeUnit = state.feeUnit,
        rate = state.rate,
        signState = state.signState,
        callbacks = callbacks,
        canSign = state.canSign,
        caution = state.caution,
    )
}

@Composable
internal fun OfflineTransactionTransferPageContent(
    navigation: HSNavigation,
    transaction: OfflineSignedTransaction?,
    format: OfflineTransactionFormat,
    onDoneClick: () -> Unit,
) {
    OfflineTransactionTransferScreen(
        content = transaction?.toTransferContent(format),
        selectedFormat = format,
        onBackClick = navigation::navigateUpSafely,
        onDoneClick = onDoneClick,
    )
}

@Composable
private fun HSNavigation.rememberOfflineSignViewModel(
    sendViewModel: KClass<out ViewModel>
): OfflineSignCapableViewModel? =
    rememberExistingViewModel(SendPage::class, sendViewModel) as? OfflineSignCapableViewModel

@Composable
internal fun OfflineSyncRetryProgressEffect(
    retrying: Boolean,
    isConnected: Boolean,
    isSynced: Boolean,
    hasAdapterError: Boolean,
    onRetryFinish: () -> Unit,
) {
    val currentOnRetryFinish = rememberUpdatedState(onRetryFinish)
    LaunchedEffect(retrying, isConnected, hasAdapterError, isSynced) {
        if (!retrying) return@LaunchedEffect

        when {
            isConnected && isSynced && !hasAdapterError -> currentOnRetryFinish.value()
            !isConnected || hasAdapterError -> {
                delay(RetryProgressMinVisibleMillis)
                currentOnRetryFinish.value()
            }
        }
    }
}

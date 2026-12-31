package cash.p.terminal.modules.transactionInfo.resendbitcoin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.SendResultHud
import cash.p.terminal.modules.send.rememberExistingViewModel
import cash.p.terminal.modules.transactionInfo.TransactionInfoPage
import cash.p.terminal.modules.transactionInfo.options.SpeedUpCancelType
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.PageResumeEffect
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.slideFromRightSafely
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_Sending
import cash.p.terminal.resources.Send_Success
import kotlinx.coroutines.delay
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

class ResendBitcoinPage(val input: Input) : HSPage(requiresUnlockedWallet = true) {

    data class Input(val optionType: SpeedUpCancelType, val transactionRecord: BitcoinTransactionRecord)

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = koinViewModel<ResendBitcoinViewModel> {
            parametersOf(input.optionType, input.transactionRecord)
        }
        val uiState = viewModel.uiState
        val sendResult = uiState.sendResult

        SendResultHud(
            sendResult = sendResult,
            sendingTextRes = Res.string.Send_Sending,
            successTextRes = Res.string.Send_Success,
        )

        LaunchedEffect(sendResult) {
            if (sendResult.isSent) {
                delay(1200)
                close(navigation)
            }
        }
        PageResumeEffect(
            // The app may have been left right after sending, before the delayed close.
            onResume = { if (sendResult.isSent) close(navigation) },
            onPause = {},
        )

        ResendBitcoinScreen(
            uiState = uiState,
            navigation = navigation,
            onToggleFeeSpeed = viewModel::toggleFeeSpeed,
            onSelectFeeSpeed = viewModel::selectFeeSpeed,
            onManualFeeClick = { navigation.slideFromRightSafely(ResendBitcoinFeeRatePage()) },
            onResend = viewModel::onClickSend,
        )
    }

    /** The details below still show the replaced transaction, so they go away too. */
    private fun close(navigation: HSNavigation) {
        if (!navigation.removeLastUntil(TransactionInfoPage::class, inclusive = true)) navigation.navigateUpFrom(this)
    }

    private val SendResult?.isSent: Boolean
        get() = this is SendResult.Sent || this is SendResult.SentButQueued
}

/** The rate typed by hand for the [ResendBitcoinPage] below. */
class ResendBitcoinFeeRatePage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.rememberExistingViewModel(ResendBitcoinPage::class, ResendBitcoinViewModel::class)
            ?: return

        ResendBitcoinFeeRateScreen(
            initialFeeRate = viewModel.uiState.feeRate,
            cautionOf = viewModel::feeRateCaution,
            navigation = navigation,
            onApply = { feeRate ->
                viewModel.setFeeRate(feeRate)
                navigation.navigateUpSafely()
            },
        )
    }
}

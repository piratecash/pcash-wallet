package cash.p.terminal.modules.transactionInfo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import cash.p.terminal.modules.balance.token.HistoryRescanCompletedEffect
import cash.p.terminal.modules.balance.token.TokenBalanceModule.HistoryRescanRowState
import cash.p.terminal.modules.balance.token.TokenBalanceModule.HistoryRescanUiState
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.rescan_history_updated
import cash.p.terminal.resources.rescan_transaction_failed
import cash.p.terminal.resources.rescan_transaction_unchanged
import cash.p.terminal.resources.rescan_transaction_updated
import cash.p.terminal.ui_compose.components.HudMessenger
import cash.p.terminal.ui_compose.components.LocalHudMessenger
import cash.p.terminal.ui_compose.components.SnackbarDuration
import io.horizontalsystems.core.Translator
import io.mockk.confirmVerified
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class RescanResultToastDesktopTest {
    private val hud = mockk<HudMessenger>(relaxed = true)

    @Test
    fun transactionRescanResult_updated_showsSuccessOnce() {
        showResult(TransactionRescanResult.Updated)

        verify(exactly = 1) { hud.showSuccess(Translator.getString(Res.string.rescan_transaction_updated)) }
        confirmVerified(hud)
    }

    @Test
    fun transactionRescanResult_unchanged_showsNeutralMessageWithoutIconOnce() {
        showResult(TransactionRescanResult.Unchanged)

        verify(exactly = 1) {
            hud.showMessage(Translator.getString(Res.string.rescan_transaction_unchanged), null, SnackbarDuration.SHORT)
        }
        confirmVerified(hud)
    }

    @Test
    fun transactionRescanResult_failed_showsErrorOnce() {
        showResult(TransactionRescanResult.Failed)

        verify(exactly = 1) { hud.showError(Translator.getString(Res.string.rescan_transaction_failed)) }
        confirmVerified(hud)
    }

    @Test
    fun historyRescanCompleted_pageReopened_showsSuccessOnce() {
        var state by mutableStateOf(
            HistoryRescanUiState(HistoryRescanRowState.Available, card = null, completed = true)
        )
        showTwice { HistoryRescanCompletedEffect(state, onShow = { state = state.copy(completed = false) }) }

        verify(exactly = 1) { hud.showSuccess(Translator.getString(Res.string.rescan_history_updated)) }
        confirmVerified(hud)
    }

    private fun showResult(value: TransactionRescanResult) {
        var result by mutableStateOf<TransactionRescanResult?>(value)
        showTwice { TransactionRescanResultEffect(result, onShow = { result = null }) }
    }

    private fun showTwice(effect: @Composable () -> Unit) = runComposeUiTest {
        var opened by mutableStateOf(true)
        setContent {
            CompositionLocalProvider(LocalHudMessenger provides hud) {
                if (opened) effect()
            }
        }
        waitForIdle()
        opened = false
        waitForIdle()
        opened = true
        waitForIdle()
    }
}

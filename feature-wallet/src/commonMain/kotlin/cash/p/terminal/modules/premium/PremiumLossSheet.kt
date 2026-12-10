package cash.p.terminal.modules.premium

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSBottomSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.ResultLauncher
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.rememberResultLauncher
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.math.BigDecimal

class PremiumLossSheet(val state: PremiumLossSheetState) :
    HSBottomSheet(DesktopPresentation.Window(closeOnClickOutside = true)) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        ComposeAppTheme {
            PremiumLossSheetContent(
                state = state,
                onSendFree = { navigation.answer(Result.SEND_FREE) },
                onChangeAmount = { navigation.answer(Result.CHANGE_AMOUNT) },
                onSendAnyway = { navigation.answer(Result.SEND_ANYWAY) },
                onClose = navigation::navigateUpSafely,
            )
        }
    }

    private fun HSNavigation.answer(result: Result) {
        setResult(this@PremiumLossSheet, result)
        navigateUpSafely()
    }

    enum class Result { SEND_FREE, CHANGE_AMOUNT, SEND_ANYWAY }
}

/** The spend waiting for the sheet's answer; [free] is what SEND_FREE puts into the amount. */
class PremiumLossPending(val free: BigDecimal?, val proceed: () -> Unit) {
    /** Only "send anyway" sends; "send the free amount" puts it into the field for another look. */
    fun answer(result: PremiumLossSheet.Result, onSendFree: (BigDecimal) -> Unit) = when (result) {
        PremiumLossSheet.Result.SEND_ANYWAY -> proceed()
        PremiumLossSheet.Result.SEND_FREE -> free?.let(onSendFree) ?: Unit
        PremiumLossSheet.Result.CHANGE_AMOUNT -> Unit
    }
}

/** Runs a spend after the Premium loss check: at once when nothing is lost, else by the sheet's answer. */
class PremiumLossCheck internal constructor(
    private val scope: CoroutineScope,
    private val launcher: ResultLauncher<PremiumLossPending>,
    private val sendFreeSupported: Boolean,
) {
    // Taps are on the main thread; a second one while the check runs is dropped.
    var checking by mutableStateOf(false)
        private set

    fun run(lossSheet: suspend () -> PremiumLossSheetState?, balanceHidden: Boolean, proceed: () -> Unit) {
        if (checking) return
        checking = true
        scope.launch {
            try {
                val sheet = lossSheet()
                if (sheet == null) {
                    proceed()
                } else {
                    val free = sheet.free.takeIf { sendFreeSupported }
                    val shown = sheet.copy(free = free, balanceHidden = balanceHidden)
                    launcher.slideFromBottom(PremiumLossSheet(shown), PremiumLossPending(shown.free, proceed))
                }
            } finally {
                checking = false
            }
        }
    }
}

/** [onSendFree] receives the free amount, null hides that button; "change amount" only closes the sheet. */
@Composable
fun HSNavigation.rememberPremiumLossCheck(onSendFree: ((BigDecimal) -> Unit)?): PremiumLossCheck {
    val scope = rememberCoroutineScope()
    val launcher = rememberResultLauncher<PremiumLossSheet.Result, PremiumLossPending> { result, pending ->
        pending.answer(result) { free -> onSendFree?.invoke(free) }
    }
    val sendFreeSupported = onSendFree != null
    return remember(scope, launcher, sendFreeSupported) { PremiumLossCheck(scope, launcher, sendFreeSupported) }
}

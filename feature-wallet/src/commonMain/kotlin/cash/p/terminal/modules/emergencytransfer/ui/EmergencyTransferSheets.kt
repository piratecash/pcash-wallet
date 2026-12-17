package cash.p.terminal.modules.emergencytransfer.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSBottomSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.FeeSettings_NetworkFee
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.emergency_transfer_fee_sheet_note
import cash.p.terminal.resources.emergency_transfer_fee_total
import cash.p.terminal.resources.emergency_transfer_leave
import cash.p.terminal.resources.emergency_transfer_leave_text
import cash.p.terminal.resources.emergency_transfer_leave_title
import cash.p.terminal.resources.emergency_transfer_stay
import cash.p.terminal.resources.ic_attention_24
import cash.p.terminal.resources.ic_info_24
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.TitleAndTwoValuesCell
import cash.p.terminal.ui_compose.components.TitleAndValueCell
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.entities.CurrencyValue
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The fee of every network the transfer pays in. */
class EmergencyFeeSheet(private val fee: FeeSummary, private val currency: Currency) : HSBottomSheet(
    DesktopPresentation.Window(closeOnClickOutside = true)
) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        EmergencyFeeSheetScreen(fee = fee, currency = currency, onClose = navigation::navigateUpSafely)
    }
}

/** Asked when the user leaves the progress step while assets are still being sent. */
class EmergencyLeaveSheet : HSBottomSheet(DesktopPresentation.Window(closeOnClickOutside = true)) {
    data object LeaveConfirmed

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        EmergencyLeaveSheetScreen(
            onStay = navigation::navigateUpSafely,
            onLeave = {
                navigation.setResult(this@EmergencyLeaveSheet, LeaveConfirmed)
                navigation.navigateUpSafely()
            },
        )
    }
}

@Composable
internal fun EmergencyFeeSheetScreen(fee: FeeSummary, currency: Currency, onClose: () -> Unit) {
    val totalTitle = stringResource(Res.string.emergency_transfer_fee_total)
    BottomSheetHeader(
        title = stringResource(Res.string.FeeSettings_NetworkFee),
        onCloseClick = onClose,
        iconPainter = painterResource(Res.drawable.ic_info_24),
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.iconSecondary),
    ) {
        VSpacer(12.dp)
        CellUniversalLawrenceSection(
            buildList<@Composable () -> Unit> {
                fee.lines.forEach { line ->
                    add {
                        TitleAndTwoValuesCell(
                            title = line.token.blockchain.name,
                            value = CoinValue(line.token, line.amount).getFormattedFull(),
                            value2 = line.fiat?.let { CurrencyValue(currency, it).getFormattedFull() },
                        )
                    }
                }
                fee.totalFiat?.let { total ->
                    add {
                        TitleAndValueCell(
                            title = totalTitle,
                            value = CurrencyValue(currency, total).getFormattedFull(),
                            minHeight = 48.dp,
                        )
                    }
                }
            }
        )
        InfoText(text = stringResource(Res.string.emergency_transfer_fee_sheet_note))
        VSpacer(32.dp)
    }
}

@Composable
internal fun EmergencyLeaveSheetScreen(onStay: () -> Unit, onLeave: () -> Unit) {
    BottomSheetHeader(
        title = stringResource(Res.string.emergency_transfer_leave_title),
        onCloseClick = onStay,
        iconPainter = painterResource(Res.drawable.ic_attention_24),
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.statusWarning),
    ) {
        VSpacer(12.dp)
        TextImportantWarning(
            modifier = Modifier.padding(horizontal = 16.dp),
            text = stringResource(Res.string.emergency_transfer_leave_text),
        )
        VSpacer(32.dp)
        ButtonPrimaryYellow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            title = stringResource(Res.string.emergency_transfer_stay),
            onClick = onStay,
        )
        VSpacer(12.dp)
        ButtonPrimaryTransparent(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            title = stringResource(Res.string.emergency_transfer_leave),
            onClick = onLeave,
        )
        VSpacer(32.dp)
    }
}

@Preview
@Composable
private fun EmergencyFeeSheetScreenPreview() {
    ComposeAppTheme {
        EmergencyFeeSheetScreen(fee = EmergencyPreviewData.fee, currency = EmergencyPreviewData.currency, onClose = {})
    }
}

@Preview
@Composable
private fun EmergencyLeaveSheetScreenPreview() {
    ComposeAppTheme {
        EmergencyLeaveSheetScreen(onStay = {}, onLeave = {})
    }
}

package cash.p.terminal.modules.hardwarewallet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.hardware_wallet_not_detected_error
import cash.p.terminal.resources.ic_close_24
import cash.p.terminal.resources.icon_lock_48
import cash.p.terminal.resources.tangem_scan_card_button
import cash.p.terminal.resources.tangem_wallet_locked_description
import cash.p.terminal.resources.tangem_wallet_locked_title
import cash.p.terminal.resources.tangem_wrong_card_description
import cash.p.terminal.resources.tangem_wrong_card_title
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.headline2_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

fun maskedWalletName(walletName: String, isBalanceHidden: Boolean): String =
    if (isBalanceHidden) "*****" else walletName

@Composable
fun HardwareCardLockedView(
    walletName: String,
    lockState: HardwareCardLockState,
    nfcEnabled: Boolean,
    isScanning: Boolean,
    onScanClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isWrongCard = lockState == HardwareCardLockState.WRONG_CARD
    val title = stringResource(
        if (isWrongCard) Res.string.tangem_wrong_card_title else Res.string.tangem_wallet_locked_title
    )
    val description = if (isWrongCard) {
        stringResource(Res.string.tangem_wrong_card_description, walletName)
    } else {
        stringResource(Res.string.tangem_wallet_locked_description)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LockedIconCircle(isWrongCard = isWrongCard)
        VSpacer(32.dp)
        headline2_leah(
            modifier = Modifier.padding(horizontal = 48.dp),
            text = title,
            textAlign = TextAlign.Center,
        )
        VSpacer(8.dp)
        subhead2_grey(
            modifier = Modifier.padding(horizontal = 48.dp),
            text = description,
            textAlign = TextAlign.Center,
        )
        VSpacer(32.dp)
        ButtonPrimaryYellow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            title = stringResource(Res.string.tangem_scan_card_button),
            enabled = nfcEnabled && !isScanning,
            loadingIndicator = isScanning,
            onClick = onScanClick,
        )
        if (!nfcEnabled) {
            VSpacer(16.dp)
            Box(modifier = Modifier.fillMaxWidth()) {
                InfoText(
                    text = stringResource(Res.string.hardware_wallet_not_detected_error),
                    paddingTop = 0.dp,
                    paddingBottom = 0.dp,
                )
            }
        }
    }
}

@Composable
private fun LockedIconCircle(isWrongCard: Boolean) {
    val colors = ComposeAppTheme.colors
    val circleColor = if (isWrongCard) colors.statusError10 else colors.surfacePlaceholder
    val iconRes = if (isWrongCard) Res.drawable.ic_close_24 else Res.drawable.icon_lock_48
    val iconTint = if (isWrongCard) colors.statusError else colors.iconSecondary

    Box(
        modifier = Modifier
            .size(100.dp)
            .background(color = circleColor, shape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            modifier = Modifier.size(48.dp),
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = iconTint,
        )
    }
}

@Preview
@Composable
private fun HardwareCardLockedPreview() {
    ComposeAppTheme {
        HardwareCardLockedView(
            walletName = "Hardware Wallet 1",
            lockState = HardwareCardLockState.LOCKED,
            nfcEnabled = true,
            isScanning = false,
            onScanClick = {},
            modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase),
        )
    }
}

@Preview
@Composable
private fun HardwareCardWrongCardPreview() {
    ComposeAppTheme {
        HardwareCardLockedView(
            walletName = "Hardware Wallet 1",
            lockState = HardwareCardLockState.WRONG_CARD,
            nfcEnabled = true,
            isScanning = false,
            onScanClick = {},
            modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase),
        )
    }
}

@Preview
@Composable
private fun HardwareCardNfcDisabledPreview() {
    ComposeAppTheme {
        HardwareCardLockedView(
            walletName = "Hardware Wallet 1",
            lockState = HardwareCardLockState.LOCKED,
            nfcEnabled = false,
            isScanning = false,
            onScanClick = {},
            modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase),
        )
    }
}

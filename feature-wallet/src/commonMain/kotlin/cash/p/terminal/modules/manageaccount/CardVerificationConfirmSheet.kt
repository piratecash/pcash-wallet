package cash.p.terminal.modules.manageaccount

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.hardware_wallet_not_detected_error
import cash.p.terminal.resources.ic_info_24
import cash.p.terminal.resources.tangem_card_verification_disable_description
import cash.p.terminal.resources.tangem_card_verification_disable_title
import cash.p.terminal.resources.tangem_card_verification_enable_description
import cash.p.terminal.resources.tangem_card_verification_scan_button
import cash.p.terminal.resources.tangem_card_verification_title
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardVerificationConfirmSheet(
    enabling: Boolean,
    nfcEnabled: Boolean,
    isScanning: Boolean,
    onScanClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val close: () -> Unit = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }

    TransparentModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        CardVerificationConfirmSheetContent(
            enabling = enabling,
            nfcEnabled = nfcEnabled,
            isScanning = isScanning,
            onScanClick = onScanClick,
            onDismiss = close,
        )
    }
}

@Composable
private fun CardVerificationConfirmSheetContent(
    enabling: Boolean,
    nfcEnabled: Boolean,
    isScanning: Boolean,
    onScanClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val titleRes = if (enabling) {
        Res.string.tangem_card_verification_title
    } else {
        Res.string.tangem_card_verification_disable_title
    }
    val descriptionRes = if (enabling) {
        Res.string.tangem_card_verification_enable_description
    } else {
        Res.string.tangem_card_verification_disable_description
    }
    val buttonModifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 24.dp)

    BottomSheetHeader(
        iconPainter = painterResource(Res.drawable.ic_info_24),
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.iconSecondary),
        title = stringResource(titleRes),
        onCloseClick = onDismiss,
    ) {
        VSpacer(12.dp)
        body_leah(
            modifier = Modifier.padding(horizontal = 32.dp),
            text = stringResource(descriptionRes),
        )
        VSpacer(32.dp)
        ButtonPrimaryYellow(
            modifier = buttonModifier,
            title = stringResource(Res.string.tangem_card_verification_scan_button),
            enabled = nfcEnabled && !isScanning,
            loadingIndicator = isScanning,
            onClick = onScanClick,
        )
        if (!nfcEnabled) {
            VSpacer(12.dp)
            InfoText(
                text = stringResource(Res.string.hardware_wallet_not_detected_error),
                paddingTop = 0.dp,
                paddingBottom = 0.dp,
            )
        }
        VSpacer(12.dp)
        ButtonPrimaryTransparent(
            modifier = buttonModifier,
            title = stringResource(Res.string.Button_Cancel),
            onClick = onDismiss,
        )
        VSpacer(32.dp)
    }
}

@Preview
@Composable
private fun CardVerificationEnableSheetPreview() {
    ComposeAppTheme {
        CardVerificationConfirmSheetContent(
            enabling = true,
            nfcEnabled = true,
            isScanning = false,
            onScanClick = {},
            onDismiss = {},
        )
    }
}

@Preview
@Composable
private fun CardVerificationDisableSheetPreview() {
    ComposeAppTheme {
        CardVerificationConfirmSheetContent(
            enabling = false,
            nfcEnabled = true,
            isScanning = false,
            onScanClick = {},
            onDismiss = {},
        )
    }
}

@Preview
@Composable
private fun CardVerificationSheetNfcOffPreview() {
    ComposeAppTheme {
        CardVerificationConfirmSheetContent(
            enabling = true,
            nfcEnabled = false,
            isScanning = false,
            onScanClick = {},
            onDismiss = {},
        )
    }
}

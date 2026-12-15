package cash.p.terminal.modules.settings.security

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import cash.p.terminal.R
import cash.p.terminal.core.rememberAuthorizedAction
import cash.p.terminal.core.rememberEnsurePinSet
import cash.p.terminal.modules.pin.EditDuressPinPage
import cash.p.terminal.modules.pin.PinType
import cash.p.terminal.modules.pin.SetDuressPinIntroPage
import cash.p.terminal.modules.premium.settings.DisablePushNotificationsWarningDialog
import cash.p.terminal.modules.settings.security.passcode.SecuritySettingsViewModel
import cash.p.terminal.modules.settings.security.ui.ManagePasscodeSection
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.resources.PinSet_ForDuress
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.set_duress_when_push_enabled_warning
import org.jetbrains.compose.resources.stringResource

@Composable
fun DuressPasscodeBlock(
    viewModel: SecuritySettingsViewModel,
    navigation: HSNavigation
) {
    val uiState = viewModel.uiState
    val openManageDuressPin = navigation.rememberAuthorizedAction<Boolean>(input = null) { duressPinEnabled ->
        if (duressPinEnabled) {
            navigation.slideFromRight(EditDuressPinPage())
        } else {
            navigation.slideFromRight(SetDuressPinIntroPage())
        }
    }
    val openSetDuressPin = navigation.rememberEnsurePinSet(Res.string.PinSet_ForDuress, PinType.REGULAR) {
        navigation.slideFromRight(SetDuressPinIntroPage())
    }
    val disableDuressPin = navigation.rememberAuthorizedAction(input = null, action = viewModel::disableDuressPin)
    val openDuressPin = {
        if (uiState.pinEnabled) {
            openManageDuressPin(uiState.duressPinEnabled)
        } else {
            openSetDuressPin()
        }
    }
    var showPushWarning by rememberSaveable { mutableStateOf(false) }

    DisablePushNotificationsWarningDialog(
        warningText = stringResource(Res.string.set_duress_when_push_enabled_warning),
        onCloseClick = { showPushWarning = false },
        onDisablePushClick = {
            showPushWarning = false
            viewModel.disablePushNotifications()
            openDuressPin()
        },
        onKeepPushClick = {
            showPushWarning = false
            openDuressPin()
        },
        visible = showPushWarning,
    )

    ManagePasscodeSection(
        iconRes = R.drawable.ic_switch_wallet_24,
        enabled = uiState.duressPinEnabled,
        editTextRes = R.string.SettingsSecurity_EditDuressPin,
        enableTextRes = R.string.SettingsSecurity_SetDuressPin,
        disableTextRes = R.string.SettingsSecurity_DisableDuressPin,
        onManageClick = {
            if (uiState.warnAboutPushOnDuress && !uiState.duressPinEnabled) {
                showPushWarning = true
            } else {
                openDuressPin()
            }
        },
        onDisableClick = disableDuressPin
    )
}

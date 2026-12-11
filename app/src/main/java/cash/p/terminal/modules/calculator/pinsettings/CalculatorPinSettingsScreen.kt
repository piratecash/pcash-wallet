package cash.p.terminal.modules.calculator.pinsettings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.calculator.domain.CalculatorAutoLockOption
import cash.p.terminal.modules.premium.settings.DisablePushNotificationsWarningDialog
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.calculator_auto_lock_title
import cash.p.terminal.resources.calculator_mode
import cash.p.terminal.resources.calculator_mode_push_notifications_warning
import cash.p.terminal.resources.calculator_pin_settings_intro
import cash.p.terminal.resources.calculator_pin_settings_leading_zeros
import cash.p.terminal.resources.calculator_pin_settings_outro
import cash.p.terminal.resources.calculator_pin_settings_throttle_invisible
import cash.p.terminal.resources.calculator_pin_settings_title
import cash.p.terminal.resources.calculator_pin_settings_unlock_method_expression
import cash.p.terminal.resources.calculator_pin_settings_unlock_method_pin
import cash.p.terminal.resources.calculator_pin_settings_unlock_methods_title
import cash.p.terminal.resources.ic_calculator
import cash.p.terminal.resources.ic_lock_20
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.AppCloseWarningBottomSheet
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.HsSettingCell
import cash.p.terminal.ui_compose.components.HsSwitch
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun CalculatorPinSettingsScreen(
    uiState: CalculatorPinSettingsUiState,
    onToggleCalculator: (Boolean, Boolean) -> Unit,
    onAutoLockClick: () -> Unit,
    onClose: () -> Unit,
) {
    var pendingToggle by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var disablePushNotifications by rememberSaveable { mutableStateOf(false) }
    var showPushNotificationsWarning by rememberSaveable { mutableStateOf(false) }

    DisablePushNotificationsWarningDialog(
        warningText = stringResource(Res.string.calculator_mode_push_notifications_warning),
        onCloseClick = { showPushNotificationsWarning = false },
        onDisablePushClick = {
            showPushNotificationsWarning = false
            disablePushNotifications = true
            pendingToggle = true
        },
        onKeepPushClick = {
            showPushNotificationsWarning = false
            disablePushNotifications = false
            pendingToggle = true
        },
        visible = showPushNotificationsWarning,
    )

    CalculatorModeAppCloseWarning(
        pendingToggle = pendingToggle,
        disablePushNotifications = disablePushNotifications,
        onDismiss = {
            pendingToggle = null
            disablePushNotifications = false
        },
        onConfirm = { enabled, shouldDisablePushNotifications ->
            pendingToggle = null
            disablePushNotifications = false
            onToggleCalculator(enabled, shouldDisablePushNotifications)
        },
    )

    CalculatorPinSettingsContent(
        uiState = uiState,
        onToggleRequest = { newValue ->
            if (newValue && uiState.pushNotificationsEnabled) {
                showPushNotificationsWarning = true
            } else {
                pendingToggle = newValue
            }
        },
        onAutoLockClick = onAutoLockClick,
        onClose = onClose,
    )
}

@Composable
private fun CalculatorPinSettingsContent(
    uiState: CalculatorPinSettingsUiState,
    onToggleRequest: (Boolean) -> Unit,
    onAutoLockClick: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.calculator_pin_settings_title),
                navigationIcon = { HsBackButton(onClick = onClose) },
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .fillMaxSize()
        ) {
            VSpacer(12.dp)
            SettingsSection(
                isEnabled = uiState.isEnabled,
                autoLockTitle = uiState.autoLockOption.formatShort(),
                onToggleRequest = onToggleRequest,
                onAutoLockClick = onAutoLockClick,
            )
            Description()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Suppress("ModifierMissing")
private fun CalculatorModeAppCloseWarning(
    pendingToggle: Boolean?,
    disablePushNotifications: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Boolean, Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    pendingToggle?.let { enabled ->
        AppCloseWarningBottomSheet(
            sheetState = sheetState,
            onDismiss = onDismiss,
            onConfirm = {
                scope.launch { sheetState.hide() }.invokeOnCompletion {
                    onConfirm(enabled, enabled && disablePushNotifications)
                }
            },
        )
    }
}

@Composable
private fun SettingsSection(
    isEnabled: Boolean,
    autoLockTitle: String,
    onToggleRequest: (Boolean) -> Unit,
    onAutoLockClick: () -> Unit,
) {
    CellUniversalLawrenceSection(
        listOf(
            {
                RowUniversal(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Icon(
                        modifier = Modifier.size(24.dp),
                        painter = painterResource(Res.drawable.ic_calculator),
                        contentDescription = null,
                        tint = ComposeAppTheme.colors.iconSecondary,
                    )
                    body_leah(
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp),
                        text = stringResource(Res.string.calculator_mode),
                        maxLines = 1,
                    )
                    Spacer(Modifier.weight(1f))
                    HsSwitch(
                        checked = isEnabled,
                        onCheckedChange = onToggleRequest,
                    )
                }
            },
            {
                HsSettingCell(
                    title = Res.string.calculator_auto_lock_title,
                    icon = Res.drawable.ic_lock_20,
                    value = autoLockTitle,
                    onClick = onAutoLockClick,
                )
            }
        )
    )
}

@Composable
private fun Description() {
    Column(modifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp)) {
        subhead2_grey(text = stringResource(Res.string.calculator_pin_settings_intro))
        VSpacer(12.dp)
        subhead2_grey(text = stringResource(Res.string.calculator_pin_settings_unlock_methods_title))
        BulletItem(stringResource(Res.string.calculator_pin_settings_unlock_method_pin))
        BulletItem(stringResource(Res.string.calculator_pin_settings_unlock_method_expression))
        BulletItem(stringResource(Res.string.calculator_pin_settings_leading_zeros))
        VSpacer(12.dp)
        subhead2_grey(text = stringResource(Res.string.calculator_pin_settings_throttle_invisible))
        VSpacer(12.dp)
        subhead2_grey(text = stringResource(Res.string.calculator_pin_settings_outro))
    }
}

@Composable
private fun BulletItem(text: String) {
    Row {
        subhead2_grey(text = "•  ")
        subhead2_grey(text = text, modifier = Modifier.weight(1f))
    }
}

@Preview(showBackground = true)
@Composable
@Suppress("UnusedPrivateMember")
private fun CalculatorPinSettingsScreenPreview() {
    ComposeAppTheme {
        CalculatorPinSettingsScreen(
            uiState = CalculatorPinSettingsUiState(
                isEnabled = true,
                autoLockOption = CalculatorAutoLockOption.DEFAULT,
                pushNotificationsEnabled = true,
            ),
            onToggleCalculator = { _, _ -> },
            onAutoLockClick = {},
            onClose = {},
        )
    }
}

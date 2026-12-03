package cash.p.terminal.shared.desktop.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.rememberPremiumAction
import cash.p.terminal.feature.wallet.rememberSecretAction
import cash.p.terminal.modules.pin.SetDuressPinIntroPage
import cash.p.terminal.modules.settings.advancedsecurity.HiddenWalletTermsPage
import cash.p.terminal.modules.settings.security.tor.SecurityTorSettingsViewModel
import cash.p.terminal.modules.settings.security.ui.TorBlock
import cash.p.terminal.modules.settings.security.autolock.AutoLockInterval
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.PageResumeEffect
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Appearance_BalanceAutoHide
import cash.p.terminal.resources.Appearance_BalanceAutoHide_Description
import cash.p.terminal.resources.AdvancedSecurity_CreateHiddenWallet
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SettingsSecurity_DuressPinDescription
import cash.p.terminal.resources.Settings_AutoLock
import cash.p.terminal.resources.Settings_SecurityCenter
import cash.p.terminal.resources.desktop_change_password_title
import cash.p.terminal.resources.desktop_duress_password_disable
import cash.p.terminal.resources.desktop_duress_password_edit
import cash.p.terminal.resources.desktop_duress_password_set
import cash.p.terminal.resources.desktop_restart_manually
import cash.p.terminal.resources.desktop_security_lock_now
import cash.p.terminal.resources.desktop_transfer_password
import cash.p.terminal.resources.desktop_transfer_password_description
import cash.p.terminal.resources.ic_arrow_right
import cash.p.terminal.resources.ic_delete_20
import cash.p.terminal.resources.ic_switch_wallet_24
import cash.p.terminal.shared.desktop.lock.ChangePasswordPage
import cash.p.terminal.shared.desktop.lock.EditDuressPasswordPage
import cash.p.terminal.shared.desktop.lock.RestartManuallyDialog
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.HsSettingCell
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.SectionUniversalLawrence
import cash.p.terminal.ui_compose.components.SwitchWithText
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_brand
import cash.p.terminal.ui_compose.components.body_lucian
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.feature.wallet.SecretActionAuthorizer
import cash.p.terminal.modules.settings.displaytransactions.DisplayTransactionsPage
import cash.p.terminal.modules.settings.security.ui.TransactionAutoHideBlock
import cash.p.terminal.modules.settings.security.ui.TransactionAutoHideTexts
import cash.p.terminal.resources.desktop_transactions_hide_delete_password
import cash.p.terminal.resources.desktop_transactions_hide_description
import cash.p.terminal.resources.desktop_transactions_hide_edit_password
import cash.p.terminal.resources.desktop_transactions_hide_set_password
import cash.p.terminal.shared.desktop.lock.TransactionsHidePasswordPage
import cash.p.terminal.wallet.managers.TransactionDisplayLevel
import cash.p.terminal.wallet.managers.TransactionHiddenState
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import cash.p.terminal.shared.desktop.lock.rememberEnsurePasswordSet
import cash.p.terminal.shared.desktop.lock.rememberEnsurePasswordSetToggle
import cash.p.terminal.resources.desktop_set_password_title

class DesktopSecurityPage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel: DesktopSecurityViewModel = koinViewModel()
        val duressViewModel: DesktopDuressSectionViewModel = koinViewModel()
        val torViewModel: SecurityTorSettingsViewModel = koinViewModel()
        LaunchedEffect(torViewModel.restartApp) {
            if (torViewModel.restartApp) {
                torViewModel.appRestarted()
                viewModel.restartApp()
            }
        }
        if (viewModel.uiState.restartManually) {
            RestartManuallyDialog(listOf(Res.string.desktop_restart_manually), viewModel::onRestartManuallyConfirmed)
        }
        val manageDuress = navigation.rememberSecretAction<Boolean> { duressSet ->
            navigation.slideFromRight(if (duressSet) EditDuressPasswordPage() else SetDuressPinIntroPage())
        }
        val openDuress = navigation.rememberEnsurePasswordSet(
            action = { navigation.slideFromRight(SetDuressPinIntroPage()) },
            authorized = { manageDuress(duressViewModel.uiState.set) },
        )
        val disableDuress = navigation.rememberSecretAction(duressViewModel::onDisableClick)
        val openHiddenWalletTerms = navigation.rememberPremiumAction(
            navigation.rememberEnsurePasswordSet({ navigation.slideFromRight(HiddenWalletTermsPage()) })
        )
        val transactionsHideActions = rememberTransactionsHideActions(navigation, viewModel)
        // The interval and the duress state are changed on other pages, so they are re-read when this one comes back.
        PageResumeEffect(
            onResume = {
                viewModel.onResume()
                duressViewModel.onResume()
            },
            onPause = {},
        )
        DesktopSecurityContent(
            uiState = viewModel.uiState,
            duressState = duressViewModel.uiState,
            actions = DesktopSecurityActions(
                onBalanceAutoHideChange = viewModel::onBalanceAutoHideChange,
                transactionsHide = transactionsHideActions,
                onTransferPasswordChange =
                    navigation.rememberEnsurePasswordSetToggle(viewModel::onTransferPasswordChange),
                onAutoLockClick = { navigation.slideFromRight(DesktopAutoLockIntervalsPage()) },
                onChangePasswordClick = { navigation.slideFromRight(ChangePasswordPage()) },
                onLockClick = viewModel::onLockClick,
                onDuressManageClick = openDuress,
                onDuressDisableClick = disableDuress,
                onHiddenWalletClick = openHiddenWalletTerms,
            ),
            torSection = { TorBlock(torViewModel, navigation) },
            onBack = navigation::navigateUpSafely,
        )
    }
}

/** As Android: only turning auto-hide on, and setting the first separate password, skip its own check. */
@Composable
private fun rememberTransactionsHideActions(
    navigation: HSNavigation,
    viewModel: DesktopSecurityViewModel,
): TransactionsHideActions {
    val authorizer = koinInject<SecretActionAuthorizer>()
    val disable = authorizer.rememberHiddenTransactionsAuthorization(navigation) {
        viewModel.onTransactionAutoHideChange(false)
    }
    val openDisplay = authorizer.rememberHiddenTransactionsAuthorization(navigation) {
        navigation.slideFromRight(DisplayTransactionsPage())
    }
    val openPasswordPage = { navigation.slideFromRight(TransactionsHidePasswordPage()) }
    val setPassword = navigation.rememberEnsurePasswordSet(
        action = openPasswordPage,
        authorized = navigation.rememberSecretAction(openPasswordPage),
    )
    val enable = navigation.rememberEnsurePasswordSet({ viewModel.onTransactionAutoHideChange(true) })
    val editPassword = authorizer.rememberHiddenTransactionsAuthorization(navigation) {
        navigation.slideFromRight(TransactionsHidePasswordPage())
    }
    val deletePassword =
        authorizer.rememberHiddenTransactionsAuthorization(navigation, viewModel::onDeleteSeparatePassword)
    return TransactionsHideActions(
        onEnabledChange = { enabled -> if (enabled) enable() else disable() },
        onDisplayClick = openDisplay,
        onPasswordClick = { if (viewModel.uiState.separatePasswordExists) editPassword() else setPassword() },
        onDeletePasswordClick = deletePassword,
    )
}

internal class TransactionsHideActions(
    val onEnabledChange: (Boolean) -> Unit,
    val onDisplayClick: () -> Unit,
    val onPasswordClick: () -> Unit,
    val onDeletePasswordClick: () -> Unit,
)

internal class DesktopSecurityActions(
    val onBalanceAutoHideChange: (Boolean) -> Unit,
    val transactionsHide: TransactionsHideActions,
    val onTransferPasswordChange: (Boolean) -> Unit,
    val onAutoLockClick: () -> Unit,
    val onChangePasswordClick: () -> Unit,
    val onLockClick: () -> Unit,
    val onDuressManageClick: () -> Unit,
    val onDuressDisableClick: () -> Unit,
    val onHiddenWalletClick: () -> Unit,
)

@Composable
internal fun DesktopSecurityContent(
    uiState: DesktopSecurityUiState,
    duressState: DuressSectionUiState,
    actions: DesktopSecurityActions,
    torSection: @Composable () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.Settings_SecurityCenter),
                navigationIcon = { HsBackButton(onClick = onBack) },
            )
        }
    ) { paddingValues ->
        Column(modifier = Modifier.padding(paddingValues).verticalScroll(rememberScrollState())) {
            VSpacer(12.dp)
            AccessSection(uiState, actions)
            VSpacer(32.dp)
            SwitchSection(
                title = stringResource(Res.string.Appearance_BalanceAutoHide),
                description = stringResource(Res.string.Appearance_BalanceAutoHide_Description),
                checked = uiState.balanceAutoHideEnabled,
                onCheckedChange = actions.onBalanceAutoHideChange,
            )
            VSpacer(20.dp)
            TransactionAutoHideBlock(
                transactionAutoHideEnabled = uiState.transactionAutoHideEnabled,
                displayLevel = uiState.displayLevel,
                transactionAutoHideSeparatePinExists = uiState.separatePasswordExists,
                onTransactionAutoHideEnabledChange = actions.transactionsHide.onEnabledChange,
                onPinClick = actions.transactionsHide.onPasswordClick,
                onDisablePinClick = actions.transactionsHide.onDeletePasswordClick,
                onChangeDisplayClick = actions.transactionsHide.onDisplayClick,
                texts = DESKTOP_TRANSACTION_AUTO_HIDE_TEXTS,
            )
            SwitchSection(
                title = stringResource(Res.string.desktop_transfer_password),
                description = stringResource(Res.string.desktop_transfer_password_description),
                checked = uiState.transferPasswordEnabled,
                onCheckedChange = actions.onTransferPasswordChange,
            )
            VSpacer(20.dp)
            torSection()
            if (duressState.available) {
                VSpacer(20.dp)
                DuressSection(duressState.set, actions.onDuressManageClick, actions.onDuressDisableClick)
            }
            VSpacer(20.dp)
            CellUniversalLawrenceSection {
                HsSettingCell(
                    title = stringResource(Res.string.AdvancedSecurity_CreateHiddenWallet),
                    arrowPainter = painterResource(Res.drawable.ic_arrow_right),
                    onClick = actions.onHiddenWalletClick,
                )
            }
            VSpacer(24.dp)
        }
    }
}

private val DESKTOP_TRANSACTION_AUTO_HIDE_TEXTS = TransactionAutoHideTexts(
    setCode = Res.string.desktop_transactions_hide_set_password,
    editCode = Res.string.desktop_transactions_hide_edit_password,
    deleteCode = Res.string.desktop_transactions_hide_delete_password,
    description = Res.string.desktop_transactions_hide_description,
)

@Composable
private fun AccessSection(uiState: DesktopSecurityUiState, actions: DesktopSecurityActions) {
    CellUniversalLawrenceSection(
        buildList<@Composable () -> Unit> {
            if (!uiState.passwordEmpty) {
                add {
                    HsSettingCell(
                        title = stringResource(Res.string.Settings_AutoLock),
                        arrowPainter = painterResource(Res.drawable.ic_arrow_right),
                        value = stringResource(uiState.autoLockInterval.title),
                        onClick = actions.onAutoLockClick,
                    )
                }
            }
            add {
                HsSettingCell(
                    title = stringResource(
                        if (uiState.passwordEmpty) {
                            Res.string.desktop_set_password_title
                        } else {
                            Res.string.desktop_change_password_title
                        }
                    ),
                    arrowPainter = painterResource(Res.drawable.ic_arrow_right),
                    onClick = actions.onChangePasswordClick,
                )
            }
            if (!uiState.passwordEmpty) {
                add {
                    HsSettingCell(
                        title = stringResource(Res.string.desktop_security_lock_now),
                        arrowPainter = null,
                        onClick = actions.onLockClick,
                    )
                }
            }
        }
    )
}

@Composable
private fun DuressSection(set: Boolean, onManageClick: () -> Unit, onDisableClick: () -> Unit) {
    CellUniversalLawrenceSection(
        buildList<@Composable () -> Unit> {
            add {
                DuressCell(Res.drawable.ic_switch_wallet_24, ComposeAppTheme.colors.brandDefault, onManageClick) {
                    body_brand(
                        text = stringResource(
                            if (set) Res.string.desktop_duress_password_edit else Res.string.desktop_duress_password_set
                        )
                    )
                }
            }
            if (set) {
                add {
                    DuressCell(Res.drawable.ic_delete_20, ComposeAppTheme.colors.statusError, onDisableClick) {
                        body_lucian(text = stringResource(Res.string.desktop_duress_password_disable))
                    }
                }
            }
        }
    )
    InfoText(text = stringResource(Res.string.SettingsSecurity_DuressPinDescription))
}

@Composable
private fun DuressCell(
    icon: DrawableResource,
    tint: Color,
    onClick: () -> Unit,
    title: @Composable () -> Unit,
) {
    RowUniversal(modifier = Modifier.padding(horizontal = 16.dp), onClick = onClick) {
        Icon(
            painter = painterResource(icon),
            tint = tint,
            modifier = Modifier.size(24.dp),
            contentDescription = null,
        )
        HSpacer(16.dp)
        title()
    }
}

@Composable
private fun SwitchSection(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    SectionUniversalLawrence {
        SwitchWithText(
            text = title,
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
    InfoText(text = description)
}

@Composable
private fun DesktopSecurityContentPreview(passwordEmpty: Boolean) {
    ComposeAppTheme {
        DesktopSecurityContent(
            uiState = DesktopSecurityUiState(
                autoLockInterval = AutoLockInterval.AFTER_1_MIN,
                balanceAutoHideEnabled = true,
                transferPasswordEnabled = false,
                transactionHidden = TransactionHiddenState(
                    transactionHidden = true,
                    transactionHideEnabled = true,
                    transactionDisplayLevel = TransactionDisplayLevel.LAST_2_TRANSACTIONS,
                    transactionAutoHidePinExists = !passwordEmpty,
                ),
                passwordEmpty = passwordEmpty,
            ),
            duressState = DuressSectionUiState(available = true, set = !passwordEmpty),
            actions = DesktopSecurityActions({}, TransactionsHideActions({}, {}, {}, {}), {}, {}, {}, {}, {}, {}, {}),
            torSection = {},
            onBack = {},
        )
    }
}

@Preview
@Composable
private fun DesktopSecurityContentWithPasswordPreview() = DesktopSecurityContentPreview(passwordEmpty = false)

@Preview
@Composable
private fun DesktopSecurityContentWithoutPasswordPreview() = DesktopSecurityContentPreview(passwordEmpty = true)

package cash.p.terminal.modules.settings.main

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.R
import cash.p.terminal.core.managers.RateAppManager
import cash.p.terminal.feature.miniapp.ui.miniapp.MiniAppPage
import cash.p.terminal.modules.backuplocal.fullbackup.BackupManagerPage
import cash.p.terminal.modules.basecurrency.BaseCurrencySettingsPage
import cash.p.terminal.modules.blockchainsettings.BlockchainSettingsPage
import cash.p.terminal.modules.contacts.ContactsPage
import cash.p.terminal.modules.contacts.Mode
import cash.p.terminal.modules.manageaccount.dialogs.BackupRequiredSheet
import cash.p.terminal.modules.manageaccounts.ManageAccountsModule
import cash.p.terminal.modules.manageaccounts.ManageAccountsPage
import cash.p.terminal.modules.multiswap.providersettings.SwapProvidersSettingsPage
import cash.p.terminal.modules.premium.PremiumPage
import cash.p.terminal.modules.premium.settings.PremiumSettingsPage
import cash.p.terminal.modules.send.offline.OfflineBroadcastPage
import cash.p.terminal.modules.send.offline.rememberImportTransactionFile
import cash.p.terminal.modules.settings.about.AboutPage
import cash.p.terminal.modules.settings.about.ContactOptionsSheet
import cash.p.terminal.modules.settings.addresschecker.AddressCheckerPage
import cash.p.terminal.modules.settings.advancedsecurity.AdvancedSecurityPage
import cash.p.terminal.modules.settings.appearance.AppearancePage
import cash.p.terminal.modules.settings.donate.DonateTokenSelectPage
import cash.p.terminal.modules.settings.language.LanguageSettingsPage
import cash.p.terminal.modules.settings.security.SecuritySettingsPage
import cash.p.terminal.modules.softwareupdate.SoftwareUpdatePage
import cash.p.terminal.modules.tonconnect.TonConnectMainPage
import cash.p.terminal.modules.walletconnect.AccountTypeNotSupportedSheet
import cash.p.terminal.modules.walletconnect.WCErrorNoAccountSheet
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.list.WCListPage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.PageResumeEffect
import cash.p.terminal.navigation.QrScannerLauncher
import cash.p.terminal.navigation.rememberQrScannerLauncher
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SettingsShare_Text
import cash.p.terminal.resources.SettingsShare_Title
import cash.p.terminal.resources.Settings_Title
import cash.p.terminal.resources.TonConnect_Title
import cash.p.terminal.resources.WalletConnect_Error_NeedBackup
import cash.p.terminal.resources.WalletConnect_Title
import cash.p.terminal.resources.ic_arrow_right
import cash.p.terminal.resources.offline_broadcast_title
import cash.p.terminal.shared.settings.SettingsAction
import cash.p.terminal.shared.settings.SettingsContent
import cash.p.terminal.shared.settings.appShareText
import cash.p.terminal.ui.helpers.LinkHelper
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.CellSingleLineLawrenceSection
import cash.p.terminal.ui_compose.components.HsSettingCell as SharedHsSettingCell
import cash.p.terminal.ui_compose.components.LocalExternalActivityGuard
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.ExternalActivityGuard
import io.horizontalsystems.core.Translator
import org.jetbrains.compose.resources.painterResource as composePainterResource
import org.jetbrains.compose.resources.stringResource as composeStringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

internal val LOCKED_WALLET_SETTINGS_ACTIONS: Set<SettingsAction> = setOf(
    SettingsAction.Donate,
    SettingsAction.AboutPremium,
    SettingsAction.MiniApp,
    SettingsAction.WalletConnect,
    SettingsAction.TonConnect,
    SettingsAction.OfflineBroadcast,
    SettingsAction.ImportTransactionFile,
)

private val slideFromRightDestinations: Map<SettingsAction, () -> HSPage> = mapOf(
    SettingsAction.ManageWallets to { ManageAccountsPage(ManageAccountsModule.Mode.Manage) },
    SettingsAction.Contacts to { ContactsPage(ContactsPage.Input(Mode.Full)) },
    SettingsAction.Donate to ::DonateTokenSelectPage,
    SettingsAction.MiniApp to ::MiniAppPage,
    SettingsAction.BlockchainSettings to ::BlockchainSettingsPage,
    SettingsAction.BackupManager to ::BackupManagerPage,
    SettingsAction.SecurityCenter to ::SecuritySettingsPage,
    SettingsAction.Appearance to ::AppearancePage,
    SettingsAction.BaseCurrency to ::BaseCurrencySettingsPage,
    SettingsAction.Language to ::LanguageSettingsPage,
    SettingsAction.AddressChecker to ::AddressCheckerPage,
    SettingsAction.SwapProviders to ::SwapProvidersSettingsPage,
    SettingsAction.PremiumSettings to ::PremiumSettingsPage,
    SettingsAction.AdvancedSecurity to ::AdvancedSecurityPage,
    SettingsAction.SoftwareUpdate to ::SoftwareUpdatePage,
    SettingsAction.AboutApp to ::AboutPage,
)

private val slideFromBottomDestinations: Map<SettingsAction, () -> HSPage> = mapOf(
    SettingsAction.AboutPremium to { PremiumPage(null) },
    SettingsAction.Contact to { ContactOptionsSheet(null) },
)

internal data class SettingsActionContext(
    val navigation: HSNavigation,
    val offlineBroadcastScanner: QrScannerLauncher,
    val isActiveAccountLocked: Boolean,
    val walletConnectSupportState: WCManager.SupportState,
    val currentAccountSupportsTonConnect: Boolean,
    val appWebPageLink: String,
    val companyWebPage: String,
    val context: Context,
    val rawTxScanTitle: String,
    val walletConnectTitle: String,
    val tonConnectTitle: String,
    val importTransactionFile: () -> Unit,
    val onRequireUnlockedWallet: () -> Unit,
    val externalActivityGuard: ExternalActivityGuard? = null,
)

@Composable
fun SettingsScreen(
    navigation: HSNavigation,
    paddingValues: PaddingValues,
    onRequireUnlockedWallet: () -> Unit = {},
    viewModel: MainSettingsViewModel = koinViewModel(),
) {
    PageResumeEffect(onResume = viewModel::refresh, onPause = {})
    val context = LocalContext.current
    val externalActivityGuard = LocalExternalActivityGuard.current
    val rawTxScanTitle = composeStringResource(Res.string.offline_broadcast_title)
    val walletConnectTitle = composeStringResource(Res.string.WalletConnect_Title)
    val tonConnectTitle = composeStringResource(Res.string.TonConnect_Title)
    val offlineBroadcastScanner = navigation.rememberQrScannerLauncher(koinInject()) { scannedText ->
        if (viewModel.isActiveAccountLocked) {
            onRequireUnlockedWallet()
            return@rememberQrScannerLauncher
        }
        navigation.slideFromRight(OfflineBroadcastPage(OfflineBroadcastPage.Input(initialInput = scannedText)))
    }
    val importTransactionFile = rememberImportTransactionFile(navigation)

    Surface(color = ComposeAppTheme.colors.backgroundBase) {
        Column {
            AppBar(composeStringResource(Res.string.Settings_Title))
            SettingsContent(
                uiState = viewModel.uiState,
                appVersion = viewModel.appVersion,
                onAction = { action ->
                    val actionContext = SettingsActionContext(
                        navigation = navigation,
                        offlineBroadcastScanner = offlineBroadcastScanner,
                        isActiveAccountLocked = viewModel.isActiveAccountLocked,
                        walletConnectSupportState = viewModel.walletConnectSupportState,
                        currentAccountSupportsTonConnect = viewModel.currentAccountSupportsTonConnect,
                        appWebPageLink = viewModel.uiState.appWebPageLink,
                        companyWebPage = viewModel.companyWebPage,
                        context = context,
                        rawTxScanTitle = rawTxScanTitle,
                        walletConnectTitle = walletConnectTitle,
                        tonConnectTitle = tonConnectTitle,
                        importTransactionFile = importTransactionFile,
                        onRequireUnlockedWallet = onRequireUnlockedWallet,
                        externalActivityGuard = externalActivityGuard,
                    )
                    handleSettingsAction(action, actionContext)
                },
                alertPainter = settingsAlertPainter(),
                modifier = Modifier.padding(bottom = paddingValues.calculateBottomPadding()),
            )
        }
    }
}

internal fun handleSettingsAction(
    action: SettingsAction,
    actionContext: SettingsActionContext,
) {
    if (actionContext.isActiveAccountLocked && action in LOCKED_WALLET_SETTINGS_ACTIONS) {
        actionContext.onRequireUnlockedWallet()
        return
    }

    slideFromRightDestinations[action]?.let { destination ->
        actionContext.navigation.slideFromRight(destination())
        return
    }

    slideFromBottomDestinations[action]?.let { destination ->
        actionContext.navigation.slideFromBottom(destination())
        return
    }

    when (action) {
        SettingsAction.WalletConnect -> openWalletConnect(
            actionContext.navigation,
            actionContext.walletConnectSupportState,
            actionContext.walletConnectTitle,
            actionContext.onRequireUnlockedWallet,
        )
        SettingsAction.TonConnect -> openTonConnect(
            actionContext.navigation,
            actionContext.currentAccountSupportsTonConnect,
            actionContext.tonConnectTitle,
        )
        SettingsAction.OfflineBroadcast ->
            actionContext.offlineBroadcastScanner.open(actionContext.rawTxScanTitle, showPasteButton = true)
        SettingsAction.ImportTransactionFile -> actionContext.importTransactionFile()
        SettingsAction.RateApp -> RateAppManager.openPlayMarket(actionContext.context)
        SettingsAction.ShareApp -> shareAppLink(
            actionContext.appWebPageLink,
            actionContext.context,
            actionContext.externalActivityGuard,
        )
        SettingsAction.CompanyWebsite ->
            LinkHelper.openLinkInAppBrowser(actionContext.context, actionContext.companyWebPage)
        else -> Unit
    }
}

private fun openWalletConnect(
    navigation: HSNavigation,
    supportState: WCManager.SupportState,
    walletConnectTitle: String,
    onRequireUnlockedWallet: () -> Unit,
) {
    when (supportState) {
        WCManager.SupportState.Supported -> navigation.slideFromRight(WCListPage(null))
        WCManager.SupportState.NotSupportedDueToNoActiveAccount -> {
            navigation.slideFromBottom(WCErrorNoAccountSheet())
        }
        WCManager.SupportState.NotSupportedDueToLockedHardwareCard -> {
            onRequireUnlockedWallet()
        }
        is WCManager.SupportState.NotSupportedDueToNonBackedUpAccount -> {
            val text = Translator.getString(Res.string.WalletConnect_Error_NeedBackup)
            navigation.slideFromBottom(
                BackupRequiredSheet(BackupRequiredSheet.Input(supportState.account, text))
            )
        }
        is WCManager.SupportState.NotSupported -> navigation.slideFromBottom(
            AccountTypeNotSupportedSheet(
                AccountTypeNotSupportedSheet.Input(
                    iconResId = R.drawable.ic_wallet_connect_24,
                    titleResId = R.string.WalletConnect_Title,
                    connectionLabel = walletConnectTitle,
                )
            )
        )
    }
}

private fun openTonConnect(
    navigation: HSNavigation,
    supported: Boolean,
    tonConnectTitle: String,
) {
    if (supported) {
        navigation.slideFromRight(TonConnectMainPage(null))
    } else {
        navigation.slideFromBottom(
            AccountTypeNotSupportedSheet(
                AccountTypeNotSupportedSheet.Input(
                    iconResId = R.drawable.ic_ton_connect_24,
                    titleResId = R.string.TonConnect_Title,
                    connectionLabel = tonConnectTitle,
                )
            )
        )
    }
}

@Composable
fun HsSettingCell(
    @StringRes title: Int,
    @DrawableRes icon: Int? = null,
    iconTint: Color? = null,
    value: String? = null,
    counterBadge: String? = null,
    newBadgeText: String? = null,
    showAlert: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    SharedHsSettingCell(
        title = stringResource(title),
        arrowPainter = if (onClick == null) null else composePainterResource(Res.drawable.ic_arrow_right),
        leadingPainter = icon?.let { painterResource(it) },
        iconTint = iconTint,
        value = value,
        counterBadge = counterBadge,
        newBadgeText = newBadgeText,
        alertPainter = if (showAlert) settingsAlertPainter() else null,
        onClick = onClick,
    )
}

private fun shareAppLink(
    appLink: String,
    context: Context,
    externalActivityGuard: ExternalActivityGuard?,
) {
    val shareMessage = appShareText(Translator.getString(Res.string.SettingsShare_Text), appLink)
    val shareIntent = Intent(Intent.ACTION_SEND)
    shareIntent.type = "text/plain"
    shareIntent.putExtra(Intent.EXTRA_TEXT, shareMessage)
    val chooser = Intent.createChooser(
        shareIntent,
        Translator.getString(Res.string.SettingsShare_Title)
    )
    if (externalActivityGuard != null) {
        externalActivityGuard.runExternalActivity { context.startActivity(chooser) }
    } else {
        context.startActivity(chooser)
    }
}

@Preview
@Composable
private fun previewSettingsScreen() {
    cash.p.terminal.ui_compose.theme.ComposeAppTheme {
        Column {
            CellSingleLineLawrenceSection(
                listOf({
                    HsSettingCell(
                        R.string.Settings_Faq,
                        R.drawable.ic_faq_20,
                        showAlert = true,
                        onClick = { }
                    )
                }, {
                    HsSettingCell(
                        R.string.Guides_Title,
                        R.drawable.ic_academy_20,
                        onClick = { }
                    )
                })
            )

            Spacer(Modifier.height(32.dp))

            CellSingleLineLawrenceSection(
                listOf {
                    HsSettingCell(
                        R.string.Settings_WalletConnect,
                        R.drawable.ic_wallet_connect_20,
                        counterBadge = "13",
                        onClick = { }
                    )
                }
            )
        }
    }
}

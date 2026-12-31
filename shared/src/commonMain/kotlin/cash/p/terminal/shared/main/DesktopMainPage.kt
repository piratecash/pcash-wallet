package cash.p.terminal.shared.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.core.AppearanceSettingsStore
import cash.p.terminal.core.IBackupManager
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.core.ITermsManager
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.managers.AppVersionManager
import cash.p.terminal.core.managers.MarketsTabVisibility
import cash.p.terminal.core.managers.ReleaseNotesManager
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.feature.wallet.SecretActionAuthorizer
import cash.p.terminal.entities.LaunchPage
import cash.p.terminal.modules.backuplocal.fullbackup.BackupManagerPage
import cash.p.terminal.modules.balance.ui.BalanceScreen
import cash.p.terminal.modules.basecurrency.BaseCurrencySettingsPage
import cash.p.terminal.modules.blockchainsettings.BlockchainSettingsPage
import cash.p.terminal.modules.contacts.ContactsPage
import cash.p.terminal.modules.multiswap.providersettings.SwapProvidersSettingsPage
import cash.p.terminal.modules.contacts.Mode
import cash.p.terminal.modules.manageaccounts.ManageAccountsModule
import cash.p.terminal.modules.manageaccounts.ManageAccountsPage
import cash.p.terminal.modules.market.MarketScreen
import cash.p.terminal.modules.premium.PremiumPage
import cash.p.terminal.modules.releasenotes.ReleaseNotesPage
import cash.p.terminal.modules.premium.settings.PremiumSettingsPage
import cash.p.terminal.modules.send.offline.OfflineBroadcastInputPage
import cash.p.terminal.modules.send.offline.rememberImportTransactionFile
import cash.p.terminal.modules.settings.addresschecker.AddressCheckerPage
import cash.p.terminal.modules.settings.appearance.AppearancePage
import cash.p.terminal.modules.settings.donate.DonateTokenSelectPage
import cash.p.terminal.modules.settings.privacy.AskCrashConsentOnce
import cash.p.terminal.modules.softwareupdate.AppUpdateChecker
import cash.p.terminal.modules.softwareupdate.SoftwareUpdatePage
import cash.p.terminal.modules.tonconnect.TonConnectMainPage
import cash.p.terminal.modules.transactions.TransactionsScreen
import cash.p.terminal.modules.transactions.TransactionsViewModel
import cash.p.terminal.modules.walletconnect.WalletConnectCounters
import cash.p.terminal.modules.walletconnect.WalletConnectEntry
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import cash.p.terminal.resources.Hud_Text_Copied
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SettingsShare_Text
import cash.p.terminal.shared.settings.MainSettingUiState
import cash.p.terminal.shared.settings.SettingsAction
import cash.p.terminal.shared.settings.SettingsContent
import cash.p.terminal.modules.settings.about.AboutPage
import cash.p.terminal.modules.settings.about.ContactOptionsSheet
import cash.p.terminal.modules.settings.main.settingsAlertPainter
import cash.p.terminal.shared.settings.appShareText
import cash.p.terminal.shared.settings.SettingsPages
import cash.p.terminal.shared.settings.currentLanguageName
import cash.p.terminal.shared.settings.walletConnectCounter
import cash.p.terminal.ui_compose.components.ConnectionStatusView
import cash.p.terminal.ui_compose.components.LocalHudMessenger
import cash.p.terminal.ui_compose.components.LocalUrlOpener
import cash.p.terminal.ui_compose.components.UrlOpener
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.IAccountManager
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.ILanguageManager
import io.horizontalsystems.core.ISystemInfoManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

/** Screens that exist only on Android; the rows would be dead taps here. */
private val DESKTOP_HIDDEN_SETTINGS = setOf(
    SettingsAction.MiniApp,
    SettingsAction.RateApp,
)

/**
 * Root of the desktop back stack: the main tabs; pages opened from them stack above it.
 * The page lives as long as its back stack, so the chosen tab survives a lock without saved state.
 */
// Draws the connection panel itself, above the bottom navigation, as the Android main page does
class DesktopMainPage : HSPage(showConnectionPanel = false) {

    private val launchTab by lazy {
        val appearanceStore = getKoinInstance<AppearanceSettingsStore>()
        launchDestination(
            launchPage = appearanceStore.launchPage ?: LaunchPage.Auto,
            marketsTabEnabled = getKoinInstance<MarketsTabVisibility>().isVisible,
            lastTab = getKoinInstance<MainTabStorage>().mainTab ?: MainDestination.Balance,
        )
    }
    private var chosenTab by mutableStateOf<MainDestination?>(null)
    private var transactionsLeaves by mutableIntStateOf(0)
    private var handledTransactionsLeaves = 0
    private val balanceRefreshRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    val selectedTab: MainDestination
        get() = chosenTab ?: launchTab

    fun selectTab(destination: MainDestination) {
        rememberedMainTab(destination)?.let { getKoinInstance<MainTabStorage>().mainTab = it }
        if (selectedTab == MainDestination.Transactions && destination != MainDestination.Transactions) {
            transactionsLeaves++
        }
        chosenTab = destination
    }

    fun refreshBalance() {
        balanceRefreshRequests.tryEmit(Unit)
    }

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val marketsTabVisibility = koinInject<MarketsTabVisibility>()
        val marketsTabEnabled by marketsTabVisibility.isVisibleFlow
            .collectAsStateWithLifecycle(marketsTabVisibility.isVisible)
        val destinations = remember(marketsTabEnabled) {
            MainDestination.entries.filter { it != MainDestination.Market || marketsTabEnabled }
        }
        val selectedDestination = shownTab(selectedTab, marketsTabEnabled)
        val transactionsViewModel = rememberMainPageTransactionsViewModel(navigation)
        // Kept on the page, so a leave followed by a lock before this runs is still applied on unlock.
        LaunchedEffect(transactionsLeaves) {
            if (transactionsLeaves != handledTransactionsLeaves) {
                transactionsViewModel.onLeave()
                handledTransactionsLeaves = transactionsLeaves
            }
        }
        LaunchedEffect(selectedDestination) {
            if (selectedDestination != MainDestination.Transactions) transactionsViewModel.showAllTransactions(false)
        }
        val settingsAlert = rememberSettingsAlert()
        ShowReleaseNotesAfterUpdate(navigation)
        AskCrashConsentOnce(navigation, mainPageOpen = navigation.lastOrNull() === this)
        MainNavigation(
            destinations = destinations,
            selectedDestination = selectedDestination,
            onDestinationSelect = ::selectTab,
            modifier = Modifier.fillMaxSize(),
            alertDestinations = setOfNotNull(MainDestination.Settings.takeIf { settingsAlert }),
        ) { destination ->
            Column {
                Box(Modifier.weight(1f)) {
                    when (destination) {
                        MainDestination.Balance -> BalancePane(navigation, balanceRefreshRequests)
                        MainDestination.Market -> MarketScreen(navigation, PaddingValues())
                        MainDestination.Transactions -> TransactionsPane(navigation)
                        MainDestination.Settings -> SettingsPane(navigation)
                    }
                }
                ConnectionStatusView()
            }
        }
    }
}

/** The tab on screen: a hidden Markets tab falls back to Balance. */
fun shownTab(selected: MainDestination, marketsTabEnabled: Boolean): MainDestination =
    if (selected == MainDestination.Market && !marketsTabEnabled) MainDestination.Balance else selected

/** Composed only while unlocked; the back stack outlives a lock, so an already open page is not pushed again. */
@Composable
private fun ShowReleaseNotesAfterUpdate(navigation: HSNavigation) {
    val releaseNotesManager = koinInject<ReleaseNotesManager>()
    val appVersionManager = koinInject<AppVersionManager>()
    LaunchedEffect(Unit) {
        appVersionManager.storeAppVersion()
        if (navigation.lastOrNull() !is ReleaseNotesPage && releaseNotesManager.shouldShowChangeLog()) {
            navigation.slideFromBottom(ReleaseNotesPage(ReleaseNotesPage.Input(true)))
        }
    }
}

@Composable
private fun BalancePane(navigation: HSNavigation, refreshRequests: Flow<Unit>) {
    BalanceScreen(navigation = navigation, paddingValues = PaddingValues(), refreshRequests = refreshRequests)
}

@Composable
private fun TransactionsPane(navigation: HSNavigation) {
    val viewModel = rememberMainPageTransactionsViewModel(navigation)
    val authorizer = koinInject<SecretActionAuthorizer>()
    TransactionsScreen(
        navigation = navigation,
        paddingValues = PaddingValues(),
        viewModel = viewModel,
        onShowAllTransactionsClicked = authorizer.rememberHiddenTransactionsAuthorization(navigation) {
            viewModel.showAllTransactions(true)
        },
        onHiddenCalendarClick = authorizer.rememberHiddenTransactionsAuthorization(navigation) {
            viewModel.showAllTransactions(true)
            viewModel.onCalendarClick()
        },
        onHiddenSearchClick = authorizer.rememberHiddenTransactionsAuthorization(navigation) {
            viewModel.showAllTransactions(true)
            viewModel.onSearchClick()
        },
    )
}

@Composable
private fun rememberMainPageTransactionsViewModel(navigation: HSNavigation): TransactionsViewModel =
    // As Android: owned by the main page, which the transaction info page reads it from.
    koinViewModel<TransactionsViewModel>(
        viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(DesktopMainPage::class)
    )

@Composable
private fun SettingsPane(navigation: HSNavigation) {
    val uiState = rememberSettingsUiState()
    val settingsPages = koinInject<SettingsPages>()
    val appVersion = koinInject<ISystemInfoManager>().appVersionDisplay
    val urlOpener = LocalUrlOpener.current
    val shareApp = rememberShareAppToClipboard(uiState.appWebPageLink)
    val importTransactionFile = rememberImportTransactionFile(navigation)
    val walletConnect = koinInject<WalletConnectEntry>()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ComposeAppTheme.colors.backgroundBase),
    ) {
        Text(
            text = MainDestinationTitle(MainDestination.Settings),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            style = ComposeAppTheme.typography.title3,
            color = ComposeAppTheme.colors.textPrimary,
        )
        SettingsContent(
            uiState = uiState,
            appVersion = appVersion,
            onAction = { action ->
                when (action) {
                    SettingsAction.ManageWallets ->
                        navigation.slideFromRight(ManageAccountsPage(ManageAccountsModule.Mode.Manage))
                    SettingsAction.BackupManager -> navigation.slideFromRight(BackupManagerPage())
                    SettingsAction.BaseCurrency -> navigation.slideFromRight(BaseCurrencySettingsPage())
                    SettingsAction.Language -> navigation.slideFromRight(settingsPages.language())
                    SettingsAction.AboutPremium -> navigation.slideFromBottom(PremiumPage(null))
                    SettingsAction.Appearance -> navigation.slideFromRight(AppearancePage())
                    SettingsAction.BlockchainSettings -> navigation.slideFromRight(BlockchainSettingsPage())
                    SettingsAction.Contacts -> navigation.slideFromRight(ContactsPage(ContactsPage.Input(Mode.Full)))
                    SettingsAction.AddressChecker -> navigation.slideFromRight(AddressCheckerPage())
                    SettingsAction.PremiumSettings -> navigation.slideFromRight(PremiumSettingsPage())
                    SettingsAction.Donate -> navigation.slideFromRight(DonateTokenSelectPage())
                    else -> {
                        navigation.openSecuritySetting(action, settingsPages)
                        navigation.openWalletSetting(action, walletConnect, importTransactionFile)
                        openAboutSetting(action, navigation, urlOpener, shareApp)
                    }
                }
            },
            alertPainter = settingsAlertPainter(),
            hiddenActions = DESKTOP_HIDDEN_SETTINGS,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun HSNavigation.openSecuritySetting(action: SettingsAction, settingsPages: SettingsPages) {
    when (action) {
        SettingsAction.SecurityCenter -> slideFromRight(settingsPages.security())
        SettingsAction.AdvancedSecurity -> slideFromRight(settingsPages.advancedSecurity())
        else -> Unit
    }
}

private fun HSNavigation.openWalletSetting(
    action: SettingsAction,
    walletConnect: WalletConnectEntry,
    importTransactionFile: () -> Unit,
) {
    when (action) {
        SettingsAction.SwapProviders -> slideFromRight(SwapProvidersSettingsPage())
        SettingsAction.WalletConnect -> walletConnect.open(this)
        SettingsAction.TonConnect -> slideFromRight(TonConnectMainPage(null))
        SettingsAction.OfflineBroadcast -> slideFromRight(OfflineBroadcastInputPage())
        SettingsAction.ImportTransactionFile -> importTransactionFile()
        else -> Unit
    }
}

@Composable
private fun rememberShareAppToClipboard(appLink: String): () -> Unit {
    val clipboard = koinInject<IClipboardManager>()
    val hud = LocalHudMessenger.current
    val shareIntro = stringResource(Res.string.SettingsShare_Text)
    val copiedText = stringResource(Res.string.Hud_Text_Copied)
    return {
        clipboard.copyText(appShareText(shareIntro, appLink))
        hud.showSuccess(copiedText)
    }
}

private fun openAboutSetting(
    action: SettingsAction,
    navigation: HSNavigation,
    urlOpener: UrlOpener,
    shareApp: () -> Unit,
) {
    when (action) {
        SettingsAction.SoftwareUpdate -> navigation.slideFromRight(SoftwareUpdatePage())
        SettingsAction.AboutApp -> navigation.slideFromRight(AboutPage())
        SettingsAction.Contact -> navigation.slideFromBottom(ContactOptionsSheet(null))
        SettingsAction.ShareApp -> shareApp()
        SettingsAction.CompanyWebsite -> urlOpener.open(SharedAppConfig.companyWebPageLink)
        else -> Unit
    }
}

@Composable
private fun rememberSettingsAlert(): Boolean {
    val (allBackedUp, hasNonStandardAccount) = rememberBackupState()
    val allTermsAccepted = rememberAllTermsAccepted()
    val updateAvailable = rememberUpdateAvailable()
    return updateAvailable || !allBackedUp || !allTermsAccepted || hasNonStandardAccount
}

@Composable
private fun rememberUpdateAvailable(): Boolean =
    koinInject<AppUpdateChecker>().updateAvailable.collectAsStateWithLifecycle().value

@Composable
private fun rememberAllTermsAccepted(): Boolean {
    val termsManager = koinInject<ITermsManager>()
    return remember(termsManager) {
        termsManager.termsAcceptedSignalFlow.map { termsManager.allTermsAccepted }
    }.collectAsStateWithLifecycle(termsManager.allTermsAccepted).value
}

/** `allBackedUp` to `hasNonStandardAccount`; as Android, both are re-read whenever the accounts change. */
@Composable
private fun rememberBackupState(): Pair<Boolean, Boolean> {
    val backupManager = koinInject<IBackupManager>()
    val accountManager = koinInject<IAccountManager>()
    return remember(backupManager, accountManager) {
        backupManager.allBackedUpFlow.map { backupManager.allBackedUp to accountManager.hasNonStandardAccount }
    }.collectAsStateWithLifecycle(backupManager.allBackedUp to accountManager.hasNonStandardAccount).value
}

@Composable
private fun rememberSettingsUiState(): MainSettingUiState {
    val currencyManager = koinInject<CurrencyManager>()
    val languageManager = koinInject<ILanguageManager>()
    val currentLanguage = remember(languageManager.currentLocaleTag) { currentLanguageName(languageManager) }
    val baseCurrencyCode by remember(currencyManager) {
        currencyManager.baseCurrencyUpdatedFlow.map { currencyManager.baseCurrency.code }
    }.collectAsStateWithLifecycle(currencyManager.baseCurrency.code)
    val allTermsAccepted = rememberAllTermsAccepted()
    val (allBackedUp, hasNonStandardAccount) = rememberBackupState()
    val walletConnect = koinInject<WalletConnectEntry>()
    val connections by remember(walletConnect) { walletConnect.counters }
        .collectAsStateWithLifecycle(WalletConnectCounters())
    return MainSettingUiState(
        isUpdateAvailable = rememberUpdateAvailable(),
        currentLanguage = currentLanguage,
        baseCurrencyCode = baseCurrencyCode,
        appWebPageLink = SharedAppConfig.appWebPageLink,
        hasNonStandardAccount = hasNonStandardAccount,
        allBackedUp = allBackedUp,
        pendingRequestCount = connections.pendingRequests,
        walletConnectSessionCount = connections.sessions,
        securityCenterShowAlert = false,
        securityCenterShowNewBadge = false,
        aboutAppShowAlert = !allTermsAccepted,
        wcCounterType = walletConnectCounter(connections.sessions, connections.pendingRequests),
        premiumSettingsShowAlert = false,
    )
}

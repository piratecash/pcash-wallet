package cash.p.terminal.modules.main

import android.net.Uri
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.App
import cash.p.terminal.core.IBackupManager
import cash.p.terminal.core.ILocalStorage
import cash.p.terminal.core.IRateAppManager
import cash.p.terminal.core.ITermsManager
import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.core.managers.ReleaseNotesManager
import cash.p.terminal.core.managers.isTonConnectDeeplink
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.modules.softwareupdate.AppUpdateChecker
import cash.p.terminal.core.utils.AddressUriParser
import cash.p.terminal.entities.LaunchPage
import cash.p.terminal.feature.logging.domain.usecase.LogLoginAttemptUseCase
import cash.p.terminal.modules.balance.OpenSendTokenSelect
import cash.p.terminal.modules.balance.openSendTokenSelect
import cash.p.terminal.shared.main.MainDestination
import cash.p.terminal.shared.main.launchDestination
import cash.p.terminal.shared.main.rememberedMainTab
import cash.p.terminal.modules.coin.CoinPage
import cash.p.terminal.modules.market.platform.MarketPlatformPage
import cash.p.terminal.modules.market.topplatforms.Platform
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.list.WCListPage
import cash.p.terminal.ui_compose.CoinFragmentInput
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.core.deeplink.DeeplinkParser
import cash.p.terminal.resources.DeeplinkScheme
import cash.p.terminal.resources.Res
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.collectWith
import io.horizontalsystems.core.IPinComponent
import io.horizontalsystems.core.ViewModelUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactive.asFlow
import org.koin.java.KoinJavaComponent.inject

class MainViewModel(
    private val pinComponent: IPinComponent,
    rateAppManager: IRateAppManager,
    private val backupManager: IBackupManager,
    private val termsManager: ITermsManager,
    private val accountManager: IAccountManager,
    private val releaseNotesManager: ReleaseNotesManager,
    private val localStorage: ILocalStorage,
    wcSessionManager: WCSessionManager,
    private val wcManager: WCManager,
    private val logLoginAttemptUseCase: LogLoginAttemptUseCase,
    private val deeplinkParser: DeeplinkParser
) : ViewModelUiState<MainModule.UiState>() {

    private val appUpdateChecker: AppUpdateChecker by inject(AppUpdateChecker::class.java)

    private val checkPremiumUseCase: CheckPremiumUseCase by inject(
        CheckPremiumUseCase::class.java
    )

    private val evmBlockchainManager: EvmBlockchainManager by inject(EvmBlockchainManager::class.java)

    private val hardwareCardVerificationManager: HardwareCardVerificationManager by inject(
        HardwareCardVerificationManager::class.java
    )

    private var walletSwitchPremiumTypes: Map<String, PremiumType> = emptyMap()

    private var wcPendingRequestsCount = 0
    private var marketsTabEnabled = localStorage.marketsTabEnabledFlow.value
    private var transactionsEnabled = isTransactionsTabEnabled()
    private var settingsBadge: MainModule.BadgeType? = null
    private val launchPage: LaunchPage
        get() = localStorage.launchPage ?: LaunchPage.Auto

    private var currentMainTab: MainDestination
        get() = localStorage.mainTab ?: MainDestination.Balance
        set(value) {
            localStorage.mainTab = value
        }

    private var relaunchBySettingChange: Boolean
        get() = localStorage.relaunchBySettingChange
        set(value) {
            localStorage.relaunchBySettingChange = value
        }

    private val items: List<MainDestination>
        get() = MainDestination.entries.filter { it != MainDestination.Market || marketsTabEnabled }

    private var selectedTabIndex = getTabIndexToOpen()
    private var deeplinkPage: DeeplinkPage? = null
    private var mainNavItems = navigationItems()
    private var showRateAppDialog = false
    private var contentHidden = pinComponent.isPinSet
    private var showWhatsNew = false
    private var activeWallet = accountManager.activeAccount
    private var wcSupportState: WCManager.SupportState? = null
    private var torEnabled = localStorage.torEnabled
    private var openSendTokenSelect: OpenSendTokenSelect? = null
    private var activeAccountLoaded = false
    private var isHardwareCardLocked = hardwareCardVerificationManager.isActiveAccountLocked
    private val updateAvailable: StateFlow<Boolean> = appUpdateChecker.updateAvailable

    val wallets: List<Account>
        get() = accountManager.accounts.filter { !it.isWatchAccount }

    val watchWallets: List<Account>
        get() = accountManager.accounts.filter { it.isWatchAccount }

    init {
        pinComponent.isLockedFlow.collectWith(viewModelScope) {
            contentHidden = it
            emitState()
        }

        localStorage.marketsTabEnabledFlow.collectWith(viewModelScope) {
            marketsTabEnabled = it
            syncNavigation()
        }

        termsManager.termsAcceptedSignalFlow.collectWith(viewModelScope) {
            updateSettingsBadge()
        }

        wcSessionManager.pendingRequestCountFlow.collectWith(viewModelScope) {
            wcPendingRequestsCount = it
            updateSettingsBadge()
        }

        rateAppManager.showRateAppFlow.collectWith(viewModelScope) {
            showRateAppDialog = it
            emitState()
        }

        viewModelScope.launch {
            backupManager.allBackedUpFlow.collect {
                updateSettingsBadge()
            }
        }
        viewModelScope.launch {
            pinComponent.pinSetFlowable.asFlow().collect {
                updateSettingsBadge()
            }
        }
        viewModelScope.launch {
            accountManager.accountsFlow.collect {
                updateTransactionsTabEnabled()
                updateSettingsBadge()
            }
        }

        accountManager.activeAccountStateFlow.collectWith(viewModelScope) { state ->
            activeAccountLoaded = state is ActiveAccountState.ActiveAccount
            if (state is ActiveAccountState.ActiveAccount) {
                activeWallet = state.account
                isHardwareCardLocked = hardwareCardVerificationManager.isAccountLocked(state.account)
                updateTransactionsTabEnabled()
            } else {
                isHardwareCardLocked = false
                emitState()
            }
        }

        viewModelScope.launch {
            hardwareCardVerificationManager.activeAccountLockStateFlow.collect { lockState ->
                val locked = lockState != HardwareCardLockState.UNLOCKED
                isHardwareCardLocked = locked
                if (locked) {
                    openSendTokenSelect = null
                    if (deeplinkPage?.page?.requiresUnlockedWallet == true) {
                        deeplinkPage = null
                    }
                }
                updateSettingsBadge()
            }
        }

        updateAvailable.collectWith(viewModelScope) {
            updateSettingsBadge()
        }

        viewModelScope.launch {
            // Keep the wallet-switch sheet's premium badges in sync from the persisted+refreshed cache, so
            // opening the sheet shows the hydrated type immediately and updates as the re-scan completes.
            checkPremiumUseCase.premiumTypesFlow.collect {
                walletSwitchPremiumTypes = it
                emitState()
            }
        }

        updateSettingsBadge()
        updateTransactionsTabEnabled()
    }

    override fun createState() = MainModule.UiState(
        selectedTabIndex = selectedTabIndex,
        deeplinkPage = deeplinkPage,
        mainNavItems = mainNavItems,
        showRateAppDialog = showRateAppDialog,
        contentHidden = contentHidden,
        showWhatsNew = showWhatsNew,
        activeWallet = activeWallet,
        wcSupportState = wcSupportState,
        torEnabled = torEnabled,
        openSend = openSendTokenSelect,
        walletSwitchPremiumTypes = walletSwitchPremiumTypes,
        activeAccountLoaded = activeAccountLoaded,
        isHardwareCardLocked = isHardwareCardLocked,
    )

    private fun isTransactionsTabEnabled(): Boolean =
        !accountManager.isAccountsEmpty


    fun whatsNewShown() {
        showWhatsNew = false
        emitState()
    }

    fun closeRateDialog() {
        showRateAppDialog = false
        emitState()
    }

    fun onSelect(account: Account) {
        accountManager.setActiveAccountId(account.id)
        activeWallet = account
        emitState()
    }

    fun onResume() {
        // Check if we need to switch to Balance tab
        if (localStorage.selectBalanceTabOnNextLaunch) {
            localStorage.selectBalanceTabOnNextLaunch = false
            onSelect(MainDestination.Balance)
        }

        emitState()
        viewModelScope.launch {
            if (!pinComponent.isLockedFlow.value && releaseNotesManager.shouldShowChangeLog()) {
                showWhatsNew()
            }
        }
    }

    fun onSelect(mainNavItem: MainDestination) {
        rememberedMainTab(mainNavItem)?.let { currentMainTab = it }
        if (mainNavItem == MainDestination.Transactions) {
            evmBlockchainManager.syncTransactionHistory()
        }
        selectedTabIndex = items.indexOf(mainNavItem)
        syncNavigation()
    }

    private fun updateTransactionsTabEnabled() {
        transactionsEnabled = isTransactionsTabEnabled()
        syncNavigation()
    }

    fun wcSupportStateHandled() {
        wcSupportState = null
        emitState()
    }

    private fun navigationItems(): List<MainModule.NavigationViewItem> {
        return items.mapIndexed { index, mainNavItem ->
            getNavItem(mainNavItem, index == selectedTabIndex)
        }
    }

    private fun getNavItem(item: MainDestination, selected: Boolean) = when (item) {
        MainDestination.Market -> {
            MainModule.NavigationViewItem(
                mainNavItem = item,
                selected = selected,
                enabled = true,
            )
        }

        MainDestination.Transactions -> {
            MainModule.NavigationViewItem(
                mainNavItem = item,
                selected = selected,
                enabled = transactionsEnabled,
            )
        }

        MainDestination.Settings -> {
            MainModule.NavigationViewItem(
                mainNavItem = item,
                selected = selected,
                enabled = true,
                badge = settingsBadge
            )
        }

        MainDestination.Balance -> {
            MainModule.NavigationViewItem(
                mainNavItem = item,
                selected = selected,
                enabled = true,
            )
        }
    }

    private fun getTabIndexToOpen(): Int {
        val tab = if (relaunchBySettingChange) {
            relaunchBySettingChange = false
            MainDestination.Settings
        } else {
            launchDestination(launchPage, marketsTabEnabled, currentMainTab)
        }

        return items.indexOf(tab)
    }

    private fun getNavigationDataForDeeplink(deepLink: Uri): Pair<MainDestination, DeeplinkPage?> {
        var tab = currentMainTab
        var deeplinkPage: DeeplinkPage? = null
        val deeplinkString = deepLink.toString()

        // Try parsing with shared DeeplinkParser first (handles premium and swap)
        deeplinkParser.parse(deepLink)?.let { parsedPage ->
            return MainDestination.Balance to parsedPage
        }

        val deeplinkScheme: String = Translator.getString(Res.string.DeeplinkScheme)
        when {
            deeplinkString.startsWith("$deeplinkScheme:") -> {
                val uid = deepLink.getQueryParameterSafe("uid")
                when {
                    deeplinkString.contains("coin-page") -> {
                        uid?.let {
                            deeplinkPage = DeeplinkPage(CoinPage(CoinFragmentInput(it)), fromBottom = false)
                            tab = MainDestination.Market
                        }
                    }

                    deeplinkString.contains("top-platforms") -> {
                        val title = deepLink.getQueryParameterSafe("title")
                        if (title != null && uid != null) {
                            val platform = Platform(uid, title)
                            deeplinkPage = DeeplinkPage(MarketPlatformPage(platform), fromBottom = false)
                            tab = MainDestination.Market
                        }
                    }
                }
            }

            deeplinkString.startsWith("wc:") -> {
                wcSupportState = wcManager.getWalletConnectSupportState()
                if (wcSupportState == WCManager.SupportState.Supported) {
                    deeplinkPage =
                        DeeplinkPage(WCListPage(WCListPage.Input(deeplinkString)), fromBottom = false)
                    tab = MainDestination.Settings
                }
            }

            else -> {}
        }
        return Pair(tab, deeplinkPage)
    }

    private fun syncNavigation() {
        val maxIndex = (items.size - 1).coerceAtLeast(0)
        selectedTabIndex = selectedTabIndex.coerceIn(0, maxIndex)
        mainNavItems = navigationItems()
        emitState()
    }

    private suspend fun showWhatsNew() {
        delay(2000)
        showWhatsNew = true
        emitState()
    }

    private fun updateSettingsBadge() {
        val showDotBadge =
            !(backupManager.allBackedUp && termsManager.allTermsAccepted && pinComponent.isPinSet) ||
                    accountManager.hasNonStandardAccount ||
                    updateAvailable.value ||
                    !localStorage.isSystemPinRequired

        settingsBadge = if (!isHardwareCardLocked && wcPendingRequestsCount > 0) {
            MainModule.BadgeType.BadgeNumber(wcPendingRequestsCount)
        } else if (showDotBadge) {
            MainModule.BadgeType.BadgeDot
        } else {
            null
        }
        syncNavigation()
        checkSelfieProblem()
    }

    private fun checkSelfieProblem() {
        if (settingsBadge != null) {
            return
        }
        viewModelScope.launch {
            if (logLoginAttemptUseCase.selfieEnabledAndHasProblem()) {
                settingsBadge = MainModule.BadgeType.BadgeDot
                syncNavigation()
            }
        }
    }

    fun deeplinkPageHandled() {
        deeplinkPage = null
        emitState()
    }

    fun handleDeepLink(uri: Uri) {
        val deeplinkString = uri.toString()
        val deeplinkScheme = Translator.getString(Res.string.DeeplinkScheme)
        val isPublicMarket = isPublicMarketDeeplink(deeplinkString, deeplinkScheme)
        if (hardwareCardVerificationManager.isActiveAccountLocked && !isPublicMarket) {
            return
        }

        if (uri.isTonConnectDeeplink()) {
            val returnParam = uri.getQueryParameterSafe("ret")
            // when app is opened from camera app, it returns "none" as ret param
            // so we don't need closing app in this case
            val closeApp = returnParam != "none"
            viewModelScope.launch {
                App.tonConnectManager.handle(deeplinkString, closeApp)
            }
            return
        }

        if (AddressUriParser.hasUriPrefix(deeplinkString)) {
            AddressUriParser.addressUri(deeplinkString)?.let { addressUri ->
                openSendTokenSelect = addressUri.openSendTokenSelect()
                emitState()
                return
            }
        }

        // The parser gates on the active account, which loads asynchronously on a cold start.
        viewModelScope.launch {
            accountManager.activeAccountStateFlow.first { it is ActiveAccountState.ActiveAccount }
            if (hardwareCardVerificationManager.isActiveAccountLocked && !isPublicMarket) {
                return@launch
            }
            val (tab, deeplinkPageData) = getNavigationDataForDeeplink(uri)
            val tabIndex = items.indexOf(tab)
            deeplinkPage = deeplinkPageData
            if (tabIndex >= 0) {
                currentMainTab = tab
                selectedTabIndex = tabIndex
            }
            syncNavigation()
        }
    }

    fun onSendOpened() {
        openSendTokenSelect = null
        emitState()
    }
}

/**
 * Safely extracts a query parameter from both hierarchical and opaque URIs.
 *
 * Hierarchical: `pcash://coin-page?uid=bitcoin`
 * Opaque: `pcash:coin-page?uid=bitcoin`
 *
 * Returns null for parameters without `=` (e.g., `?uid`), matching Android's behavior.
 * Returns empty string for parameters with empty value (e.g., `?uid=`).
 */
private fun Uri.getQueryParameterSafe(key: String): String? {
    return if (isHierarchical) {
        getQueryParameter(key)
    } else {
        // For opaque URIs, parse schemeSpecificPart manually
        // e.g., "coin-page?uid=bitcoin&foo=bar"
        val ssp = schemeSpecificPart ?: return null
        val queryStart = ssp.indexOf('?')
        if (queryStart == -1) return null

        val queryString = ssp.substring(queryStart + 1)
        queryString.split('&')
            .map { it.split('=', limit = 2) }
            .firstOrNull { it.size == 2 && it[0] == key }
            ?.get(1)
            ?.let { java.net.URLDecoder.decode(it, "UTF-8") }
    }
}

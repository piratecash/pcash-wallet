package cash.p.terminal.shared.main

import androidx.compose.runtime.remember
import cash.p.terminal.modules.walletconnect.SupportState
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.WCUnavailableSheet
import cash.p.terminal.modules.walletconnect.WalletConnectCounters
import cash.p.terminal.modules.walletconnect.WalletConnectEntry
import cash.p.terminal.modules.walletconnect.list.WCListPage
import kotlinx.coroutines.flow.emptyFlow
import cash.p.terminal.core.managers.TransactionHiddenManager
import cash.p.terminal.core.ITermsManager
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.AppearanceSettingsStore
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.core.managers.AppVersionManager
import cash.p.terminal.core.managers.FeatureFlagsRepository
import cash.p.terminal.core.managers.ReleaseNotesManager
import cash.p.terminal.network.pirate.data.entity.FeatureFlags
import cash.p.terminal.network.pirate.data.entity.MarketsFlags
import cash.p.terminal.entities.LaunchPage
import cash.p.terminal.modules.backuplocal.fullbackup.BackupManagerPage
import cash.p.terminal.modules.blockchainsettings.BlockchainSettingsPage
import cash.p.terminal.modules.manageaccounts.ManageAccountsModule
import cash.p.terminal.modules.manageaccounts.ManageAccountsPage
import cash.p.terminal.modules.multiswap.providersettings.SwapProvidersSettingsPage
import cash.p.terminal.modules.premium.PremiumPage
import cash.p.terminal.modules.releasenotes.ReleaseNotesPage
import cash.p.terminal.modules.send.offline.OfflineBroadcastInputPage
import cash.p.terminal.modules.settings.about.AboutPage
import cash.p.terminal.modules.settings.about.ContactOptionsSheet
import cash.p.terminal.modules.settings.appearance.AppearancePage
import cash.p.terminal.modules.settings.appstatus.AppStatusPage
import cash.p.terminal.modules.settings.donate.DonateTokenSelectPage
import cash.p.terminal.modules.softwareupdate.AppUpdateChecker
import cash.p.terminal.modules.softwareupdate.SoftwareUpdatePage
import cash.p.terminal.modules.tonconnect.TonConnectMainPage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.shared.DesktopTestGraph
import cash.p.terminal.shared.PcashApp
import cash.p.terminal.shared.TestWindowHost
import cash.p.terminal.shared.desktop.session.mnemonicAccount
import cash.p.terminal.shared.shows
import cash.p.terminal.ui_compose.components.UrlOpener
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.flow.MutableStateFlow
import org.koin.core.context.GlobalContext
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DesktopMainPageDesktopTest {

    private val systemLocale: Locale = Locale.getDefault()
    private val activeAccountState = MutableStateFlow<ActiveAccountState>(ActiveAccountState.NotLoaded)
    private val accountList = MutableStateFlow<List<Account>>(emptyList())
    private val flags = MutableStateFlow(FeatureFlags())
    private var statusError = Color.Unspecified
    private var navigation = HSNavigation(NavBackStack<HSPage>(DesktopMainPage()))

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        DesktopTestGraph.startUnlocked()
        loadKoinModules(
            module {
                single<FeatureFlagsRepository> {
                    mockk { every { flags } returns this@DesktopMainPageDesktopTest.flags }
                }
                single<IAccountManager> {
                    mockk(relaxed = true) {
                        every { activeAccountStateFlow } returns activeAccountState
                        every { accounts } answers { accountList.value }
                        every { accountsFlow } returns accountList
                        every { newAccountBackupRequiredFlow } returns MutableStateFlow(null)
                    }
                }
            }
        )
    }

    @AfterTest
    fun tearDown() {
        Locale.setDefault(systemLocale)
        DesktopTestGraph.stop()
    }

    @Test
    fun balanceTab_noAccount_offersToCreateOrImportAWallet() = runDesktopComposeUiTest {
        showApp()
        onNodeWithText(NEW_WALLET).assertDoesNotExist()

        runOnIdle { activeAccountState.value = ActiveAccountState.ActiveAccount(null) }
        onNodeWithText(NEW_WALLET).assertExists()

        runOnIdle { activeAccountState.value = ActiveAccountState.ActiveAccount(mnemonicAccount(isBackedUp = true)) }
        onNodeWithText(NEW_WALLET).assertDoesNotExist()
    }

    @Test
    fun settings_manageWallets_opensTheWalletList() = runDesktopComposeUiTest {
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()

        onNodeWithText(MANAGE_WALLETS).performScrollTo().performClick()

        val page = assertIs<ManageAccountsPage>(navigation.lastOrNull())
        assertEquals(ManageAccountsModule.Mode.Manage, page.input)
    }

    @Test
    fun settings_backupManager_opensTheBackupManager() = runDesktopComposeUiTest {
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()

        onNodeWithText(BACKUP_MANAGER).performScrollTo().performClick()

        assertIs<BackupManagerPage>(navigation.lastOrNull())
    }

    @Test
    fun settings_aboutPremium_opensAboutPremium() = runDesktopComposeUiTest {
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()

        onNodeWithText(ABOUT_PREMIUM).performScrollTo().performClick()

        assertIs<PremiumPage>(navigation.lastOrNull())
    }

    @Test
    fun settings_aboutApp_opensAbout() = runDesktopComposeUiTest {
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()

        onNodeWithText(ABOUT_APP).performScrollTo().performClick()

        assertIs<AboutPage>(navigation.lastOrNull())
    }

    @Test
    fun settings_contact_opensTheContactSheetWithDefaults() = runDesktopComposeUiTest {
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()

        onNodeWithText(CONTACT).performScrollTo().performClick()

        val sheet = assertIs<ContactOptionsSheet>(navigation.lastOrNull())
        assertNull(sheet.input)
    }

    @Test
    fun settings_appearance_opensAppearance() = runDesktopComposeUiTest {
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()

        onNodeWithText(APPEARANCE).performScrollTo().performClick()

        assertIs<AppearancePage>(navigation.lastOrNull())
    }

    @Test
    fun settings_tonConnect_opensTheConnectionList() = runDesktopComposeUiTest {
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()

        onNodeWithText("Ton Connect").performScrollTo().performClick()

        assertIs<TonConnectMainPage>(navigation.lastOrNull())
    }

    @Test
    fun settings_walletConnect_opensTheConnectionList() = runDesktopComposeUiTest {
        useWalletConnect(SupportState.Supported)

        openSetting("WalletConnect")

        assertIs<WCListPage>(navigation.lastOrNull())
    }

    @Test
    fun settings_walletConnectUnavailable_explainsIt() = runDesktopComposeUiTest {
        useWalletConnect(SupportState.Unavailable)

        openSetting("WalletConnect")

        assertIs<WCUnavailableSheet>(navigation.lastOrNull())
        onNodeWithText("WalletConnect is unavailable. Restart the app.").assertExists()
    }

    @Test
    fun settings_walletConnectRow_showsPendingRequestsBeforeConnections() = runDesktopComposeUiTest {
        val counters = MutableStateFlow(WalletConnectCounters(sessions = 41))
        loadKoinModules(
            module { single<WalletConnectEntry> { mockk { every { this@mockk.counters } returns counters } } }
        )
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()
        onNodeWithText("41", useUnmergedTree = true).assertExists()

        runOnIdle { counters.value = WalletConnectCounters(sessions = 41, pendingRequests = 73) }

        onNodeWithText("73", useUnmergedTree = true).assertExists()
        onNodeWithText("41", useUnmergedTree = true).assertDoesNotExist()
    }

    private fun useWalletConnect(state: SupportState) {
        val wcManager = mockk<WCManager>(relaxed = true) { every { getWalletConnectSupportState() } returns state }
        loadKoinModules(module { single { wcManager } })
    }

    @Test
    fun settings_blockchainSettings_opensBlockchainSettings() = runDesktopComposeUiTest {
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()

        onNodeWithText(BLOCKCHAIN_SETTINGS).performScrollTo().performClick()

        assertIs<BlockchainSettingsPage>(navigation.lastOrNull())
    }

    @Test
    fun settings_desktopOnlyUnsupportedRows_areNotShown() = runDesktopComposeUiTest {
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()

        listOf("Mini App", "Rate Us")
            .forEach { onNodeWithText(it).assertDoesNotExist() }
        onNodeWithText("About App").performScrollTo().assertExists()
    }

    @Test
    fun settings_advancedSecurity_isShown() = runDesktopComposeUiTest {
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()

        onNodeWithText("Advanced Security").performScrollTo().assertExists()
    }

    @Test
    fun settings_shareApp_copiesTheShareTextToTheClipboard() = runDesktopComposeUiTest {
        val clipboard = mockk<IClipboardManager>(relaxed = true)
        loadKoinModules(module { single<IClipboardManager> { clipboard } })
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()

        onNodeWithText("Tell Friends").performScrollTo().performClick()

        verify(exactly = 1) { clipboard.copyText("Be Free\nhttps://p.cash/#MOBILE_APPS\n") }
    }

    @Test
    fun settings_companyLogo_opensTheCompanyWebsite() = runDesktopComposeUiTest {
        val urlOpener = mockk<UrlOpener>(relaxed = true)
        loadKoinModules(module { single<UrlOpener> { urlOpener } })
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()

        onAllNodes(hasClickAction()).onLast().performScrollTo().performClick()

        verify(exactly = 1) { urlOpener.open("https://p.cash/") }
    }

    @Test
    fun settings_donate_opensDonateTokenSelect() = runDesktopComposeUiTest {
        openSetting(DONATE)

        assertIs<DonateTokenSelectPage>(navigation.lastOrNull())
    }

    @Test
    fun settings_swapProviders_opensSwapProviderSettings() = runDesktopComposeUiTest {
        openSetting(SWAP_PROVIDERS)

        assertIs<SwapProvidersSettingsPage>(navigation.lastOrNull())
    }

    @Test
    fun settings_offlineBroadcast_opensOfflineBroadcastInput() = runDesktopComposeUiTest {
        openSetting(SEND_RAW_TX)

        assertIs<OfflineBroadcastInputPage>(navigation.lastOrNull())
    }

    @Test
    fun settings_softwareUpdates_opensTheUpdateScreen() = runDesktopComposeUiTest {
        openSetting(SOFTWARE_UPDATES)

        assertIs<SoftwareUpdatePage>(navigation.lastOrNull())
    }

    @Test
    fun updateAvailable_becomesTrue_marksTheSettingsTabAndTheRow() = runDesktopComposeUiTest {
        val updateAvailable = MutableStateFlow(false)
        val checker = mockk<AppUpdateChecker>(relaxed = true)
        every { checker.updateAvailable } returns updateAvailable
        loadKoinModules(module { single { checker } })
        acceptTerms()
        accountList.value = listOf(mnemonicAccount(isBackedUp = true))
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()
        onNodeWithTag(MAIN_DESTINATION_ALERT_TAG, useUnmergedTree = true).assertDoesNotExist()
        assertFalse(onNodeWithText(SOFTWARE_UPDATES).performScrollTo().shows(statusError))

        runOnIdle { updateAvailable.value = true }

        onNodeWithTag(MAIN_DESTINATION_ALERT_TAG, useUnmergedTree = true).assertExists()
        assertTrue(onNodeWithText(SOFTWARE_UPDATES).shows(statusError))
    }

    @Test
    fun marketsTab_disabled_isHiddenFromTheNavigation() = runDesktopComposeUiTest {
        appearanceStore().marketsTabEnabled = false
        showApp()

        onNodeWithContentDescription(MARKETS).assertDoesNotExist()
        onNodeWithContentDescription(SETTINGS).assertExists()

        runOnIdle { appearanceStore().marketsTabEnabled = true }
        onNodeWithContentDescription(MARKETS).assertExists()
    }

    @Test
    fun marketsTab_switchedOffByServer_opensBalanceAndComesBack() = runDesktopComposeUiTest {
        appearanceStore().launchPage = LaunchPage.Market
        showApp()
        onNodeWithContentDescription(MARKETS).assertIsSelected()

        runOnIdle { flags.value = FeatureFlags(markets = MarketsFlags(enabled = false)) }
        onNodeWithContentDescription(MARKETS).assertDoesNotExist()
        onNodeWithContentDescription(BALANCE).assertIsSelected()

        runOnIdle { flags.value = FeatureFlags() }
        onNodeWithContentDescription(MARKETS).assertExists()
        assertTrue(appearanceStore().marketsTabEnabled)
    }

    @Test
    fun launchTab_marketLaunchPage_opensTheMarketsTab() = runDesktopComposeUiTest {
        appearanceStore().launchPage = LaunchPage.Market
        showApp()

        onNodeWithContentDescription(MARKETS).assertIsSelected()
    }

    @Test
    fun launchTab_autoAfterMarketThenSettings_reopensMarkets() {
        runDesktopComposeUiTest {
            showApp()
            onNodeWithContentDescription(MARKETS).performClick()
            onNodeWithContentDescription(SETTINGS).performClick()
        }

        runDesktopComposeUiTest {
            navigation = HSNavigation(NavBackStack<HSPage>(DesktopMainPage()))
            showApp()

            onNodeWithContentDescription(MARKETS).assertIsSelected()
        }
    }

    @Test
    fun selectTab_settings_showsSettingsWithoutRememberingIt() = runDesktopComposeUiTest {
        tabStorage().mainTab = MainDestination.Transactions
        showApp()

        runOnIdle { mainPage().selectTab(MainDestination.Settings) }

        onNodeWithContentDescription(SETTINGS).assertIsSelected()
        assertEquals(MainDestination.Transactions, tabStorage().mainTab)
    }

    @Test
    fun selectTab_transactions_remembersIt() = runDesktopComposeUiTest {
        tabStorage().mainTab = MainDestination.Balance
        showApp()

        runOnIdle { mainPage().selectTab(MainDestination.Transactions) }

        assertEquals(MainDestination.Transactions, tabStorage().mainTab)
    }

    @Test
    fun settings_accountWithoutBackup_flagsManageWallets() = runDesktopComposeUiTest {
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()
        assertFalse(onNodeWithText(MANAGE_WALLETS).performScrollTo().shows(statusError))

        runOnIdle { accountList.value = listOf(mnemonicAccount(isBackedUp = false)) }

        assertTrue(onNodeWithText(MANAGE_WALLETS).shows(statusError))
    }

    @Test
    fun settingsTab_accountWithoutBackup_showsAlertDotOnTheIconCorner() = runDesktopComposeUiTest {
        acceptTerms()
        accountList.value = listOf(mnemonicAccount(isBackedUp = true))
        showApp()
        onNodeWithTag(MAIN_DESTINATION_ALERT_TAG, useUnmergedTree = true).assertDoesNotExist()

        runOnIdle { accountList.value = listOf(mnemonicAccount(isBackedUp = false)) }

        val dot = onNodeWithTag(MAIN_DESTINATION_ALERT_TAG, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val icon = onNodeWithContentDescription(SETTINGS, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(icon.right.value, ((dot.left + dot.right) / 2).value, CORNER_TOLERANCE)
        assertEquals(icon.top.value, ((dot.top + dot.bottom) / 2).value, CORNER_TOLERANCE)
    }

    @Test
    fun transactionsTab_leftAfterShowingAll_hidesTheTransactionsAgain() = runDesktopComposeUiTest {
        val hiddenManager = transactionHiddenManager().apply { setTransactionHideEnabled(true) }
        showApp()
        onNodeWithContentDescription(TRANSACTIONS).performClick()
        runOnIdle { hiddenManager.showAllTransactions(true) }
        assertFalse(hiddenManager.transactionHiddenFlow.value.transactionHidden)

        onNodeWithContentDescription(BALANCE).performClick()
        waitForIdle()

        assertTrue(hiddenManager.transactionHiddenFlow.value.transactionHidden)
    }

    @Test
    fun mainPage_changelogDue_opensReleaseNotesOnce() = runDesktopComposeUiTest {
        val releaseNotesManager = mockk<ReleaseNotesManager> { every { shouldShowChangeLog() } returns true }
        loadKoinModules(module { single { releaseNotesManager } })
        showApp()
        waitForIdle()

        val page = assertIs<ReleaseNotesPage>(navigation.lastOrNull())
        assertTrue(page.input.showAsClosablePopup)
        assertEquals(1, navigation.backStack.count { it is ReleaseNotesPage })
        verify(exactly = 1) { releaseNotesManager.shouldShowChangeLog() }
    }

    @Test
    fun mainPage_changelogNotDue_staysOnTheMainPage() = runDesktopComposeUiTest {
        val releaseNotesManager = mockk<ReleaseNotesManager> { every { shouldShowChangeLog() } returns false }
        loadKoinModules(module { single { releaseNotesManager } })
        showApp()
        waitForIdle()

        assertIs<DesktopMainPage>(navigation.lastOrNull())
    }

    @Test
    fun mainPage_unlocked_storesTheAppVersionBeforeCheckingTheChangelog() = runDesktopComposeUiTest {
        val appVersionManager = mockk<AppVersionManager>(relaxed = true)
        val releaseNotesManager = mockk<ReleaseNotesManager> { every { shouldShowChangeLog() } returns false }
        loadKoinModules(module { single { appVersionManager }; single { releaseNotesManager } })
        showApp()
        waitForIdle()

        verifyOrder {
            appVersionManager.storeAppVersion()
            releaseNotesManager.shouldShowChangeLog()
        }
    }

    @Test
    fun appStatus_desktop_offersCopySaveToFileAndCacheButNoShare() = runDesktopComposeUiTest {
        showApp()
        runOnIdle { navigation.slideFromRight(AppStatusPage()) }

        waitUntil(timeoutMillis = 30_000) { onAllNodesWithText(COPY).fetchSemanticsNodes().isNotEmpty() }

        onNodeWithText(SAVE_TO_FILE).assertExists()
        onNodeWithText(SHARE).assertDoesNotExist()
        onNodeWithText(APP_CACHE).assertExists()
    }

    private fun ComposeUiTest.openSetting(title: String) {
        showApp()
        onNodeWithContentDescription(SETTINGS).performClick()
        onNodeWithText(title).performScrollTo().performClick()
    }

    private fun acceptTerms() {
        val termsManager = mockk<ITermsManager>(relaxed = true) {
            every { allTermsAccepted } returns true
            every { termsAcceptedSignalFlow } returns emptyFlow()
        }
        loadKoinModules(module { single<ITermsManager> { termsManager } })
    }

    private fun appearanceStore() = GlobalContext.get().get<AppearanceSettingsStore>()

    private fun tabStorage() = GlobalContext.get().get<MainTabStorage>()

    private fun mainPage() = navigation.backStack.first() as DesktopMainPage

    private fun transactionHiddenManager() = GlobalContext.get().get<TransactionHiddenManager>()

    private fun ComposeUiTest.showApp() = setContent {
        TestWindowHost {
            ComposeAppTheme {
                statusError = ComposeAppTheme.colors.statusError
                PcashApp(remember { navigation })
            }
        }
    }

    private companion object {
        const val NEW_WALLET = "New Wallet"
        const val SETTINGS = "Settings"
        const val BALANCE = "Balance"
        const val TRANSACTIONS = "Transactions"
        const val MARKETS = "Markets"
        const val APPEARANCE = "Appearance"
        const val BLOCKCHAIN_SETTINGS = "Blockchain Settings"
        const val MANAGE_WALLETS = "Manage Wallets"
        const val CORNER_TOLERANCE = 0.5f
        const val BACKUP_MANAGER = "Backup Manager"
        const val ABOUT_PREMIUM = "About Premium"
        const val ABOUT_APP = "About App"
        const val CONTACT = "Contact Us"
        const val COPY = "Copy"
        const val SHARE = "Share"
        const val SAVE_TO_FILE = "Save to file"
        const val APP_CACHE = "App Cache"
        const val DONATE = "Donate"
        const val SOFTWARE_UPDATES = "Software Updates"
        const val SWAP_PROVIDERS = "Swap Providers"
        const val SEND_RAW_TX = "Send RAW TX"
    }
}

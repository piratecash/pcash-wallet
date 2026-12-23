package cash.p.terminal.modules.settings.main

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.NavBackStack
import androidx.test.core.app.ApplicationProvider
import cash.p.terminal.feature.miniapp.ui.miniapp.MiniAppPage
import cash.p.terminal.modules.backuplocal.fullbackup.BackupManagerPage
import cash.p.terminal.modules.basecurrency.BaseCurrencySettingsPage
import cash.p.terminal.modules.blockchainsettings.BlockchainSettingsPage
import cash.p.terminal.modules.main.PlainTestPage
import cash.p.terminal.modules.manageaccount.dialogs.BackupRequiredSheet
import cash.p.terminal.modules.multiswap.providersettings.SwapProvidersSettingsPage
import cash.p.terminal.modules.premium.settings.PremiumSettingsPage
import cash.p.terminal.modules.settings.about.AboutPage
import cash.p.terminal.modules.settings.about.ContactOptionsSheet
import cash.p.terminal.modules.settings.addresschecker.AddressCheckerPage
import cash.p.terminal.modules.settings.advancedsecurity.AdvancedSecurityPage
import cash.p.terminal.modules.contacts.ContactsPage
import cash.p.terminal.modules.settings.appearance.AppearancePage
import cash.p.terminal.modules.settings.donate.DonateTokenSelectPage
import cash.p.terminal.modules.settings.language.LanguageSettingsPage
import cash.p.terminal.modules.settings.security.SecuritySettingsPage
import cash.p.terminal.modules.softwareupdate.SoftwareUpdatePage
import cash.p.terminal.modules.walletconnect.AccountTypeNotSupportedSheet
import cash.p.terminal.modules.walletconnect.WCErrorNoAccountSheet
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.list.WCListPage
import cash.p.terminal.navigation.AppPages
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.LocalHostLifecycleOwner
import cash.p.terminal.navigation.NavigationType
import cash.p.terminal.navigation.QrScannerInput
import cash.p.terminal.navigation.QrScannerLauncher
import cash.p.terminal.navigation.QrScannerResult
import cash.p.terminal.navigation.rememberQrScannerLauncher
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Settings_TonConnect
import cash.p.terminal.resources.offline_broadcast_title
import cash.p.terminal.shared.settings.SettingsAction
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import io.horizontalsystems.core.ExternalActivityGuard
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.horizontalsystems.core.IPinComponent
import cash.p.terminal.modules.send.offline.AndroidOfflineTransactionFiles
import cash.p.terminal.modules.send.offline.OfflineTransactionFiles
import org.jetbrains.compose.resources.stringResource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.reflect.KClass

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SettingsActionHandlerTest {

    @get:Rule
    val compose = createComposeRule()

    private val navigation = HSNavigation(NavBackStack<HSPage>(PlainTestPage()))
    private val scannerPage = PlainTestPage()
    private val appPages = mockk<AppPages> { every { qrScanner(any()) } returns scannerPage }
    private val context = mockk<Context>(relaxed = true)
    private var walletConnectSupport: WCManager.SupportState = WCManager.SupportState.Supported
    private var tonConnectSupported = true
    private var activeAccountLocked = false
    private var importTransactionFileCalls = 0
    private var lockedWalletRequiredCalls = 0
    private val offlineBroadcastScanner: QrScannerLauncher by lazy {
        lateinit var launcher: QrScannerLauncher
        compose.setContent { launcher = navigation.rememberQrScannerLauncher(appPages) {} }
        launcher
    }
    private val viewModel = mockk<MainSettingsViewModel>(relaxed = true) {
        every { uiState } returns settingsContentTestState
        every { appVersion } returns "1.2.3"
        every { companyWebPage } returns "https://example.com"
        every { walletConnectSupportState } answers { walletConnectSupport }
        every { currentAccountSupportsTonConnect } answers { tonConnectSupported }
        every { isActiveAccountLocked } answers { activeAccountLocked }
    }

    @Before
    fun setUp() {
        startKoin {
            modules(
                module {
                    single { mockk<IPinComponent>(relaxed = true) }
                    single { appPages }
                    single<OfflineTransactionFiles> {
                        val context = ApplicationProvider.getApplicationContext<Application>()
                        AndroidOfflineTransactionFiles(context, mockk(), get(), mockk(), ExternalActivityGuard())
                    }
                }
            )
        }
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun handleSettingsAction_importTransactionFile_opensFilePicker() {
        handle(SettingsAction.ImportTransactionFile)

        assertEquals(1, importTransactionFileCalls)
        assertTrue(openedPages().isEmpty())
    }

    @Test
    fun settingsScreen_supportChangesBeforeClick_usesLatestConnectionSupport() {
        lateinit var tonConnectLabel: String
        compose.setContent {
            tonConnectLabel = stringResource(Res.string.Settings_TonConnect)
            CompositionLocalProvider(LocalHostLifecycleOwner provides LocalLifecycleOwner.current) {
                ComposeAppTheme {
                    SettingsScreen(
                        navigation = navigation,
                        paddingValues = PaddingValues(),
                        onRequireUnlockedWallet = { lockedWalletRequiredCalls++ },
                        viewModel = viewModel,
                    )
                }
            }
        }

        walletConnectSupport = WCManager.SupportState.NotSupportedDueToNoActiveAccount
        tonConnectSupported = false
        compose.onNodeWithText("WalletConnect").performScrollTo().performClick()
        compose.onNodeWithText(tonConnectLabel)
            .performScrollTo()
            .performClick()

        assertEquals(
            listOf(WCErrorNoAccountSheet::class, AccountTypeNotSupportedSheet::class),
            openedPages().map { it::class },
        )
    }

    @Test
    fun handleSettingsAction_walletConnectSupportStates_navigatesToMatchingDestinations() {
        val account = Account(
            id = "account-id",
            name = "Wallet",
            type = AccountType.EvmAddress("0x1"),
            origin = AccountOrigin.Created,
            level = 0,
        )

        handle(SettingsAction.WalletConnect)
        walletConnectSupport = WCManager.SupportState.NotSupportedDueToNoActiveAccount
        handle(SettingsAction.WalletConnect)
        walletConnectSupport = WCManager.SupportState.NotSupportedDueToNonBackedUpAccount(account)
        handle(SettingsAction.WalletConnect)
        walletConnectSupport = WCManager.SupportState.NotSupported
        handle(SettingsAction.WalletConnect)

        val pages = openedPages()
        assertEquals(
            listOf(
                WCListPage::class,
                WCErrorNoAccountSheet::class,
                BackupRequiredSheet::class,
                AccountTypeNotSupportedSheet::class,
            ),
            pages.map { it::class },
        )
        assertNull((pages[0] as WCListPage).input)
        assertEquals(account, (pages[2] as BackupRequiredSheet).input.account)
    }

    @Test
    fun handleSettingsAction_offlineBroadcast_opensQrScannerWithTitleAndPaste() {
        handle(SettingsAction.OfflineBroadcast)

        verify { appPages.qrScanner(QrScannerInput("Raw transaction", showPasteButton = true)) }
        assertSame(scannerPage, openedPages().single())
        assertEquals(NavigationType.SlideFromBottom, scannerPage.navType)
    }

    @Test
    fun handleSettingsAction_simpleActions_opensDestinationsWithRightSlide() {
        val destinations: List<Pair<SettingsAction, KClass<out HSPage>>> = listOf(
            SettingsAction.Donate to DonateTokenSelectPage::class,
            SettingsAction.MiniApp to MiniAppPage::class,
            SettingsAction.BlockchainSettings to BlockchainSettingsPage::class,
            SettingsAction.BackupManager to BackupManagerPage::class,
            SettingsAction.SecurityCenter to SecuritySettingsPage::class,
            SettingsAction.Appearance to AppearancePage::class,
            SettingsAction.BaseCurrency to BaseCurrencySettingsPage::class,
            SettingsAction.Language to LanguageSettingsPage::class,
            SettingsAction.AddressChecker to AddressCheckerPage::class,
            SettingsAction.SwapProviders to SwapProvidersSettingsPage::class,
            SettingsAction.PremiumSettings to PremiumSettingsPage::class,
            SettingsAction.AdvancedSecurity to AdvancedSecurityPage::class,
            SettingsAction.SoftwareUpdate to SoftwareUpdatePage::class,
            SettingsAction.AboutApp to AboutPage::class,
        )

        destinations.forEach { (action, _) -> handle(action) }

        val pages = openedPages()
        assertEquals(destinations.map { it.second }, pages.map { it::class })
        assertTrue(pages.all { it.navType == NavigationType.SlideFromRight })
    }

    @Test
    fun handleSettingsAction_contact_opensContactOptionsSheetWithDefaultInput() {
        handle(SettingsAction.Contact)

        val pages = openedPages()
        assertEquals(listOf(ContactOptionsSheet::class), pages.map { it::class })
        assertNull((pages.single() as ContactOptionsSheet).input)
    }

    @Test
    fun handleSettingsAction_lockedWalletActions_redirectToLockedWallet() {
        activeAccountLocked = true
        val expectedLockedActions = listOf(
            SettingsAction.Donate,
            SettingsAction.AboutPremium,
            SettingsAction.MiniApp,
            SettingsAction.WalletConnect,
            SettingsAction.TonConnect,
            SettingsAction.OfflineBroadcast,
            SettingsAction.ImportTransactionFile,
        )

        expectedLockedActions.forEachIndexed { index, action ->
            handle(action)
            assertEquals(index + 1, lockedWalletRequiredCalls)
            assertEquals(0, importTransactionFileCalls)
            assertTrue(openedPages().isEmpty())
        }
    }

    @Test
    fun handleSettingsAction_walletConnectLockedHardwareCard_redirectsToLockedWallet() {
        walletConnectSupport = WCManager.SupportState.NotSupportedDueToLockedHardwareCard

        handle(SettingsAction.WalletConnect)

        assertEquals(1, lockedWalletRequiredCalls)
        assertTrue(openedPages().isEmpty())
    }

    @Test
    fun handleSettingsAction_nonLockedActionWhileLocked_stillOpensDestination() {
        activeAccountLocked = true

        handle(SettingsAction.Contacts)
        handle(SettingsAction.Appearance)

        assertEquals(
            listOf(ContactsPage::class, AppearancePage::class),
            openedPages().map { it::class },
        )
        assertEquals(0, lockedWalletRequiredCalls)
    }

    @Test
    fun handleSettingsAction_shareApp_marksExternalActivityGuard() {
        val guard = ExternalActivityGuard()

        handle(SettingsAction.ShareApp, externalActivityGuard = guard)

        assertTrue(guard.onEnterBackground())
    }

    @Test
    fun settingsScreen_offlineBroadcastResultWhileLocked_redirectsToLockedWallet() {
        lateinit var offlineBroadcastTitle: String
        compose.setContent {
            offlineBroadcastTitle = stringResource(Res.string.offline_broadcast_title)
            CompositionLocalProvider(LocalHostLifecycleOwner provides LocalLifecycleOwner.current) {
                ComposeAppTheme {
                    SettingsScreen(
                        navigation = navigation,
                        paddingValues = PaddingValues(),
                        onRequireUnlockedWallet = { lockedWalletRequiredCalls++ },
                        viewModel = viewModel,
                    )
                }
            }
        }
        compose.onNodeWithText(offlineBroadcastTitle)
            .performScrollTo()
            .performClick()

        activeAccountLocked = true
        navigation.setResult(scannerPage, QrScannerResult("0xdeadbeef"))
        navigation.navigateUp()
        compose.waitForIdle()

        assertEquals(1, lockedWalletRequiredCalls)
        assertTrue(openedPages().isEmpty())
    }

    private fun openedPages(): List<HSPage> = navigation.backStack.drop(1)

    private fun handle(
        action: SettingsAction,
        externalActivityGuard: ExternalActivityGuard? = null,
    ) {
        handleSettingsAction(
            action = action,
            actionContext = SettingsActionContext(
                navigation = navigation,
                offlineBroadcastScanner = offlineBroadcastScanner,
                isActiveAccountLocked = activeAccountLocked,
                walletConnectSupportState = walletConnectSupport,
                currentAccountSupportsTonConnect = tonConnectSupported,
                appWebPageLink = settingsContentTestState.appWebPageLink,
                companyWebPage = "https://example.com",
                context = context,
                rawTxScanTitle = "Raw transaction",
                walletConnectTitle = "WalletConnect",
                tonConnectTitle = "TON Connect",
                importTransactionFile = { importTransactionFileCalls++ },
                onRequireUnlockedWallet = { lockedWalletRequiredCalls++ },
                externalActivityGuard = externalActivityGuard,
            ),
        )
    }
}

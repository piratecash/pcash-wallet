package cash.p.terminal.modules.main

import android.net.Uri
import cash.p.terminal.core.IBackupManager
import cash.p.terminal.core.ILocalStorage
import cash.p.terminal.core.IRateAppManager
import cash.p.terminal.core.ITermsManager
import cash.p.terminal.core.deeplink.DeeplinkParser
import cash.p.terminal.core.managers.MarketsTabVisibility
import cash.p.terminal.core.managers.ReleaseNotesManager
import cash.p.terminal.feature.logging.domain.usecase.LogLoginAttemptUseCase
import cash.p.terminal.modules.coin.CoinPage
import cash.p.terminal.modules.multiswap.SwapPage
import cash.p.terminal.modules.softwareupdate.AppUpdateChecker
import cash.p.terminal.modules.walletconnect.SupportState
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.list.WCListPage
import cash.p.terminal.network.pirate.data.entity.FeatureFlags
import cash.p.terminal.network.pirate.data.entity.MarketsFlags
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.resources.DeeplinkScheme
import cash.p.terminal.resources.Res
import cash.p.terminal.shared.main.MainDestination
import cash.p.terminal.ui_compose.CoinFragmentInput
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import io.horizontalsystems.core.IPinComponent
import io.horizontalsystems.core.Translator
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import io.reactivex.Flowable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class MainViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private val pinComponent = mockk<IPinComponent>(relaxed = true)
    private val rateAppManager = mockk<IRateAppManager>(relaxed = true)
    private val backupManager = mockk<IBackupManager>(relaxed = true)
    private val termsManager = mockk<ITermsManager>(relaxed = true)
    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val releaseNotesManager = mockk<ReleaseNotesManager>(relaxed = true)
    private val localStorage = mockk<ILocalStorage>(relaxed = true)
    private val wcSessionManager = mockk<WCSessionManager>(relaxed = true)
    private val wcManager = mockk<WCManager>(relaxed = true)
    private val logLoginAttemptUseCase = mockk<LogLoginAttemptUseCase>(relaxed = true)
    private val deeplinkParser = mockk<DeeplinkParser>(relaxed = true)
    private val hardwareCardVerificationManager = mockk<HardwareCardVerificationManager>(relaxed = true)
    private val appUpdateChecker = mockk<AppUpdateChecker>(relaxed = true)
    private val checkPremiumUseCase = mockk<CheckPremiumUseCase>(relaxed = true)

    private var currentAccounts: List<Account> = emptyList()
    private var accountsEmpty = false
    private var allTermsAccepted = true
    private var storedMainTab: MainDestination? = null
    private val premiumTypesFlow = MutableStateFlow<Map<String, PremiumType>>(emptyMap())
    private val marketsTabEnabledFlow = MutableStateFlow(true)
    private val flags = MutableStateFlow(FeatureFlags())
    private val pendingRequestCountFlow = MutableStateFlow(0)
    private val activeAccountLockStateFlow = MutableStateFlow(HardwareCardLockState.UNLOCKED)

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)

        every { pinComponent.isLockedFlow } returns MutableStateFlow(false)
        every { pinComponent.pinSetFlowable } returns Flowable.empty()
        every { pinComponent.isPinSet } returns true
        every { localStorage.marketsTabEnabledFlow } returns marketsTabEnabledFlow
        every { localStorage.mainTab } answers { storedMainTab }
        every { localStorage.mainTab = any() } answers { storedMainTab = firstArg() }
        every { localStorage.isSystemPinRequired } returns true
        every { termsManager.termsAcceptedSignalFlow } returns emptyFlow()
        every { termsManager.allTermsAccepted } answers { allTermsAccepted }
        every { rateAppManager.showRateAppFlow } returns emptyFlow()
        every { backupManager.allBackedUpFlow } returns emptyFlow()
        every { backupManager.allBackedUp } returns true
        every { wcSessionManager.pendingRequestCountFlow } returns pendingRequestCountFlow
        every { hardwareCardVerificationManager.activeAccountLockStateFlow } returns activeAccountLockStateFlow
        every { hardwareCardVerificationManager.isActiveAccountLocked } answers {
            activeAccountLockStateFlow.value != HardwareCardLockState.UNLOCKED
        }
        every { accountManager.accountsFlow } returns emptyFlow()
        every { accountManager.activeAccountStateFlow } returns emptyFlow()
        every { accountManager.hasNonStandardAccount } returns false
        every { accountManager.isAccountsEmpty } answers { accountsEmpty }
        every { accountManager.accounts } answers { currentAccounts }
        coEvery { logLoginAttemptUseCase.selfieEnabledAndHasProblem() } returns false
        every { appUpdateChecker.updateAvailable } returns MutableStateFlow(false)
        every { checkPremiumUseCase.premiumTypesFlow } returns premiumTypesFlow
        every { deeplinkParser.parse(any<Uri>()) } returns null
        mockkObject(Translator)
        every { Translator.getString(Res.string.DeeplinkScheme) } returns "pcash"

        startKoin {
            modules(
                module {
                    single { appUpdateChecker }
                    single { checkPremiumUseCase }
                    single<HardwareCardVerificationManager> { hardwareCardVerificationManager }
                    single {
                        MarketsTabVisibility(
                            localStorage,
                            mockk { every { flags } returns this@MainViewModelTest.flags },
                        )
                    }
                }
            )
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        unmockkObject(Translator)
        Dispatchers.resetMain()
    }

    @Test
    fun premiumTypesFlow_seedsWalletSwitchTypes() = runTest(dispatcher) {
        premiumTypesFlow.value = mapOf("a" to PremiumType.PIRATE)

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(mapOf("a" to PremiumType.PIRATE), viewModel.uiState.walletSwitchPremiumTypes)
    }

    @Test
    fun premiumTypesFlow_updatesWalletSwitchTypesOnEmission() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertEquals(emptyMap(), viewModel.uiState.walletSwitchPremiumTypes)

        // Background re-scan completes and the flow emits: the sheet's badge map updates.
        premiumTypesFlow.value = mapOf("b" to PremiumType.COSA)
        advanceUntilIdle()

        assertEquals(mapOf("b" to PremiumType.COSA), viewModel.uiState.walletSwitchPremiumTypes)
    }

    @Test
    fun navigationItems_marketsEnabledAndDisabled_updatesOrder() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(MainDestination.entries.toList(), viewModel.uiState.mainNavItems.map { it.mainNavItem })

        marketsTabEnabledFlow.value = false
        advanceUntilIdle()

        assertEquals(
            listOf(MainDestination.Balance, MainDestination.Transactions, MainDestination.Settings),
            viewModel.uiState.mainNavItems.map { it.mainNavItem },
        )
    }

    @Test
    fun marketsFlag_switchedOffOnTheMarketsTab_opensBalanceAndKeepsTheUserSetting() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.onSelect(MainDestination.Market)

        setMarketsFlag(false)

        assertTrue(viewModel.uiState.mainNavItems.none { it.mainNavItem == MainDestination.Market })
        assertEquals(MainDestination.Balance, viewModel.openTab())
        verify(exactly = 0) { localStorage.marketsTabEnabled = any() }
    }

    @Test
    fun marketsFlag_switchedOnTheSettingsTab_staysOnSettings() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.onSelect(MainDestination.Settings)

        setMarketsFlag(false)
        assertEquals(MainDestination.Settings, viewModel.openTab())

        setMarketsFlag(true)
        assertEquals(MainDestination.Settings, viewModel.openTab())
    }

    private fun setMarketsFlag(enabled: Boolean) {
        flags.value = FeatureFlags(markets = MarketsFlags(enabled))
    }

    /** The page the pager shows; the highlighted item must be the same one. */
    private fun MainViewModel.openTab(): MainDestination {
        val shown = uiState.mainNavItems[uiState.selectedTabIndex]
        assertEquals(listOf(shown), uiState.mainNavItems.filter { it.selected })
        return shown.mainNavItem
    }

    @Test
    fun navigationItems_accountsEmpty_disablesTransactions() = runTest(dispatcher) {
        accountsEmpty = true
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(
            false,
            viewModel.uiState.mainNavItems.first { it.mainNavItem == MainDestination.Transactions }.enabled
        )
    }

    @Test
    fun navigationItems_termsNotAccepted_showsSettingsBadge() = runTest(dispatcher) {
        allTermsAccepted = false
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(
            MainModule.BadgeType.BadgeDot,
            viewModel.uiState.mainNavItems.first { it.mainNavItem == MainDestination.Settings }.badge,
        )
    }

    @Test
    fun onSelect_destinationPersistsSelection() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.onSelect(MainDestination.Market)
        advanceUntilIdle()

        assertEquals(MainDestination.Market, storedMainTab)
        assertEquals(MainDestination.Market, viewModel.uiState.mainNavItems.first { it.selected }.mainNavItem)
    }

    @Test
    fun handleDeepLink_coinPage_opensCoinPageFromRight() = runTest(dispatcher) {
        val deeplinkPage = resolveDeepLink("pcash://coin-page?uid=bitcoin")

        assertEquals(false, deeplinkPage?.fromBottom)
        assertEquals("bitcoin", assertIs<CoinPage>(deeplinkPage?.page).input.coinUid)
    }

    @Test
    fun handleDeepLink_nftCollection_opensNoPage() = runTest(dispatcher) {
        assertNull(resolveDeepLink("pcash://nft-collection?uid=punks&blockchainTypeUid=ethereum"))
    }

    @Test
    fun handleDeepLink_topPlatforms_opensNoPage() = runTest(dispatcher) {
        assertNull(resolveDeepLink("pcash://top-platforms?uid=ethereum&title=Ethereum"))
    }

    @Test
    fun handleDeepLink_walletConnectSupported_opensWcListPageFromRight() = runTest(dispatcher) {
        every { wcManager.getWalletConnectSupportState() } returns SupportState.Supported
        val link = "wc:topic@2?relay-protocol=irn&symKey=key"

        val deeplinkPage = resolveDeepLink(link)

        assertEquals(false, deeplinkPage?.fromBottom)
        assertEquals(WCListPage.Input(link), assertIs<WCListPage>(deeplinkPage?.page).input)
    }

    @Test
    fun handleDeepLink_parserRecognizesLink_passesParsedPageThrough() = runTest(dispatcher) {
        val parsed = DeeplinkPage(CoinPage(CoinFragmentInput("any")), fromBottom = true)
        every { deeplinkParser.parse(any<Uri>()) } returns parsed

        assertSame(parsed, resolveDeepLink("pcash://auth?token=jwt"))
    }

    private fun resolveDeepLink(link: String): DeeplinkPage? {
        every { accountManager.activeAccountStateFlow } returns
            MutableStateFlow(ActiveAccountState.ActiveAccount(mockk(relaxed = true)))
        val viewModel = createViewModel()
        viewModel.handleDeepLink(Uri.parse(link))
        return viewModel.uiState.deeplinkPage
    }

    @Test
    fun handleDeepLink_accountsNotLoaded_defersNavigationUntilActiveAccountLoaded() = runTest(dispatcher) {
        val activeAccountState = MutableStateFlow<ActiveAccountState>(ActiveAccountState.NotLoaded)
        every { accountManager.activeAccountStateFlow } returns activeAccountState
        every { deeplinkParser.parse(swapUri) } returns swapPage
        val viewModel = createViewModel()

        viewModel.handleDeepLink(swapUri)
        advanceUntilIdle()

        assertNull(viewModel.uiState.deeplinkPage)
        verify(exactly = 0) { deeplinkParser.parse(any<Uri>()) }

        activeAccountState.value = ActiveAccountState.ActiveAccount(mockk(relaxed = true))
        advanceUntilIdle()

        assertEquals(swapPage, viewModel.uiState.deeplinkPage)
    }

    @Test
    fun handleDeepLink_accountsLoaded_setsDeeplinkPageImmediately() = runTest(dispatcher) {
        every { accountManager.activeAccountStateFlow } returns
            MutableStateFlow(ActiveAccountState.ActiveAccount(mockk(relaxed = true)))
        every { deeplinkParser.parse(swapUri) } returns swapPage
        val viewModel = createViewModel()

        viewModel.handleDeepLink(swapUri)

        assertEquals(swapPage, viewModel.uiState.deeplinkPage)
    }

    @Test
    fun activeAccountLockStateFlow_locked_suppressesWcBadgeAndUpdatesUiState() = runTest(dispatcher) {
        pendingRequestCountFlow.value = 3
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertIs<MainModule.BadgeType.BadgeNumber>(
            viewModel.uiState.mainNavItems.first { it.mainNavItem == MainDestination.Settings }.badge,
        )

        activeAccountLockStateFlow.value = HardwareCardLockState.LOCKED
        advanceUntilIdle()

        assertTrue(viewModel.uiState.isHardwareCardLocked)
        assertNull(viewModel.uiState.mainNavItems.first { it.mainNavItem == MainDestination.Settings }.badge)

        activeAccountLockStateFlow.value = HardwareCardLockState.UNLOCKED
        advanceUntilIdle()

        assertFalse(viewModel.uiState.isHardwareCardLocked)
        assertIs<MainModule.BadgeType.BadgeNumber>(
            viewModel.uiState.mainNavItems.first { it.mainNavItem == MainDestination.Settings }.badge,
        )
    }

    @Test
    fun activeAccountLockStateFlow_locked_clearsWalletDeeplinkAndOpenSend() = runTest(dispatcher) {
        every { accountManager.activeAccountStateFlow } returns
            MutableStateFlow(ActiveAccountState.ActiveAccount(mockk(relaxed = true)))
        every { deeplinkParser.parse(swapUri) } returns swapPage
        val viewModel = createViewModel()
        viewModel.handleDeepLink(swapUri)
        viewModel.handleDeepLink(Uri.parse("bitcoin:test-address"))
        advanceUntilIdle()

        assertEquals(swapPage, viewModel.uiState.deeplinkPage)
        assertNotNull(viewModel.uiState.openSend)

        activeAccountLockStateFlow.value = HardwareCardLockState.LOCKED
        advanceUntilIdle()

        assertNull(viewModel.uiState.deeplinkPage)
        assertNull(viewModel.uiState.openSend)
    }

    @Test
    fun activeAccountLockStateFlow_locked_preservesPublicMarketDeeplinks() = runTest(dispatcher) {
        every { accountManager.activeAccountStateFlow } returns
            MutableStateFlow(ActiveAccountState.ActiveAccount(mockk(relaxed = true)))
        val viewModel = createViewModel()

        viewModel.handleDeepLink(Uri.parse("pcash://coin-page?uid=bitcoin"))
        activeAccountLockStateFlow.value = HardwareCardLockState.LOCKED
        advanceUntilIdle()
        assertIs<CoinPage>(viewModel.uiState.deeplinkPage?.page)
    }

    @Test
    fun handleDeepLink_lockedHardwareCard_blocksWalletUrisAndAllowsPublicMarketUris() = runTest(dispatcher) {
        every { accountManager.activeAccountStateFlow } returns
            MutableStateFlow(ActiveAccountState.ActiveAccount(mockk(relaxed = true)))
        every { wcManager.getWalletConnectSupportState() } returns SupportState.Supported
        activeAccountLockStateFlow.value = HardwareCardLockState.LOCKED
        val viewModel = createViewModel()

        listOf(
            "pcash://swap?to_token=PIRATE",
            "pcash://premium",
            "pcash://auth?token=jwt",
            "wc:topic@2?relay-protocol=irn&symKey=key",
            "pcash://top-platforms?uid=ethereum&title=Ethereum",
        ).forEach { link ->
            viewModel.handleDeepLink(Uri.parse(link))
            advanceUntilIdle()
            assertNull(viewModel.uiState.deeplinkPage)
        }
        verify(exactly = 0) { deeplinkParser.parse(any<Uri>()) }

        viewModel.handleDeepLink(Uri.parse("pcash://coin-page?uid=bitcoin"))
        advanceUntilIdle()
        assertIs<CoinPage>(viewModel.uiState.deeplinkPage?.page)
    }

    @Test
    fun handleDeepLink_deferredSwapLoadsIntoLockedHardwareCard_isBlocked() = runTest(dispatcher) {
        val activeAccountState = MutableStateFlow<ActiveAccountState>(ActiveAccountState.NotLoaded)
        every { accountManager.activeAccountStateFlow } returns activeAccountState
        every { deeplinkParser.parse(swapUri) } returns swapPage
        val viewModel = createViewModel()

        viewModel.handleDeepLink(swapUri)
        advanceUntilIdle()
        assertNull(viewModel.uiState.deeplinkPage)

        activeAccountLockStateFlow.value = HardwareCardLockState.LOCKED
        activeAccountState.value = ActiveAccountState.ActiveAccount(mockk(relaxed = true))
        advanceUntilIdle()

        assertNull(viewModel.uiState.deeplinkPage)
        verify(exactly = 0) { deeplinkParser.parse(any<Uri>()) }
    }

    @Test
    fun handleDeepLink_lockedHardwareCardMarketTabHidden_keepsValidTabIndex() = runTest(dispatcher) {
        marketsTabEnabledFlow.value = false
        activeAccountLockStateFlow.value = HardwareCardLockState.LOCKED
        every { accountManager.activeAccountStateFlow } returns
            MutableStateFlow(ActiveAccountState.ActiveAccount(mockk(relaxed = true)))
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.handleDeepLink(Uri.parse("pcash://coin-page?uid=bitcoin"))
        advanceUntilIdle()
        assertTrue(viewModel.uiState.selectedTabIndex in viewModel.uiState.mainNavItems.indices)
        assertIs<CoinPage>(viewModel.uiState.deeplinkPage?.page)
    }

    @Test
    fun activeAccountLoad_publishesHardwareCardLockSynchronouslyWithReadiness() = runTest(dispatcher) {
        val protectedAccount = mockk<Account>(relaxed = true)
        val activeAccountState = MutableStateFlow<ActiveAccountState>(ActiveAccountState.NotLoaded)
        every { accountManager.activeAccountStateFlow } returns activeAccountState
        every { hardwareCardVerificationManager.isAccountLocked(protectedAccount) } returns true
        activeAccountLockStateFlow.value = HardwareCardLockState.UNLOCKED
        val viewModel = createViewModel()
        advanceUntilIdle()

        activeAccountState.value = ActiveAccountState.ActiveAccount(protectedAccount)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.activeAccountLoaded)
        assertTrue(viewModel.uiState.isHardwareCardLocked)
    }

    private val swapUri = mockk<Uri> {
        every { this@mockk.toString() } returns "pcash://swap"
        every { scheme } returns "pcash"
        every { host } returns "swap"
    }

    private val swapPage = DeeplinkPage(SwapPage(tokenOut = null), fromBottom = false)

    private fun createViewModel() = MainViewModel(
        pinComponent = pinComponent,
        rateAppManager = rateAppManager,
        backupManager = backupManager,
        termsManager = termsManager,
        accountManager = accountManager,
        releaseNotesManager = releaseNotesManager,
        localStorage = localStorage,
        wcSessionManager = wcSessionManager,
        wcManager = wcManager,
        logLoginAttemptUseCase = logLoginAttemptUseCase,
        deeplinkParser = deeplinkParser,
    )
}

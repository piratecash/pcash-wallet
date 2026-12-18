package cash.p.terminal.modules.premium

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.premium.domain.PremiumReserveSettings
import cash.p.terminal.premium.domain.reserve.PremiumReserveCheck
import cash.p.terminal.premium.domain.reserve.PremiumReserveService
import cash.p.terminal.premium.domain.reserve.PremiumSpend
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.rule.UNITS_PER_COIN
import cash.p.terminal.premium.domain.status.PremiumDayPrices
import cash.p.terminal.premium.domain.status.PremiumOverview
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.premium.domain.usecase.GetPremiumOverviewUseCase
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenQuery
import io.horizontalsystems.core.entities.BlockchainType
import cash.p.terminal.network.pirate.domain.enity.TrialPremiumResult
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.premium_demo_activated
import cash.p.terminal.resources.premium_demo_activation_error_backup
import cash.p.terminal.resources.premium_demo_activation_error_watch_account
import cash.p.terminal.resources.premium_demo_activation_failed
import cash.p.terminal.resources.premium_demo_expired
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import io.mockk.coEvery
import io.mockk.coVerify
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PremiumViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val account = Account(
        "id", "Main wallet", AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard),
        AccountOrigin.Created, 0,
        isBackedUp = true,
    )
    private val accountManager = mockk<IAccountManager> { every { activeAccount } returns account }
    private val checkPremium = mockk<CheckPremiumUseCase>()
    private val getOverview = mockk<GetPremiumOverviewUseCase>()
    private val marketKit = mockk<MarketKitWrapper>()
    private val reserveService = mockk<PremiumReserveService>()
    private val settings = object : PremiumReserveSettings {
        override var reserveEnabled = true
        override var warnEnabled = true
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { checkPremium.update() } returns PremiumType.NONE
        coEvery { getOverview(account) } returns overview()
        coEvery { reserveService.check(any(), any()) } returns PremiumReserveCheck.UNVERIFIED
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun overview(status: PremiumRuleStatus = PremiumRuleStatus.NONE, pirate: Long = 0) = PremiumOverview(
        address = "0xabc",
        beforeSnapshot = false,
        status = status,
        holdings = Holdings(pirate.toBigInteger() * UNITS_PER_COIN, 0.toBigInteger()),
        legacyPirateOk = false,
        legacyCosaOk = false,
        legacyLost = false,
        activatedDay = null,
        trial = null,
        today = PremiumDayPrices(
            0,
            mapOf(PremiumCoin.PIRATE to BigDecimal("0.02"), PremiumCoin.COSA to BigDecimal("0.3784")),
        ),
        countdown = null,
    )

    private fun createViewModel() = PremiumViewModel(
        getPremiumOverview = getOverview,
        checkPremiumUseCase = checkPremium,
        accountManager = accountManager,
        reserveSettings = settings,
        reserveService = reserveService,
        marketKit = marketKit,
        dispatcherProvider = TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)),
    )

    @Test
    fun refresh_noPremium_rendersTopUpAndAllSubScreens() = runTest(dispatcher) {
        val viewModel = createViewModel()

        viewModel.refresh()

        val state = viewModel.uiState
        assertIs<PremiumContent.NewTermsTopUp>(checkNotNull(state.page).content)
        assertTrue(state.reserve != null && state.conditions != null && state.functions != null)
        assertFalse(state.hasPremium)
    }

    @Test
    fun refresh_levelHasPremium_marksFunctionsActiveAndDropsBuyOffers() = runTest(dispatcher) {
        coEvery { checkPremium.update() } returns PremiumType.NEW_TERMS
        coEvery { getOverview(account) } returns overview(PremiumRuleStatus.ACTIVE, pirate = 7500)
        val viewModel = createViewModel()

        viewModel.refresh()

        assertTrue(viewModel.uiState.hasPremium)
        assertTrue(checkNotNull(viewModel.uiState.functions).buyOffers.isEmpty())
    }

    @Test
    fun refresh_levelHasPremiumHoldingsUnknown_reportsPremium() = runTest(dispatcher) {
        coEvery { checkPremium.update() } returns PremiumType.TRIAL
        coEvery { getOverview(account) } returns overview().copy(holdings = null)
        val viewModel = createViewModel()

        viewModel.refresh()

        assertTrue(viewModel.uiState.loadFailed)
        assertTrue(viewModel.uiState.hasPremium)
    }

    @Test
    fun refresh_newTermsActive_reserveHeldAndFreeComeFromTheReserveCheck() = runTest(dispatcher) {
        coEvery { getOverview(account) } returns overview(PremiumRuleStatus.ACTIVE, pirate = 200)
        val free = mapOf(PremiumCoin.PIRATE to 600.toBigInteger() * UNITS_PER_COIN)
        val live = Holdings(700.toBigInteger() * UNITS_PER_COIN, 0.toBigInteger())
        coEvery { reserveService.check(account, PremiumSpend.NONE) } returns
            PremiumReserveCheck(loss = null, free = free, live = live)
        val viewModel = createViewModel()

        viewModel.refresh()

        val coins = checkNotNull(viewModel.uiState.reserve).coins.associateBy { it.coin }
        val pirate = coins.getValue(PremiumCoin.PIRATE)
        assertEquals(0, pirate.held.compareTo(BigDecimal(700)))
        assertEquals(0, pirate.free?.compareTo(BigDecimal(600)))
        assertNull(coins.getValue(PremiumCoin.COSA).free)
    }

    @Test
    fun refresh_noActiveAccount_marksLoadFailed() = runTest(dispatcher) {
        every { accountManager.activeAccount } returns null
        val viewModel = createViewModel()

        viewModel.refresh()

        assertNull(viewModel.uiState.page)
        assertTrue(viewModel.uiState.loadFailed)
    }

    @Test
    fun refresh_holdingsUnknown_marksLoadFailedInsteadOfZeroHoldings() = runTest(dispatcher) {
        coEvery { getOverview(account) } returns overview().copy(holdings = null)
        val viewModel = createViewModel()

        viewModel.refresh()

        assertNull(viewModel.uiState.page)
        assertTrue(viewModel.uiState.loadFailed)
    }

    @Test
    fun refresh_levelHasPremiumFromAnotherWallet_pageIsActiveWithoutOffers() = runTest(dispatcher) {
        coEvery { checkPremium.update() } returns PremiumType.NEW_TERMS
        val viewModel = createViewModel()

        viewModel.refresh()

        val page = checkNotNull(viewModel.uiState.page)
        assertIs<PremiumContent.NewTermsActive>(page.content)
        assertTrue(page.buyOffers.isEmpty())
    }

    @Test
    fun refresh_overviewFails_keepsEmptyStateAndRetriesLater() = runTest(dispatcher) {
        coEvery { getOverview(account) } throws IllegalStateException("db closed") andThen overview()
        val viewModel = createViewModel()

        viewModel.refresh()
        assertNull(viewModel.uiState.page)

        viewModel.refresh()
        assertTrue(viewModel.uiState.page != null)
    }

    @Test
    fun setReserveEnabled_off_savesAndRerendersTheEarlyTermsSwitch() = runTest(dispatcher) {
        coEvery { getOverview(account) } returns overview(PremiumRuleStatus.LEGACY, pirate = 12_400)
        val viewModel = createViewModel()
        viewModel.refresh()

        viewModel.setReserveEnabled(false)

        assertFalse(settings.reserveEnabled)
        val early = assertIs<PremiumContent.EarlyTerms>(checkNotNull(viewModel.uiState.page).content)
        assertFalse(early.reserveEnabled)
        assertFalse(checkNotNull(viewModel.uiState.reserve).reserveEnabled)
    }

    @Test
    fun setWarnEnabled_off_savesAndRerendersTheReserveScreen() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.refresh()

        viewModel.setWarnEnabled(false)

        assertFalse(settings.warnEnabled)
        assertFalse(checkNotNull(viewModel.uiState.reserve).warnEnabled)
    }

    @Test
    fun tokenToBuy_pirate_looksUpTheBscContract() = runTest(dispatcher) {
        val token = mockk<Token>()
        every {
            marketKit.token(TokenQuery.eip20(BlockchainType.BinanceSmartChain, PremiumCoin.PIRATE.contract))
        } returns token

        assertSame(token, createViewModel().tokenToBuy(PremiumCoin.PIRATE))
        verify(exactly = 1) { marketKit.token(any()) }
    }

    private fun accountOf(type: AccountType, backedUp: Boolean = true) =
        Account("id", "Main wallet", type, AccountOrigin.Created, 0, isBackedUp = backedUp)

    private val seedType = AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard)

    @Test
    fun refresh_eligibleAccount_offersFreeTrial() = runTest(dispatcher) {
        val viewModel = createViewModel()

        viewModel.refresh()

        assertTrue(checkNotNull(viewModel.uiState.page).canTryFree)
    }

    @Test
    fun refresh_watchAccount_hidesFreeTrial() = runTest(dispatcher) {
        val watch = accountOf(AccountType.EvmAddress("0xabc"))
        every { accountManager.activeAccount } returns watch
        coEvery { getOverview(watch) } returns overview()
        val viewModel = createViewModel()

        viewModel.refresh()

        assertFalse(checkNotNull(viewModel.uiState.page).canTryFree)
    }

    @Test
    fun activateTrial_eligible_reloadsAndReportsSuccess() = runTest(dispatcher) {
        val real = accountOf(seedType)
        every { accountManager.activeAccount } returns real
        coEvery { getOverview(real) } returns overview()
        coEvery { checkPremium.activateTrialPremium("id") } returns TrialPremiumResult.DemoActive(30)
        val viewModel = createViewModel()
        val messages = mutableListOf<TrialMessage>()
        backgroundScope.launch { viewModel.trialMessages.toList(messages) }

        viewModel.activateTrial()

        assertEquals(listOf(Res.string.premium_demo_activated), messages.map { it.text })
        assertTrue(viewModel.uiState.page != null)
        assertFalse(viewModel.uiState.activatingTrial)
    }

    @Test
    fun activateTrial_watchAccount_reportsErrorWithoutCallingServer() = runTest(dispatcher) {
        every { accountManager.activeAccount } returns accountOf(AccountType.EvmAddress("0xabc"))
        val viewModel = createViewModel()
        val messages = mutableListOf<TrialMessage>()
        backgroundScope.launch { viewModel.trialMessages.toList(messages) }

        viewModel.activateTrial()

        assertEquals(listOf(Res.string.premium_demo_activation_error_watch_account), messages.map { it.text })
        coVerify(exactly = 0) { checkPremium.activateTrialPremium(any()) }
    }

    @Test
    fun activateTrial_seedWithoutBackup_reportsBackupError() = runTest(dispatcher) {
        every { accountManager.activeAccount } returns accountOf(seedType, backedUp = false)
        val viewModel = createViewModel()
        val messages = mutableListOf<TrialMessage>()
        backgroundScope.launch { viewModel.trialMessages.toList(messages) }

        viewModel.activateTrial()

        assertEquals(listOf(Res.string.premium_demo_activation_error_backup), messages.map { it.text })
    }

    @Test
    fun activateTrial_useCaseThrows_reportsGenericFailure() = runTest(dispatcher) {
        every { accountManager.activeAccount } returns accountOf(seedType)
        coEvery { checkPremium.activateTrialPremium(any()) } throws IllegalStateException("net")
        val viewModel = createViewModel()
        val messages = mutableListOf<TrialMessage>()
        backgroundScope.launch { viewModel.trialMessages.toList(messages) }

        viewModel.activateTrial()

        assertEquals(listOf(Res.string.premium_demo_activation_failed), messages.map { it.text })
        assertFalse(viewModel.uiState.activatingTrial)
    }

    @Test
    fun activateTrial_expired_reportsExpiredAndReloads() = runTest(dispatcher) {
        every { accountManager.activeAccount } returns accountOf(seedType)
        coEvery { getOverview(any()) } returns overview()
        coEvery { checkPremium.activateTrialPremium(any()) } returns TrialPremiumResult.DemoExpired
        val viewModel = createViewModel()
        val messages = mutableListOf<TrialMessage>()
        backgroundScope.launch { viewModel.trialMessages.toList(messages) }

        viewModel.activateTrial()

        assertEquals(listOf(Res.string.premium_demo_expired), messages.map { it.text })
        assertTrue(viewModel.uiState.page != null)
    }

    @Test
    fun refresh_noneStatus_doesNotCallReserveService() = runTest(dispatcher) {
        val viewModel = createViewModel()

        viewModel.refresh()

        coVerify(exactly = 0) { reserveService.check(any(), any(), any()) }
    }

    @Test
    fun refresh_legacyStatus_callsReserveServiceAndRetryAfterFailureReloads() = runTest(dispatcher) {
        coEvery { getOverview(account) } throws IllegalStateException("db") andThen
            overview(PremiumRuleStatus.LEGACY, pirate = 12_400)
        val viewModel = createViewModel()

        viewModel.refresh()
        assertTrue(viewModel.uiState.loadFailed)
        coVerify(exactly = 0) { reserveService.check(any(), any(), any()) }

        viewModel.retry()
        assertFalse(viewModel.uiState.loadFailed)
        assertTrue(viewModel.uiState.page != null)
        coVerify(exactly = 1) { reserveService.check(account, PremiumSpend.NONE, any()) }
    }

    @Test
    fun refresh_calledWhileAlreadyLoading_deduplicatesCalls() = runTest(dispatcher) {
        val gate = CompletableDeferred<PremiumOverview>()
        coEvery { getOverview(account) } coAnswers { gate.await() }
        val viewModel = createViewModel()

        viewModel.refresh()
        viewModel.refresh()
        gate.complete(overview())

        coVerify(exactly = 1) { getOverview(account) }
    }
}

package cash.p.terminal.modules.main

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cash.p.terminal.core.ILocalStorage
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.DefaultUserManager
import cash.p.terminal.modules.calculator.domain.CalculatorModeService
import cash.p.terminal.modules.settings.appearance.AppIconService
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.wallet.IAccountManager
import io.horizontalsystems.core.ILoginRecordRepository
import io.horizontalsystems.core.IKeyStoreManager
import io.horizontalsystems.core.IPinComponent
import io.horizontalsystems.core.ISystemInfoManager
import io.horizontalsystems.core.entities.AutoDeletePeriod
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame

@OptIn(ExperimentalCoroutinesApi::class)
class MainActivityViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val testScope = TestScope(dispatcher)
    private val dispatcherProvider = TestDispatcherProvider(dispatcher, testScope)

    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val systemInfoManager = mockk<ISystemInfoManager>(relaxed = true)
    private val localStorage = mockk<ILocalStorage>(relaxed = true)
    private val checkPremiumUseCase = mockk<CheckPremiumUseCase>()
    private val calculatorModeService = mockk<CalculatorModeService>(relaxed = true)
    private val pinComponent = mockk<IPinComponent>()
    private val keyStoreManager = mockk<IKeyStoreManager>(relaxed = true)
    private val loginRecordRepository = mockk<ILoginRecordRepository>(relaxed = true)
    private val appIconService = mockk<AppIconService>(relaxed = true)

    private val viewModels = mutableListOf<MainActivityViewModel>()

    private lateinit var userManager: DefaultUserManager
    private lateinit var isLockedFlow: MutableStateFlow<Boolean>

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)

        userManager = DefaultUserManager(accountManager, mockk())
        isLockedFlow = MutableStateFlow(true)

        every { pinComponent.isLockedFlow } returns isLockedFlow
        every { localStorage.getAutoDeleteLogsPeriod(any()) } returns AutoDeletePeriod.NEVER.value
        every { localStorage.isCalculatorModeEnabled } returns false
        coEvery { checkPremiumUseCase.update() } returns PremiumType.NONE
        coEvery { checkPremiumUseCase.isMainPremiumLost() } returns false
    }

    @After
    fun tearDown() {
        // The collectors of the global WCDelegate would outlive the test and resume without a Main dispatcher.
        viewModels.forEach { it.viewModelScope.cancel() }
        dispatcher.scheduler.advanceUntilIdle()
        Dispatchers.resetMain()
    }

    @Test
    fun currentUserLevelFlow_sameLevelUnlock_refreshesAgain() = runTest(dispatcher) {
        createViewModel()
        advanceUntilIdle()

        coVerify(exactly = 0) { checkPremiumUseCase.update() }

        userManager.setUserLevel(0)
        advanceUntilIdle()

        coVerify(exactly = 0) { checkPremiumUseCase.update() }

        isLockedFlow.value = false
        advanceUntilIdle()

        coVerify(exactly = 1) { checkPremiumUseCase.update() }

        isLockedFlow.value = true
        advanceUntilIdle()

        isLockedFlow.value = false
        advanceUntilIdle()

        coVerify(exactly = 2) { checkPremiumUseCase.update() }
    }

    @Test
    fun currentUserLevelFlow_refreshReturnsPremium_skipsRevokeCheck() = runTest(dispatcher) {
        coEvery { checkPremiumUseCase.update() } returns PremiumType.PIRATE
        coEvery { checkPremiumUseCase.isMainPremiumLost() } returns true

        unlockInCalculatorMode(level = 0)

        coVerify(exactly = 0) { checkPremiumUseCase.isMainPremiumLost() }
        verify(exactly = 0) { appIconService.setAppIcon(any(), any()) }
    }

    @Test
    fun currentUserLevelFlow_mainPremiumLostInCalculatorMode_defersCalculatorRevoke() = runTest(dispatcher) {
        coEvery { checkPremiumUseCase.isMainPremiumLost() } returns true

        unlockInCalculatorMode(level = 0)

        verify { appIconService.setAppIcon(any(), updateLauncherAliases = false) }
        verify { localStorage.calculatorModeLauncherAliasUpdatePending = true }
    }

    @Test
    fun currentUserLevelFlow_duressUnlockInCalculatorMode_keepsCalculatorMode() = runTest(dispatcher) {
        unlockInCalculatorMode(level = 1)

        verifyCalculatorModeKept()
    }

    @Test
    fun currentUserLevelFlow_hiddenWalletUnlockInCalculatorMode_keepsCalculatorMode() = runTest(dispatcher) {
        unlockInCalculatorMode(level = -1)

        verifyCalculatorModeKept()
    }

    private fun TestScope.unlockInCalculatorMode(level: Int) {
        every { localStorage.isCalculatorModeEnabled } returns true
        createViewModel(
            calculatorModeService = CalculatorModeService(
                localStorage, appIconService, mockk(relaxed = true), checkPremiumUseCase
            )
        )
        advanceUntilIdle()

        userManager.setUserLevel(level)
        isLockedFlow.value = false
        advanceUntilIdle()
    }

    private fun verifyCalculatorModeKept() {
        verify(exactly = 0) { appIconService.setAppIcon(any(), any()) }
        verify(exactly = 0) { localStorage.calculatorModeLauncherAliasUpdatePending = true }
    }

    @Test
    fun navBackStack_newViewModel_startsAtMainPage() {
        val backStack = createViewModel().navBackStack

        assertEquals(1, backStack.size)
        assertIs<MainPage>(backStack.single())
    }

    @Test
    fun navBackStack_activityRecreatedOnRetainedStore_keepsPushedPages() {
        val store = ViewModelStore()
        val factory = viewModelFactory { initializer { createViewModel() } }
        val detail = DetailPage()
        HSNavigation(ViewModelProvider(store, factory)[MainActivityViewModel::class.java].navBackStack)
            .slideFromRight(detail)

        val recreated = ViewModelProvider(store, factory)[MainActivityViewModel::class.java]

        assertSame(detail, recreated.navBackStack.last())
        assertEquals(2, recreated.navBackStack.size)
    }

    private class DetailPage : HSPage() {
        @Composable
        override fun GetContent(navigation: HSNavigation) = Unit
    }

    private fun createViewModel(
        calculatorModeService: CalculatorModeService = this.calculatorModeService,
    ) = MainActivityViewModel(
        userManager = userManager,
        accountManager = accountManager,
        systemInfoManager = systemInfoManager,
        localStorage = localStorage,
        checkPremiumUseCase = checkPremiumUseCase,
        calculatorModeService = calculatorModeService,
        dispatcherProvider = dispatcherProvider,
        pinComponent = pinComponent,
        keyStoreManager = keyStoreManager,
        loginRecordRepository = loginRecordRepository,
    ).also(viewModels::add)
}

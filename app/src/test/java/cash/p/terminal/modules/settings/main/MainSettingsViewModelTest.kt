package cash.p.terminal.modules.settings.main

import cash.p.terminal.core.IBackupManager
import cash.p.terminal.core.ILocalStorage
import cash.p.terminal.core.ITermsManager
import cash.p.terminal.core.managers.LanguageManager
import cash.p.terminal.feature.logging.domain.usecase.LogLoginAttemptUseCase
import cash.p.terminal.modules.softwareupdate.AppUpdateChecker
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.shared.settings.CounterType
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import com.reown.walletkit.client.Wallet
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IPinComponent
import io.horizontalsystems.core.ISystemInfoManager
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Flowable
import io.reactivex.subjects.PublishSubject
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
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MainSettingsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private val backupManager = mockk<IBackupManager>(relaxed = true)
    private val systemInfoManager = mockk<ISystemInfoManager>(relaxed = true)
    private val termsManager = mockk<ITermsManager>(relaxed = true)
    private val pinComponent = mockk<IPinComponent>(relaxed = true)
    private val wcSessionManager = mockk<WCSessionManager>(relaxed = true)
    private val wcManager = mockk<WCManager>(relaxed = true)
    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val languageManager = mockk<LanguageManager>(relaxed = true)
    private val currencyManager = mockk<CurrencyManager>(relaxed = true)
    private val appUpdateChecker = mockk<AppUpdateChecker>(relaxed = true)
    private val localStorage = mockk<ILocalStorage>(relaxed = true)
    private val logLoginAttemptUseCase = mockk<LogLoginAttemptUseCase>(relaxed = true)
    private val hardwareCardVerificationManager = mockk<HardwareCardVerificationManager>(relaxed = true)

    private val sessionsFlow = MutableStateFlow<List<Wallet.Model.Session>>(emptyList())
    private val pendingRequestCountFlow = MutableStateFlow(0)
    private val activeAccountLockStateFlow = MutableStateFlow(HardwareCardLockState.UNLOCKED)
    private var sessions: List<Wallet.Model.Session> = emptyList()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { backupManager.allBackedUpFlow } returns emptyFlow()
        every { backupManager.allBackedUp } returns true
        every { termsManager.termsAcceptedSignalFlow } returns emptyFlow()
        every { termsManager.allTermsAccepted } returns true
        every { pinComponent.pinSetFlowable } returns Flowable.empty()
        every { pinComponent.isPinSet } returns true
        every { wcSessionManager.sessionsFlow } returns sessionsFlow
        every { wcSessionManager.sessions } answers { sessions }
        every { wcSessionManager.pendingRequestCountFlow } returns pendingRequestCountFlow
        every { accountManager.activeAccount } returns hardwareCardAccount()
        every { languageManager.currentLanguageName } returns "English"
        every { currencyManager.baseCurrency } returns Currency(code = "USD", symbol = "$", decimal = 2)
        every { currencyManager.baseCurrencyUpdatedSignal } returns PublishSubject.create()
        every { appUpdateChecker.updateAvailable } returns MutableStateFlow(false)
        every { localStorage.isSystemPinRequired } returns true
        coEvery { logLoginAttemptUseCase.shouldShowLoggingAlert() } returns false
        every { hardwareCardVerificationManager.activeAccountLockStateFlow } returns activeAccountLockStateFlow
        every { hardwareCardVerificationManager.isActiveAccountLocked } answers {
            activeAccountLockStateFlow.value != HardwareCardLockState.UNLOCKED
        }
        startKoin {
            modules(
                module {
                    single<HardwareCardVerificationManager> { hardwareCardVerificationManager }
                }
            )
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
    }

    @Test
    fun lockState_hidesPendingCounterAndCountsWhileLockedAndRestoresOnUnlock() = runTest(dispatcher) {
        sessions = listOf(mockk(relaxed = true))
        sessionsFlow.value = sessions
        pendingRequestCountFlow.value = 2
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(2, assertIs<CounterType.PendingRequestCounter>(viewModel.uiState.wcCounterType).number)
        assertEquals(2, viewModel.uiState.pendingRequestCount)
        assertEquals(1, viewModel.uiState.walletConnectSessionCount)

        activeAccountLockStateFlow.value = HardwareCardLockState.LOCKED
        advanceUntilIdle()

        assertTrue(viewModel.isActiveAccountLocked)
        assertNull(viewModel.uiState.wcCounterType)
        assertEquals(0, viewModel.uiState.pendingRequestCount)
        assertEquals(0, viewModel.uiState.walletConnectSessionCount)

        activeAccountLockStateFlow.value = HardwareCardLockState.UNLOCKED
        advanceUntilIdle()

        assertFalse(viewModel.isActiveAccountLocked)
        assertEquals(2, assertIs<CounterType.PendingRequestCounter>(viewModel.uiState.wcCounterType).number)
    }

    @Test
    fun lockState_hidesSessionCounterWhileLocked() = runTest(dispatcher) {
        sessions = listOf(mockk(relaxed = true))
        sessionsFlow.value = sessions
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(1, assertIs<CounterType.SessionCounter>(viewModel.uiState.wcCounterType).number)

        activeAccountLockStateFlow.value = HardwareCardLockState.WRONG_CARD
        advanceUntilIdle()

        assertNull(viewModel.uiState.wcCounterType)
    }

    @Test
    fun currentAccountSupportsTonConnect_falseWhileLockedTrueWhenUnlocked() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertTrue(viewModel.currentAccountSupportsTonConnect)

        activeAccountLockStateFlow.value = HardwareCardLockState.LOCKED
        advanceUntilIdle()

        assertFalse(viewModel.currentAccountSupportsTonConnect)
    }

    private fun createViewModel() = MainSettingsViewModel(
        backupManager = backupManager,
        systemInfoManager = systemInfoManager,
        termsManager = termsManager,
        pinComponent = pinComponent,
        wcSessionManager = wcSessionManager,
        wcManager = wcManager,
        accountManager = accountManager,
        languageManager = languageManager,
        currencyManager = currencyManager,
        appUpdateChecker = appUpdateChecker,
        localStorage = localStorage,
        logLoginAttemptUseCase = logLoginAttemptUseCase,
    )

    private fun hardwareCardAccount() = Account(
        id = "hw-1",
        name = "Tangem",
        type = AccountType.HardwareCard(
            cardId = "card-1",
            backupCardsCount = 1,
            walletPublicKey = "02ab",
            signedHashes = 0,
        ),
        origin = AccountOrigin.Created,
        level = 0,
    )
}

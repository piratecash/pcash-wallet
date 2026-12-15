package cash.p.terminal.modules.settings.security.passcode

import cash.p.terminal.core.ILocalStorage
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.wallet.managers.TransactionDisplayLevel
import cash.p.terminal.wallet.managers.TransactionHiddenState
import cash.p.terminal.wallet.managers.UserManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IPinComponent
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Flowable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SecuritySettingsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val localStorage = mockk<ILocalStorage>(relaxed = true)
    private val userManager = mockk<UserManager>(relaxed = true)
    private val pinComponent = mockk<IPinComponent>(relaxed = true)
    private var pushEnabled = true

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        startKoin {
            modules(module { single<DispatcherProvider> { TestDispatcherProvider(dispatcher, TestScope(dispatcher)) } })
        }
        every { pinComponent.pinSetFlowable } returns Flowable.never()
        every { localStorage.pushNotificationsEnabled } answers { pushEnabled }
        every { localStorage.pushNotificationsEnabled = any() } answers { pushEnabled = firstArg() }
    }

    @After
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
    }

    @Test
    fun warnAboutPushOnDuress_mainLevelWithPush_warnsUntilPushDisabled() {
        every { userManager.getUserLevel() } returns UserManager.MAIN_USER_LEVEL
        val viewModel = createViewModel()
        assertTrue(viewModel.uiState.warnAboutPushOnDuress)

        viewModel.disablePushNotifications()

        assertFalse(pushEnabled)
        assertFalse(viewModel.uiState.warnAboutPushOnDuress)
    }

    @Test
    fun warnAboutPushOnDuress_insideDuressOrHiddenWallet_staysSilent() {
        listOf(1, -1).forEach { level ->
            every { userManager.getUserLevel() } returns level

            assertFalse(createViewModel().uiState.warnAboutPushOnDuress, "level $level")
        }
    }

    private fun createViewModel() = SecuritySettingsViewModel(
        cardSdkConfigRepository = mockk(relaxed = true),
        systemInfoManager = mockk(relaxed = true),
        pinComponent = pinComponent,
        balanceHiddenManager = mockk(relaxed = true),
        balanceHideOnFlipManager = mockk(relaxed = true) { every { enabled } returns MutableStateFlow(false) },
        localStorage = localStorage,
        transactionHiddenManager = mockk(relaxed = true) {
            every { transactionHiddenFlow } returns MutableStateFlow(
                TransactionHiddenState(
                    transactionHidden = false,
                    transactionHideEnabled = false,
                    transactionDisplayLevel = TransactionDisplayLevel.NOTHING,
                    transactionAutoHidePinExists = false,
                )
            )
        },
        calculatorModeService = mockk(relaxed = true),
        userManager = userManager,
    )
}

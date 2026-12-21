package cash.p.terminal.core.notifications.polling

import cash.p.terminal.core.ILocalStorage
import cash.p.terminal.core.ITransactionsAdapter
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.EffectiveMonitoredChains
import cash.p.terminal.core.managers.HeldTrackingLock
import cash.p.terminal.core.managers.TransactionAdapterManager
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.hardware.HardwareCardVerificationStorage
import cash.p.terminal.wallet.managers.UserManager
import cash.p.terminal.wallet.transaction.TransactionSource
import cash.p.terminal.wallet.zcashMnemonicAccount
import cash.p.terminal.wallet.zcashTransparentWallet
import io.horizontalsystems.core.IPinComponent
import io.mockk.every
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundWalletPreparerTest {

    private val dispatcher = StandardTestDispatcher()
    private val account = zcashMnemonicAccount()
    private val wallet = zcashTransparentWallet(account)

    private val levelFlow = MutableStateFlow(UserManager.DEFAULT_USER_LEVEL)
    private val walletsAccountIdFlow = MutableStateFlow<String?>(null)
    private val adaptersFlow = MutableStateFlow<Map<TransactionSource, ITransactionsAdapter>>(emptyMap())
    private var accounts = emptyList<Account>()

    private val pinComponent = mockk<IPinComponent>(relaxed = true)
    private val userManager = mockk<UserManager>(relaxed = true)
    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val walletManager = mockk<IWalletManager>(relaxed = true)
    private val transactionAdapterManager = mockk<TransactionAdapterManager>()
    private val localStorage = mockk<ILocalStorage>(relaxed = true)
    private val hardwareCardVerificationStorage = mockk<HardwareCardVerificationStorage>(relaxed = true)
    private val checkPremiumUseCase = mockk<CheckPremiumUseCase>(relaxed = true)
    private val levelChangeLock = HeldTrackingLock()
    private val levelChangesOutsideLock = mutableListOf<String>()

    private val preparer = BackgroundWalletPreparer(
        pinComponent = pinComponent,
        userManager = userManager,
        accountManager = accountManager,
        walletManager = walletManager,
        transactionAdapterManager = transactionAdapterManager,
        effectiveMonitoredChains = EffectiveMonitoredChains(
            localStorage,
            accountManager,
            mockk(relaxed = true),
            hardwareCardVerificationStorage,
        ),
        checkPremiumUseCase = checkPremiumUseCase,
        levelChangeLock = levelChangeLock.lock,
        dispatcherProvider = TestDispatcherProvider(dispatcher, TestScope(dispatcher)),
    )

    @Before
    fun setUp() {
        setPinLevels(UserManager.MAIN_USER_LEVEL)
        every { userManager.currentUserLevelFlow } returns levelFlow
        every { userManager.getUserLevel() } answers { levelFlow.value }
        every { userManager.initUserLevel(any()) } answers {
            recordOutsideLock("initUserLevel")
            openWallet(firstArg())
        }
        every { userManager.resetUserLevel() } answers {
            recordOutsideLock("resetUserLevel")
            levelFlow.value = UserManager.DEFAULT_USER_LEVEL
        }
        every { accountManager.accounts } answers { accounts }
        every { accountManager.activeAccount } answers { accounts.firstOrNull() }
        every { accountManager.accountCountAtLevel(UserManager.MAIN_USER_LEVEL) } returns 1
        every { accountManager.unload() } answers {
            recordOutsideLock("unload")
            accounts = emptyList()
        }
        every { walletManager.activeWalletsAccountIdFlow } returns walletsAccountIdFlow
        every { walletManager.activeWallets } returns listOf(wallet)
        every { transactionAdapterManager.adaptersReadyFlow } returns adaptersFlow
        every { localStorage.pushEnabledBlockchainUids } returns setOf(wallet.token.blockchainType.uid)
        every { checkPremiumUseCase.getPremiumType() } returns PremiumType.PIRATE
    }

    @Test
    fun prepare_regularPin_loadsMainLevel() = runTest(dispatcher) {
        assertEquals(BackgroundWalletState.READY, preparer.prepare())

        verify(exactly = 1) { userManager.initUserLevel(UserManager.MAIN_USER_LEVEL) }
    }

    @Test
    fun prepare_hiddenWalletPin_loadsNothing() = runTest(dispatcher) {
        setPinLevels(UserManager.MAIN_USER_LEVEL, -1)

        assertEquals(BackgroundWalletState.NOTHING_TO_MONITOR, preparer.prepare())

        verify(exactly = 0) { userManager.initUserLevel(any()) }
    }

    @Test
    fun prepare_unlockedWhileWaitingForLock_leavesLevelToSession() = runTest(dispatcher) {
        coEvery { levelChangeLock.lock.withLock<Any?>(any()) } coAnswers {
            openWallet(-1)
            firstArg<suspend () -> Any?>().invoke()
        }

        assertEquals(BackgroundWalletState.READY, preparer.prepare())

        verify(exactly = 0) { userManager.initUserLevel(any()) }
        assertEquals(-1, levelFlow.value)
    }

    @Test
    fun prepare_duressPinBeforeUnlock_loadsNothing() = runTest(dispatcher) {
        setPinLevels(UserManager.MAIN_USER_LEVEL, 1)

        assertEquals(BackgroundWalletState.NOTHING_TO_MONITOR, preparer.prepare())

        assertEquals(UserManager.DEFAULT_USER_LEVEL, levelFlow.value)
    }

    @Test
    fun prepare_duressPinAfterUnlock_keepsMonitoring() = runTest(dispatcher) {
        setPinLevels(UserManager.MAIN_USER_LEVEL, 1)
        openWallet(UserManager.MAIN_USER_LEVEL)

        assertEquals(BackgroundWalletState.READY, preparer.prepare())
    }

    @Test
    fun prepare_noPin_waitsForAppToLoadWallet() = runTest(dispatcher) {
        every { pinComponent.isPinSet } returns false
        launch {
            delay(5_000)
            openWallet(UserManager.MAIN_USER_LEVEL)
        }

        assertEquals(BackgroundWalletState.READY, preparer.prepare())

        verify(exactly = 0) { userManager.initUserLevel(any()) }
    }

    @Test
    fun prepare_noPinAndWalletNeverLoads_notReady() = runTest(dispatcher) {
        every { pinComponent.isPinSet } returns false

        assertEquals(BackgroundWalletState.NOT_READY, preparer.prepare())
    }

    @Test
    fun prepare_loadThrows_rollsBackAndNextCallSucceeds() = runTest(dispatcher) {
        every { userManager.initUserLevel(any()) } answers {
            levelFlow.value = firstArg()
            error("keystore is not ready")
        } andThenAnswer { openWallet(firstArg()) }

        assertEquals(BackgroundWalletState.NOT_READY, preparer.prepare())
        assertEquals(UserManager.DEFAULT_USER_LEVEL, levelFlow.value)

        assertEquals(BackgroundWalletState.READY, preparer.prepare())
    }

    @Test
    fun prepare_accountsLoadedPartially_rollsBackAndNextCallSucceeds() = runTest(dispatcher) {
        every { accountManager.accountCountAtLevel(UserManager.MAIN_USER_LEVEL) } returnsMany listOf(2, 1)

        assertEquals(BackgroundWalletState.NOT_READY, preparer.prepare())

        assertEquals(UserManager.DEFAULT_USER_LEVEL, levelFlow.value)
        assertTrue(accounts.isEmpty())

        assertEquals(BackgroundWalletState.READY, preparer.prepare())
        assertEquals(emptyList<String>(), levelChangesOutsideLock)
    }

    @Test
    fun prepare_noAccounts_nothingToMonitor() = runTest(dispatcher) {
        every { accountManager.accountCountAtLevel(UserManager.MAIN_USER_LEVEL) } returns 0
        every { userManager.initUserLevel(any()) } answers { levelFlow.value = firstArg() }

        assertEquals(BackgroundWalletState.NOTHING_TO_MONITOR, preparer.prepare())
    }

    @Test
    fun prepare_noMonitoredChains_nothingToMonitor() = runTest(dispatcher) {
        every { localStorage.pushEnabledBlockchainUids } returns emptySet()

        assertEquals(BackgroundWalletState.NOTHING_TO_MONITOR, preparer.prepare())
    }

    @Test
    fun prepare_protectedTangemAccount_nothingToMonitor() = runTest(dispatcher) {
        every { hardwareCardVerificationStorage.isVerificationEnabled(account.id) } returns true

        assertEquals(BackgroundWalletState.NOTHING_TO_MONITOR, preparer.prepare())
    }

    @Test
    fun prepare_premiumNotCachedYet_usesFreshCheck() = runTest(dispatcher) {
        every { checkPremiumUseCase.getPremiumType() } returns PremiumType.NONE
        coEvery { checkPremiumUseCase.update() } returns PremiumType.PIRATE

        assertEquals(BackgroundWalletState.READY, preparer.prepare())
    }

    @Test
    fun prepare_premiumCheckHangs_notReady() = runTest(dispatcher) {
        every { checkPremiumUseCase.getPremiumType() } returns PremiumType.NONE
        coEvery { checkPremiumUseCase.update() } coAnswers { awaitCancellation() }

        assertEquals(BackgroundWalletState.NOT_READY, preparer.prepare())
    }

    @Test
    fun prepare_notPremium_nothingToMonitor() = runTest(dispatcher) {
        every { checkPremiumUseCase.getPremiumType() } returns PremiumType.NONE
        coEvery { checkPremiumUseCase.update() } returns PremiumType.NONE

        assertEquals(BackgroundWalletState.NOTHING_TO_MONITOR, preparer.prepare())
    }

    @Test
    fun prepare_adaptersAppearLater_waitsForThem() = runTest(dispatcher) {
        openWallet(UserManager.MAIN_USER_LEVEL)
        adaptersFlow.value = emptyMap()
        launch {
            delay(5_000)
            adaptersFlow.value = readyAdapters()
        }

        assertEquals(BackgroundWalletState.READY, preparer.prepare())

        assertEquals(5_000, currentTime)
    }

    @Test
    fun prepare_adaptersNeverAppear_stillReady() = runTest(dispatcher) {
        openWallet(UserManager.MAIN_USER_LEVEL)
        adaptersFlow.value = emptyMap()

        assertEquals(BackgroundWalletState.READY, preparer.prepare())
    }

    private fun recordOutsideLock(call: String) {
        if (!levelChangeLock.held) levelChangesOutsideLock += call
    }

    private fun setPinLevels(vararg levels: Int) {
        every { pinComponent.isPinSet } returns true
        every { pinComponent.getAllPinLevels() } returns levels.toList()
    }

    private fun openWallet(level: Int) {
        levelFlow.value = level
        accounts = listOf(account)
        walletsAccountIdFlow.value = account.id
        adaptersFlow.value = readyAdapters()
    }

    private fun readyAdapters() = mapOf(wallet.transactionSource to mockk<ITransactionsAdapter>())
}

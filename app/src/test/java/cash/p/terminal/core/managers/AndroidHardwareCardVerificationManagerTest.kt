package cash.p.terminal.core.managers

import android.content.SharedPreferences
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.tangem.domain.AndroidNfcStateProvider
import cash.p.terminal.tangem.domain.usecase.VerifyTangemCardUseCase
import cash.p.terminal.tangem.domain.usecase.VerifyTangemCardUseCase.VerificationOutcome
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationResult
import cash.p.terminal.wallet.hardware.HardwareCardVerificationStorage
import io.horizontalsystems.core.BackgroundManager
import io.horizontalsystems.core.ExternalActivityGuard
import io.horizontalsystems.core.IPinComponent
import io.horizontalsystems.core.elapsedRealtimeMillis
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AndroidHardwareCardVerificationManagerTest {

    private val dispatcher = StandardTestDispatcher()
    private val testScope = TestScope(dispatcher)

    private val tangemA = hardwareAccount("acc-a", "Tangem A", "CARD-A")
    private val tangemB = hardwareAccount("acc-b", "Tangem B", "CARD-B")
    private val softwareAccount = Account(
        id = "acc-s",
        name = "Software",
        type = AccountType.EvmAddress("0x1234"),
        origin = AccountOrigin.Created,
        level = 0,
    )

    private val activeAccountStateFlow = MutableStateFlow<ActiveAccountState>(ActiveAccountState.ActiveAccount(tangemA))
    private var activeAccount: Account? = tangemA

    private val nfcEnabledFlow = MutableStateFlow(true)
    private val pinLockedFlow = MutableStateFlow(false)
    private var beforeEnterBackgroundListener: (() -> Unit)? = null

    private val storage = FakeVerificationStorage()
    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val verifyUseCase = mockk<VerifyTangemCardUseCase>()
    private val nfcStateProvider = mockk<AndroidNfcStateProvider>(relaxed = true)
    private val externalActivityGuard = ExternalActivityGuard()
    private val pinComponent = mockk<IPinComponent>(relaxed = true)
    private val backgroundManager = mockk<BackgroundManager>(relaxed = true)

    private lateinit var manager: AndroidHardwareCardVerificationManager

    @Before
    fun setUp() {
        every { accountManager.activeAccountStateFlow } returns activeAccountStateFlow
        every { accountManager.activeAccount } answers { activeAccount }
        every { accountManager.setActiveAccountId(any()) } answers {
            val id = firstArg<String?>()
            activeAccount = when (id) {
                tangemA.id -> tangemA
                tangemB.id -> tangemB
                softwareAccount.id -> softwareAccount
                else -> null
            }
            activeAccountStateFlow.value = ActiveAccountState.ActiveAccount(activeAccount)
        }
        every { nfcStateProvider.isNfcEnabledFlow } returns nfcEnabledFlow
        every { pinComponent.isLockedFlow } returns pinLockedFlow
        every { backgroundManager.addOnBeforeEnterBackgroundListener(any()) } answers {
            beforeEnterBackgroundListener = firstArg()
        }
    }

    private fun createManager(): AndroidHardwareCardVerificationManager =
        AndroidHardwareCardVerificationManager(
            accountManager = accountManager,
            storage = storage,
            verifyTangemCardUseCase = verifyUseCase,
            nfcStateProvider = nfcStateProvider,
            externalActivityGuard = externalActivityGuard,
            pinComponent = pinComponent,
            backgroundManager = backgroundManager,
            dispatcherProvider = TestDispatcherProvider(dispatcher, testScope),
        )

    @Test
    fun coldStart_protectedTangemAccountIsLockedSynchronously() = runTest(dispatcher) {
        storage.setVerificationEnabled(tangemA.id, true, setOf("key-a"))
        manager = createManager()
        advanceUntilIdle()

        assertTrue(manager.isActiveAccountLocked)
        assertTrue(manager.isAccountLocked(tangemA))
        assertTrue(manager.isAccountLocked(tangemA.id))
        assertEquals(HardwareCardLockState.LOCKED, manager.activeAccountLockStateFlow.value)
    }

    @Test
    fun verifyCard_wrongCardThenCancelOrNfcOff_resetsToLocked() = runTest(dispatcher) {
        storage.setVerificationEnabled(tangemA.id, true, setOf("key-a"))
        manager = createManager()
        advanceUntilIdle()

        coEvery { verifyUseCase.verifyAgainstPinnedKeys(setOf("key-a")) } returns VerificationOutcome.WrongCard
        assertEquals(HardwareCardVerificationResult.WRONG_CARD, manager.verifyCard(tangemA))
        advanceUntilIdle()
        assertEquals(HardwareCardLockState.WRONG_CARD, manager.activeAccountLockStateFlow.value)

        coEvery { verifyUseCase.verifyAgainstPinnedKeys(setOf("key-a")) } returns VerificationOutcome.CancelledOrFailed
        assertEquals(HardwareCardVerificationResult.CANCELLED_OR_FAILED, manager.verifyCard(tangemA))
        advanceUntilIdle()
        assertEquals(HardwareCardLockState.LOCKED, manager.activeAccountLockStateFlow.value)

        coEvery { verifyUseCase.verifyAgainstPinnedKeys(setOf("key-a")) } returns VerificationOutcome.WrongCard
        manager.verifyCard(tangemA)
        advanceUntilIdle()
        assertEquals(HardwareCardLockState.WRONG_CARD, manager.activeAccountLockStateFlow.value)

        nfcEnabledFlow.value = false
        advanceUntilIdle()
        assertEquals(HardwareCardLockState.LOCKED, manager.activeAccountLockStateFlow.value)
    }

    @Test
    fun enterBackground_emitsPopEventOnlyWhenTransitioningFromVerified() = runTest(dispatcher) {
        storage.setVerificationEnabled(tangemA.id, true, setOf("key-a"))
        manager = createManager()
        advanceUntilIdle()

        var popCount = 0
        val job = launch { manager.lockedFromUnlockedEvents.collect { popCount++ } }
        advanceUntilIdle()

        beforeEnterBackgroundListener?.invoke()
        advanceUntilIdle()
        assertEquals(0, popCount)

        coEvery {
            verifyUseCase.verifyAgainstPinnedKeys(setOf("key-a"))
        } returns VerificationOutcome.Matched(setOf("key-a"))
        assertEquals(HardwareCardVerificationResult.SUCCESS, manager.verifyCard(tangemA))
        advanceUntilIdle()
        assertFalse(manager.isActiveAccountLocked)

        beforeEnterBackgroundListener?.invoke()
        advanceUntilIdle()
        assertTrue(manager.isActiveAccountLocked)
        assertEquals(1, popCount)

        job.cancel()
    }

    @Test
    fun externalActivityGrace_honorsReturnAndLocksWhenExpired() = runTest(dispatcher) {
        storage.setVerificationEnabled(tangemA.id, true, setOf("key-a"))
        manager = createManager()
        var popCount = 0
        val job = launch { manager.lockedFromUnlockedEvents.collect { popCount++ } }

        coEvery {
            verifyUseCase.verifyAgainstPinnedKeys(setOf("key-a"))
        } returns VerificationOutcome.Matched(setOf("key-a"))
        manager.verifyCard(tangemA)
        advanceUntilIdle()

        externalActivityGuard.markExternalActivityLaunch()
        manager.onEnterBackground()
        assertFalse(manager.isActiveAccountLocked)

        manager.onWillEnterForeground()
        assertFalse(manager.isActiveAccountLocked)
        assertEquals(0, popCount)
        verify(exactly = 1) { nfcStateProvider.refresh() }

        val expiredStart = elapsedRealtimeMillis() - ExternalActivityGuard.GRACE_PERIOD_MS - 1_000L
        externalActivityGuard.markExternalActivityLaunch(nowMillis = expiredStart)
        assertTrue(externalActivityGuard.onEnterBackground(nowMillis = expiredStart + 500L))
        manager.onWillEnterForeground()
        advanceUntilIdle()

        assertTrue(manager.isActiveAccountLocked)
        assertEquals(1, popCount)
        verify(exactly = 2) { nfcStateProvider.refresh() }

        job.cancel()
    }

    @Test
    fun pinLock_clearsGuardAndLocksSessionWithPopEvent() = runTest(dispatcher) {
        storage.setVerificationEnabled(tangemA.id, true, setOf("key-a"))
        manager = createManager()
        var popCount = 0
        val job = launch { manager.lockedFromUnlockedEvents.collect { popCount++ } }

        coEvery {
            verifyUseCase.verifyAgainstPinnedKeys(setOf("key-a"))
        } returns VerificationOutcome.Matched(setOf("key-a"))
        manager.verifyCard(tangemA)
        externalActivityGuard.markExternalActivityLaunch(nowMillis = 1_000L)
        advanceUntilIdle()

        pinLockedFlow.value = true
        advanceUntilIdle()

        assertTrue(manager.isActiveAccountLocked)
        assertEquals(1, popCount)
        assertFalse(externalActivityGuard.onEnterBackground(nowMillis = 1_500L))

        job.cancel()
    }

    @Test
    fun accountSwitch_relocksPreviousAndSameIdMetadataUpdateKeepsVerified() = runTest(dispatcher) {
        storage.setVerificationEnabled(tangemA.id, true, setOf("key-a"))
        manager = createManager()
        coEvery {
            verifyUseCase.verifyAgainstPinnedKeys(setOf("key-a"))
        } returns VerificationOutcome.Matched(setOf("key-a"))
        manager.verifyCard(tangemA)
        advanceUntilIdle()
        assertFalse(manager.isActiveAccountLocked)

        activeAccount = tangemA.copy(name = "Renamed Tangem A")
        activeAccountStateFlow.value = ActiveAccountState.ActiveAccount(activeAccount)
        advanceUntilIdle()
        assertFalse(manager.isActiveAccountLocked)

        activeAccount = softwareAccount
        activeAccountStateFlow.value = ActiveAccountState.ActiveAccount(softwareAccount)
        advanceUntilIdle()
        assertTrue(manager.isAccountLocked(tangemA))

        activeAccount = tangemA
        activeAccountStateFlow.value = ActiveAccountState.ActiveAccount(tangemA)
        advanceUntilIdle()
        assertTrue(manager.isActiveAccountLocked)
    }

    @Test
    fun verifyAndActivateAccount_keepsTargetUnlockedAcrossAsyncCollection() = runTest(dispatcher) {
        storage.setVerificationEnabled(tangemB.id, true, setOf("key-b"))
        activeAccount = softwareAccount
        activeAccountStateFlow.value = ActiveAccountState.ActiveAccount(softwareAccount)
        manager = createManager()
        advanceUntilIdle()

        coEvery {
            verifyUseCase.verifyAgainstPinnedKeys(setOf("key-b"))
        } returns VerificationOutcome.Matched(setOf("key-b"))
        assertEquals(HardwareCardVerificationResult.SUCCESS, manager.verifyAndActivateAccount(tangemB))
        assertFalse(manager.isActiveAccountLocked)

        advanceUntilIdle()
        assertEquals(tangemB.id, activeAccount?.id)
        assertFalse(manager.isActiveAccountLocked)
        assertEquals(HardwareCardLockState.UNLOCKED, manager.activeAccountLockStateFlow.value)
    }

    @Test
    fun verifyAndActivateAccount_fromVerifiedTangemAToB_neverEmitsIntermediateLock() = runTest(dispatcher) {
        storage.setVerificationEnabled(tangemA.id, true, setOf("key-a"))
        storage.setVerificationEnabled(tangemB.id, true, setOf("key-b"))
        manager = createManager()
        coEvery {
            verifyUseCase.verifyAgainstPinnedKeys(setOf("key-a"))
        } returns VerificationOutcome.Matched(setOf("key-a"))
        assertEquals(HardwareCardVerificationResult.SUCCESS, manager.verifyCard(tangemA))
        advanceUntilIdle()

        val observed = mutableListOf<HardwareCardLockState>()
        val job = launch { manager.activeAccountLockStateFlow.collect { observed += it } }
        advanceUntilIdle()
        observed.clear()

        coEvery {
            verifyUseCase.verifyAgainstPinnedKeys(setOf("key-b"))
        } returns VerificationOutcome.Matched(setOf("key-b"))
        assertEquals(HardwareCardVerificationResult.SUCCESS, manager.verifyAndActivateAccount(tangemB))
        advanceUntilIdle()

        assertTrue(observed.all { it == HardwareCardLockState.UNLOCKED })
        assertTrue(manager.isAccountLocked(tangemA))
        assertFalse(manager.isAccountLocked(tangemB))
        job.cancel()
    }

    @Test
    fun setVerificationEnabled_enablingInactiveWalletPreservesActiveSession() = runTest(dispatcher) {
        storage.setVerificationEnabled(tangemA.id, true, setOf("key-a"))
        manager = createManager()
        coEvery {
            verifyUseCase.verifyAgainstPinnedKeys(setOf("key-a"))
        } returns VerificationOutcome.Matched(setOf("key-a"))
        manager.verifyCard(tangemA)
        advanceUntilIdle()

        coEvery { verifyUseCase.verifyForEnable(tangemB) } returns VerificationOutcome.Matched(setOf("key-b"))
        assertEquals(HardwareCardVerificationResult.SUCCESS, manager.setVerificationEnabled(tangemB, enabled = true))
        advanceUntilIdle()

        assertTrue(storage.isVerificationEnabled(tangemB.id))
        assertFalse(manager.isAccountLocked(tangemA))
        assertTrue(manager.isAccountLocked(tangemB))
    }

    @Test
    fun setVerificationEnabled_disableClearsStorageAndSession() = runTest(dispatcher) {
        storage.setVerificationEnabled(tangemA.id, true, setOf("key-a"))
        manager = createManager()
        coEvery {
            verifyUseCase.verifyAgainstPinnedKeys(setOf("key-a"))
        } returns VerificationOutcome.Matched(setOf("key-a"))
        manager.verifyCard(tangemA)
        advanceUntilIdle()

        assertEquals(HardwareCardVerificationResult.SUCCESS, manager.setVerificationEnabled(tangemA, enabled = false))
        advanceUntilIdle()

        assertFalse(storage.isVerificationEnabled(tangemA.id))
        assertTrue(storage.getPinnedWalletPublicKeys(tangemA.id).isEmpty())
        assertEquals(HardwareCardLockState.UNLOCKED, manager.activeAccountLockStateFlow.value)
    }

    @Test
    fun isAppLockedFlow_reflectsPinComponentLockState() = runTest(dispatcher) {
        manager = createManager()
        assertFalse(manager.isAppLockedFlow.value)

        pinLockedFlow.value = true
        advanceUntilIdle()
        assertTrue(manager.isAppLockedFlow.value)

        pinLockedFlow.value = false
        advanceUntilIdle()
        assertFalse(manager.isAppLockedFlow.value)
    }

    @Test
    fun setVerificationEnabled_zeroDbKeys_persistsPinsAndUnlocksWithBackupCard() = runTest(dispatcher) {
        manager = createManager()
        val pinnedKey = "wallet-key-a"
        coEvery { verifyUseCase.verifyForEnable(tangemA) } returns VerificationOutcome.Matched(setOf(pinnedKey))

        val enableResult = manager.setVerificationEnabled(tangemA, enabled = true)
        advanceUntilIdle()

        assertEquals(HardwareCardVerificationResult.SUCCESS, enableResult)
        assertTrue(storage.isVerificationEnabled(tangemA.id))
        assertEquals(setOf(pinnedKey), storage.getPinnedWalletPublicKeys(tangemA.id))
        assertFalse(manager.isActiveAccountLocked)

        manager.onEnterBackground()
        advanceUntilIdle()
        assertTrue(manager.isActiveAccountLocked)

        coEvery {
            verifyUseCase.verifyAgainstPinnedKeys(setOf(pinnedKey))
        } returns VerificationOutcome.Matched(setOf(pinnedKey))
        assertEquals(HardwareCardVerificationResult.SUCCESS, manager.verifyCard(tangemA))
        advanceUntilIdle()

        assertFalse(manager.isActiveAccountLocked)
        assertEquals(HardwareCardLockState.UNLOCKED, manager.activeAccountLockStateFlow.value)
    }

    @Test
    fun setVerificationEnabled_failedDisable_preservesEnabledStateAndPinnedKeys() = runTest(dispatcher) {
        val pinnedKeys = setOf("wallet-key-a")
        storage.setVerificationEnabled(tangemA.id, true, pinnedKeys)
        manager = createManager()
        advanceUntilIdle()

        coEvery { verifyUseCase.verifyAgainstPinnedKeys(pinnedKeys) } returns VerificationOutcome.WrongCard
        assertEquals(HardwareCardVerificationResult.WRONG_CARD, manager.setVerificationEnabled(tangemA, false))
        assertTrue(storage.isVerificationEnabled(tangemA.id))
        assertEquals(pinnedKeys, storage.getPinnedWalletPublicKeys(tangemA.id))

        coEvery { verifyUseCase.verifyAgainstPinnedKeys(pinnedKeys) } returns VerificationOutcome.CancelledOrFailed
        assertEquals(
            HardwareCardVerificationResult.CANCELLED_OR_FAILED,
            manager.setVerificationEnabled(tangemA, false),
        )
        assertTrue(storage.isVerificationEnabled(tangemA.id))
        assertEquals(pinnedKeys, storage.getPinnedWalletPublicKeys(tangemA.id))
    }

    @Test
    fun androidStorage_persistsRemovesAndClearsWithLocalStorageManager() {
        val prefs = InMemorySharedPreferences()
        val realStorage = AndroidHardwareCardVerificationStorage(prefs)
        val localStorage = LocalStorageManager(prefs, realStorage)

        realStorage.setVerificationEnabled(tangemA.id, true, setOf("AbCd"))
        realStorage.setVerificationEnabled(tangemB.id, true, setOf("Ef01"))

        assertEquals(setOf(tangemA.id, tangemB.id), realStorage.enabledAccountIdsFlow.value)
        assertTrue(realStorage.isVerificationEnabled(tangemA.id))
        assertEquals(setOf("abcd"), realStorage.getPinnedWalletPublicKeys(tangemA.id))

        val reloaded = AndroidHardwareCardVerificationStorage(prefs)
        assertEquals(setOf(tangemA.id, tangemB.id), reloaded.enabledAccountIdsFlow.value)
        assertEquals(setOf("abcd"), reloaded.getPinnedWalletPublicKeys(tangemA.id))

        realStorage.removeAccount(tangemA.id)
        assertEquals(setOf(tangemB.id), realStorage.enabledAccountIdsFlow.value)
        assertFalse(realStorage.isVerificationEnabled(tangemA.id))
        assertTrue(realStorage.getPinnedWalletPublicKeys(tangemA.id).isEmpty())

        localStorage.clear()
        assertEquals(emptySet(), realStorage.enabledAccountIdsFlow.value)
        assertFalse(realStorage.isVerificationEnabled(tangemB.id))
        assertTrue(realStorage.getPinnedWalletPublicKeys(tangemB.id).isEmpty())
    }

    @Test
    fun setLockOverlayVisible_updatesAppLockedFlowSynchronouslyWithPinState() = runTest(dispatcher) {
        manager = createManager()
        advanceUntilIdle()
        assertFalse(manager.isAppLockedFlow.value)

        manager.setLockOverlayVisible(true)
        assertTrue(manager.isAppLockedFlow.value)

        manager.setLockOverlayVisible(false)
        assertFalse(manager.isAppLockedFlow.value)

        pinLockedFlow.value = true
        advanceUntilIdle()
        assertTrue(manager.isAppLockedFlow.value)

        manager.setLockOverlayVisible(false)
        assertTrue(manager.isAppLockedFlow.value)
    }

    @Test
    fun androidStorage_concurrentUpdates_doNotLoseEnabledAccounts() {
        val prefs = InMemorySharedPreferences()
        val realStorage = AndroidHardwareCardVerificationStorage(prefs)
        val threads = (1..20).map { index ->
            Thread {
                realStorage.setVerificationEnabled("acc-$index", true, setOf("key-$index"))
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join(5_000L) }

        val expected = (1..20).map { "acc-$it" }.toSet()
        assertEquals(expected, realStorage.enabledAccountIdsFlow.value)
        assertEquals(expected, AndroidHardwareCardVerificationStorage(prefs).enabledAccountIdsFlow.value)
    }

    @Test
    fun verifyCard_relockedWhileScanInFlight_doesNotUnlockSession() = runTest(dispatcher) {
        storage.setVerificationEnabled(tangemA.id, true, setOf("key-a"))
        manager = createManager()
        val gate = CompletableDeferred<VerificationOutcome>()
        coEvery { verifyUseCase.verifyAgainstPinnedKeys(setOf("key-a")) } coAnswers { gate.await() }

        val verification = async { manager.verifyCard(tangemA) }
        advanceUntilIdle()

        manager.onEnterBackground()
        gate.complete(VerificationOutcome.Matched(setOf("key-a")))
        advanceUntilIdle()

        assertEquals(HardwareCardVerificationResult.CANCELLED_OR_FAILED, verification.await())
        assertTrue(manager.isActiveAccountLocked)
    }

    @Test
    fun verifyAndActivateAccount_relockedWhileScanInFlight_doesNotUnlockOrSwitchAccount() = runTest(dispatcher) {
        storage.setVerificationEnabled(tangemB.id, true, setOf("key-b"))
        manager = createManager()
        val gate = CompletableDeferred<VerificationOutcome>()
        coEvery { verifyUseCase.verifyAgainstPinnedKeys(setOf("key-b")) } coAnswers { gate.await() }

        val verification = async { manager.verifyAndActivateAccount(tangemB) }
        advanceUntilIdle()

        manager.onEnterBackground()
        gate.complete(VerificationOutcome.Matched(setOf("key-b")))
        advanceUntilIdle()

        assertEquals(HardwareCardVerificationResult.CANCELLED_OR_FAILED, verification.await())
        assertTrue(manager.isAccountLocked(tangemB))
        verify(exactly = 0) { accountManager.setActiveAccountId(tangemB.id) }
    }

    @Test
    fun setVerificationEnabled_relockedWhileScanInFlight_doesNotEnableOrUnlock() = runTest(dispatcher) {
        manager = createManager()
        val gate = CompletableDeferred<VerificationOutcome>()
        coEvery { verifyUseCase.verifyForEnable(tangemA) } coAnswers { gate.await() }

        val verification = async { manager.setVerificationEnabled(tangemA, true) }
        advanceUntilIdle()

        manager.onEnterBackground()
        gate.complete(VerificationOutcome.Matched(setOf("key-a")))
        advanceUntilIdle()

        assertEquals(HardwareCardVerificationResult.CANCELLED_OR_FAILED, verification.await())
        assertFalse(manager.isVerificationEnabled(tangemA.id))
    }

    private fun hardwareAccount(id: String, name: String, cardId: String) = Account(
        id = id,
        name = name,
        type = AccountType.HardwareCard(
            cardId = cardId,
            backupCardsCount = 1,
            walletPublicKey = "AABB",
            signedHashes = 0,
        ),
        origin = AccountOrigin.Created,
        level = 0,
    )

    private class FakeVerificationStorage : HardwareCardVerificationStorage {
        private val _enabledIds = MutableStateFlow<Set<String>>(emptySet())
        private val pinned = mutableMapOf<String, Set<String>>()

        override val enabledAccountIdsFlow: StateFlow<Set<String>> = _enabledIds.asStateFlow()

        override fun isVerificationEnabled(accountId: String): Boolean = accountId in _enabledIds.value

        override fun getPinnedWalletPublicKeys(accountId: String): Set<String> = pinned[accountId].orEmpty()

        override fun setVerificationEnabled(
            accountId: String,
            enabled: Boolean,
            pinnedWalletPublicKeys: Set<String>,
        ) {
            if (enabled) {
                _enabledIds.value += accountId
                pinned[accountId] = pinnedWalletPublicKeys
            } else {
                _enabledIds.value -= accountId
                pinned.remove(accountId)
            }
        }

        override fun removeAccount(accountId: String) {
            setVerificationEnabled(accountId, enabled = false)
        }
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (data[key] as? Set<*>)?.mapNotNull { it as? String }?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = key in data
        override fun edit(): SharedPreferences.Editor = Editor()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        private inner class Editor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String, value: String?) = apply { pending[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) =
                apply { pending[key] = values?.toSet() }
            override fun putInt(key: String, value: Int) = apply { pending[key] = value }
            override fun putLong(key: String, value: Long) = apply { pending[key] = value }
            override fun putFloat(key: String, value: Float) = apply { pending[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { pending[key] = value }
            override fun remove(key: String) = apply { pending[key] = null }
            override fun clear() = apply { clearAll = true; pending.clear() }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) data.clear()
                pending.forEach { (key, value) -> if (value == null) data.remove(key) else data[key] = value }
            }
        }
    }
}

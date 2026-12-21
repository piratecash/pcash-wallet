package cash.p.terminal.core.managers

import cash.p.terminal.tangem.domain.AndroidNfcStateProvider
import cash.p.terminal.tangem.domain.usecase.VerifyTangemCardUseCase
import cash.p.terminal.tangem.domain.usecase.VerifyTangemCardUseCase.VerificationOutcome
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.wallet.hardware.HardwareCardVerificationResult
import cash.p.terminal.wallet.hardware.HardwareCardVerificationStorage
import io.horizontalsystems.core.BackgroundManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.ExternalActivityGuard
import io.horizontalsystems.core.IPinComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

class AndroidHardwareCardVerificationManager(
    private val accountManager: IAccountManager,
    private val storage: HardwareCardVerificationStorage,
    private val verifyTangemCardUseCase: VerifyTangemCardUseCase,
    private val nfcStateProvider: AndroidNfcStateProvider,
    private val externalActivityGuard: ExternalActivityGuard,
    private val pinComponent: IPinComponent,
    backgroundManager: BackgroundManager,
    dispatcherProvider: DispatcherProvider,
) : HardwareCardVerificationManager {

    private data class SessionState(
        val verifiedAccountId: String? = null,
        val activatingAccountId: String? = null,
        val wrongCardAccountId: String? = null,
        val epoch: Long = 0L,
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.default)
    private val sessionState = MutableStateFlow(SessionState())
    private val _lockedFromUnlockedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    @Volatile
    private var lastActiveAccountId: String? = accountManager.activeAccount?.id
    @Volatile
    private var lockOverlayVisible: Boolean = false
    private val _isAppLockedFlow = MutableStateFlow(pinComponent.isLockedFlow.value)

    override val isSupported: Boolean = true
    override val isAppLockedFlow: StateFlow<Boolean> = _isAppLockedFlow.asStateFlow()
    override val nfcEnabledFlow: StateFlow<Boolean> = nfcStateProvider.isNfcEnabledFlow
    override val enabledAccountIdsFlow: StateFlow<Set<String>> = storage.enabledAccountIdsFlow
    override val lockedFromUnlockedEvents: Flow<Unit> = _lockedFromUnlockedEvents.asSharedFlow()

    override val activeAccountLockStateFlow: StateFlow<HardwareCardLockState> = combine(
        accountManager.activeAccountStateFlow,
        storage.enabledAccountIdsFlow,
        sessionState,
    ) { accountState, enabledIds, session ->
        val account = (accountState as? ActiveAccountState.ActiveAccount)?.account
        resolveLockState(account, enabledIds, session)
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = resolveLockState(
            account = accountManager.activeAccount,
            enabledIds = storage.enabledAccountIdsFlow.value,
            session = sessionState.value,
        ),
    )

    override val isActiveAccountLocked: Boolean
        get() = isAccountLocked(accountManager.activeAccount)

    init {
        backgroundManager.addOnBeforeEnterBackgroundListener { onEnterBackground() }

        scope.launch {
            nfcStateProvider.isNfcEnabledFlow.collect { enabled ->
                if (!enabled) {
                    sessionState.update { it.copy(wrongCardAccountId = null) }
                }
            }
        }

        scope.launch {
            pinComponent.isLockedFlow.collect { locked ->
                _isAppLockedFlow.value = locked || lockOverlayVisible
                if (locked) {
                    externalActivityGuard.clear()
                    lockSession(emitPopEvent = true)
                }
            }
        }

        scope.launch {
            accountManager.activeAccountStateFlow.collect { state ->
                if (state !is ActiveAccountState.ActiveAccount) return@collect
                val newId = state.account?.id
                if (newId == lastActiveAccountId) return@collect
                lastActiveAccountId = newId
                externalActivityGuard.clear()
                sessionState.update { current ->
                    val keptVerified = when (newId) {
                        null -> null
                        current.verifiedAccountId,
                        current.activatingAccountId,
                        -> newId
                        else -> null
                    }
                    SessionState(
                        verifiedAccountId = keptVerified,
                        activatingAccountId = null,
                        wrongCardAccountId = null,
                        epoch = current.epoch + 1,
                    )
                }
            }
        }
    }

    override fun isVerificationEnabled(accountId: String): Boolean =
        storage.isVerificationEnabled(accountId)

    override fun isAccountLocked(account: Account?): Boolean {
        if (account == null || account.type !is AccountType.HardwareCard) return false
        return isAccountLocked(account.id)
    }

    override fun isAccountLocked(accountId: String): Boolean {
        if (!storage.isVerificationEnabled(accountId)) return false
        val current = sessionState.value
        return current.verifiedAccountId != accountId && current.activatingAccountId != accountId
    }

    override fun onWillEnterForeground() {
        nfcStateProvider.refresh()
        if (!externalActivityGuard.onWillEnterForeground()) {
            lockSession(emitPopEvent = true)
        }
    }

    override fun onEnterBackground() {
        if (!externalActivityGuard.onEnterBackground()) {
            lockSession(emitPopEvent = true)
        }
    }

    override fun setLockOverlayVisible(visible: Boolean) {
        lockOverlayVisible = visible
        _isAppLockedFlow.value = pinComponent.isLockedFlow.value || visible
    }

    override suspend fun verifyCard(account: Account): HardwareCardVerificationResult {
        if (account.type !is AccountType.HardwareCard) {
            return HardwareCardVerificationResult.CANCELLED_OR_FAILED
        }
        val startEpoch = sessionState.value.epoch
        val pinnedKeys = storage.getPinnedWalletPublicKeys(account.id)
        val outcome = scanCardForAccount(account, pinnedKeys)
        if (outcome == VerificationOutcome.AlreadyInProgress) {
            return HardwareCardVerificationResult.ALREADY_IN_PROGRESS
        }
        val isActive = account.id == accountManager.activeAccount?.id
        return when (outcome) {
            is VerificationOutcome.Matched -> {
                if (isActive) {
                    val committed = tryCommitSession(startEpoch) {
                        SessionState(verifiedAccountId = account.id, wrongCardAccountId = null, epoch = it.epoch)
                    }
                    if (!committed) return HardwareCardVerificationResult.CANCELLED_OR_FAILED
                } else if (isSessionInvalidated(startEpoch)) {
                    return HardwareCardVerificationResult.CANCELLED_OR_FAILED
                }
                pinIfMissing(account.id, pinnedKeys, outcome.walletPublicKeys)
                HardwareCardVerificationResult.SUCCESS
            }

            VerificationOutcome.WrongCard -> {
                if (isSessionInvalidated(startEpoch)) return HardwareCardVerificationResult.CANCELLED_OR_FAILED
                if (isActive) {
                    tryCommitSession(startEpoch) { it.copy(wrongCardAccountId = account.id) }
                }
                HardwareCardVerificationResult.WRONG_CARD
            }

            VerificationOutcome.CancelledOrFailed,
            VerificationOutcome.NfcDisabled,
            -> {
                if (isActive) {
                    tryCommitSession(startEpoch) { current ->
                        if (current.wrongCardAccountId == account.id) {
                            current.copy(wrongCardAccountId = null)
                        } else {
                            current
                        }
                    }
                }
                outcome.toResult()
            }

            VerificationOutcome.AlreadyInProgress -> HardwareCardVerificationResult.ALREADY_IN_PROGRESS
        }
    }

    override suspend fun verifyAndActivateAccount(account: Account): HardwareCardVerificationResult {
        if (account.type !is AccountType.HardwareCard) {
            return HardwareCardVerificationResult.CANCELLED_OR_FAILED
        }
        val startEpoch = sessionState.value.epoch
        val pinnedKeys = storage.getPinnedWalletPublicKeys(account.id)
        val outcome = scanCardForAccount(account, pinnedKeys)
        if (outcome is VerificationOutcome.Matched) {
            // Keep the current wallet verified while the active-account switch completes so combine never flashes LOCKED.
            val committed = tryCommitSession(startEpoch) {
                it.copy(activatingAccountId = account.id, wrongCardAccountId = null)
            }
            if (!committed) return HardwareCardVerificationResult.CANCELLED_OR_FAILED
            pinIfMissing(account.id, pinnedKeys, outcome.walletPublicKeys)
            accountManager.setActiveAccountId(account.id)
            if (accountManager.activeAccount?.id != account.id) {
                sessionState.update { current ->
                    if (current.activatingAccountId == account.id) {
                        current.copy(activatingAccountId = null)
                    } else {
                        current
                    }
                }
            }
        }
        return outcome.toResult()
    }

    override suspend fun setVerificationEnabled(
        account: Account,
        enabled: Boolean,
    ): HardwareCardVerificationResult {
        if (account.type !is AccountType.HardwareCard) {
            return HardwareCardVerificationResult.CANCELLED_OR_FAILED
        }
        val startEpoch = sessionState.value.epoch
        val outcome = if (enabled) {
            verifyTangemCardUseCase.verifyForEnable(account)
        } else {
            scanCardForAccount(account, storage.getPinnedWalletPublicKeys(account.id))
        }
        if (outcome is VerificationOutcome.Matched) {
            if (isSessionInvalidated(startEpoch)) {
                return HardwareCardVerificationResult.CANCELLED_OR_FAILED
            }
            applyVerificationSetting(account.id, enabled, outcome.walletPublicKeys, startEpoch)
        }
        return outcome.toResult()
    }

    private suspend fun scanCardForAccount(
        account: Account,
        pinnedKeys: Set<String>,
    ): VerificationOutcome = if (pinnedKeys.isNotEmpty()) {
        verifyTangemCardUseCase.verifyAgainstPinnedKeys(pinnedKeys)
    } else {
        verifyTangemCardUseCase.verifyForEnable(account)
    }

    private fun pinIfMissing(accountId: String, pinnedKeys: Set<String>, scannedKeys: Set<String>) {
        if (pinnedKeys.isEmpty() && storage.isVerificationEnabled(accountId)) {
            storage.setVerificationEnabled(accountId, true, scannedKeys)
        }
    }

    private fun applyVerificationSetting(
        accountId: String,
        enabled: Boolean,
        walletPublicKeys: Set<String>,
        startEpoch: Long,
    ) {
        if (enabled) {
            storage.setVerificationEnabled(accountId, true, walletPublicKeys)
            if (accountId == accountManager.activeAccount?.id) {
                tryCommitSession(startEpoch) {
                    SessionState(verifiedAccountId = accountId, wrongCardAccountId = null, epoch = it.epoch)
                }
            }
        } else {
            storage.setVerificationEnabled(accountId, false)
            sessionState.update { current ->
                SessionState(
                    verifiedAccountId = current.verifiedAccountId.takeUnless { it == accountId },
                    wrongCardAccountId = current.wrongCardAccountId.takeUnless { it == accountId },
                    epoch = current.epoch,
                )
            }
        }
    }

    private fun isSessionInvalidated(startEpoch: Long): Boolean =
        sessionState.value.epoch != startEpoch || pinComponent.isLockedFlow.value || lockOverlayVisible

    private fun tryCommitSession(
        startEpoch: Long,
        transform: (SessionState) -> SessionState,
    ): Boolean {
        while (true) {
            val current = sessionState.value
            if (current.epoch != startEpoch || pinComponent.isLockedFlow.value || lockOverlayVisible) {
                return false
            }
            if (sessionState.compareAndSet(current, transform(current))) {
                return true
            }
        }
    }

    private fun lockSession(emitPopEvent: Boolean) {
        val activeAccount = accountManager.activeAccount
        val previous = sessionState.getAndUpdate { SessionState(epoch = it.epoch + 1) }
        val wasVerified = emitPopEvent &&
            activeAccount != null &&
            activeAccount.type is AccountType.HardwareCard &&
            storage.isVerificationEnabled(activeAccount.id) &&
            previous.verifiedAccountId == activeAccount.id
        if (wasVerified) {
            _lockedFromUnlockedEvents.tryEmit(Unit)
        }
    }

    private fun resolveLockState(
        account: Account?,
        enabledIds: Set<String>,
        session: SessionState,
    ): HardwareCardLockState {
        if (account == null || account.type !is AccountType.HardwareCard || account.id !in enabledIds) {
            return HardwareCardLockState.UNLOCKED
        }
        return when {
            session.verifiedAccountId == account.id || session.activatingAccountId == account.id ->
                HardwareCardLockState.UNLOCKED
            session.wrongCardAccountId == account.id -> HardwareCardLockState.WRONG_CARD
            else -> HardwareCardLockState.LOCKED
        }
    }

    private fun VerificationOutcome.toResult(): HardwareCardVerificationResult = when (this) {
        is VerificationOutcome.Matched -> HardwareCardVerificationResult.SUCCESS
        VerificationOutcome.WrongCard -> HardwareCardVerificationResult.WRONG_CARD
        VerificationOutcome.CancelledOrFailed -> HardwareCardVerificationResult.CANCELLED_OR_FAILED
        VerificationOutcome.NfcDisabled -> HardwareCardVerificationResult.NFC_DISABLED
        VerificationOutcome.AlreadyInProgress -> HardwareCardVerificationResult.ALREADY_IN_PROGRESS
    }
}

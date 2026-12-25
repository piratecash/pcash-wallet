package cash.p.terminal.wallet.hardware

import cash.p.terminal.wallet.Account
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface HardwareCardVerificationStorage {
    val enabledAccountIdsFlow: StateFlow<Set<String>>
    fun isVerificationEnabled(accountId: String): Boolean
    fun getPinnedWalletPublicKeys(accountId: String): Set<String>
    fun setVerificationEnabled(
        accountId: String,
        enabled: Boolean,
        pinnedWalletPublicKeys: Set<String> = emptySet(),
    )
    fun removeAccount(accountId: String)
}

enum class HardwareCardLockState {
    UNLOCKED,
    LOCKED,
    WRONG_CARD,
}

enum class HardwareCardVerificationResult {
    SUCCESS,
    WRONG_CARD,
    CANCELLED_OR_FAILED,
    NFC_DISABLED,
    ALREADY_IN_PROGRESS,
}

interface HardwareCardVerificationManager {
    val isSupported: Boolean
    val isAppLockedFlow: StateFlow<Boolean>
    val nfcEnabledFlow: StateFlow<Boolean>
    val activeAccountLockStateFlow: StateFlow<HardwareCardLockState>
    val isActiveAccountLocked: Boolean
    val lockedFromUnlockedEvents: Flow<Unit>
    val enabledAccountIdsFlow: StateFlow<Set<String>>
    fun isVerificationEnabled(accountId: String): Boolean
    fun isAccountLocked(account: Account?): Boolean
    fun isAccountLocked(accountId: String): Boolean
    fun onWillEnterForeground()
    fun onEnterBackground()
    fun setLockOverlayVisible(visible: Boolean)
    suspend fun verifyCard(account: Account): HardwareCardVerificationResult
    suspend fun verifyAndActivateAccount(account: Account): HardwareCardVerificationResult
    suspend fun setVerificationEnabled(account: Account, enabled: Boolean): HardwareCardVerificationResult
}

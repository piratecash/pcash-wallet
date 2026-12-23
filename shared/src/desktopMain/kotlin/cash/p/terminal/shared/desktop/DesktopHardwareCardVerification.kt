package cash.p.terminal.shared.desktop

import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.wallet.hardware.HardwareCardVerificationResult
import cash.p.terminal.wallet.hardware.HardwareCardVerificationStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

internal class DesktopHardwareCardVerificationStorage : HardwareCardVerificationStorage {
    override val enabledAccountIdsFlow: StateFlow<Set<String>> = MutableStateFlow(emptySet())

    override fun isVerificationEnabled(accountId: String): Boolean = false

    override fun getPinnedWalletPublicKeys(accountId: String): Set<String> = emptySet()

    override fun setVerificationEnabled(
        accountId: String,
        enabled: Boolean,
        pinnedWalletPublicKeys: Set<String>,
    ) = Unit

    override fun removeAccount(accountId: String) = Unit
}

internal class DesktopHardwareCardVerificationManager : HardwareCardVerificationManager {
    override val isSupported: Boolean = false
    override val isAppLockedFlow: StateFlow<Boolean> = MutableStateFlow(false)
    override val nfcEnabledFlow: StateFlow<Boolean> = MutableStateFlow(false)
    override val activeAccountLockStateFlow: StateFlow<HardwareCardLockState> =
        MutableStateFlow(HardwareCardLockState.UNLOCKED)
    override val isActiveAccountLocked: Boolean = false
    override val lockedFromUnlockedEvents: Flow<Unit> = emptyFlow()
    override val enabledAccountIdsFlow: StateFlow<Set<String>> = MutableStateFlow(emptySet())

    override fun isVerificationEnabled(accountId: String): Boolean = false

    override fun isAccountLocked(account: Account?): Boolean = false

    override fun isAccountLocked(accountId: String): Boolean = false

    override fun onWillEnterForeground() = Unit

    override fun onEnterBackground() = Unit

    override fun setLockOverlayVisible(visible: Boolean) = Unit

    override suspend fun verifyCard(account: Account): HardwareCardVerificationResult =
        HardwareCardVerificationResult.CANCELLED_OR_FAILED

    override suspend fun verifyAndActivateAccount(account: Account): HardwareCardVerificationResult =
        HardwareCardVerificationResult.CANCELLED_OR_FAILED

    override suspend fun setVerificationEnabled(
        account: Account,
        enabled: Boolean,
    ): HardwareCardVerificationResult = HardwareCardVerificationResult.CANCELLED_OR_FAILED
}

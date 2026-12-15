package cash.p.terminal.modules.settings.security.passcode

import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.ILocalStorage
import cash.p.terminal.core.managers.BalanceHiddenManager
import cash.p.terminal.core.managers.BalanceHideOnFlipManager
import cash.p.terminal.core.managers.TransactionHiddenManager
import cash.p.terminal.modules.calculator.domain.CalculatorModeService
import cash.p.terminal.tangem.domain.sdk.CardSdkConfigRepository
import cash.p.terminal.wallet.managers.TransactionDisplayLevel
import cash.p.terminal.wallet.managers.UserManager
import io.horizontalsystems.core.IPinComponent
import io.horizontalsystems.core.ISystemInfoManager
import io.horizontalsystems.core.ViewModelUiState
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactive.asFlow
import org.jetbrains.compose.resources.StringResource

class SecuritySettingsViewModel(
    private val cardSdkConfigRepository: CardSdkConfigRepository,
    private val systemInfoManager: ISystemInfoManager,
    private val pinComponent: IPinComponent,
    private val balanceHiddenManager: BalanceHiddenManager,
    private val balanceHideOnFlipManager: BalanceHideOnFlipManager,
    private val localStorage: ILocalStorage,
    private val transactionHiddenManager: TransactionHiddenManager,
    private val calculatorModeService: CalculatorModeService,
    private val userManager: UserManager,
) : ViewModelUiState<SecuritySettingsUiState>() {

    val biometricSettingsVisible = systemInfoManager.biometricAuthSupported

    private var pinEnabled = pinComponent.isPinSet
    private var duressPinEnabled = pinComponent.isDuressPinSet()
    private var balanceAutoHideEnabled = balanceHiddenManager.balanceAutoHidden
    private var balanceHideOnFlipEnabled = balanceHideOnFlipManager.enabled.value

    // Snapshot at VM creation so the "New" pill stays visible during the session that first
    // opens Security, then never reappears (securityFlipFeatureSeen is set true below).
    private val showFlipNewDot = !localStorage.securityFlipFeatureSeen

    init {
        localStorage.securityFlipFeatureSeen = true

        viewModelScope.launch {
            pinComponent.pinSetFlowable.asFlow().collect {
                pinEnabled = pinComponent.isPinSet
                duressPinEnabled = pinComponent.isDuressPinSet()
                emitState()
            }
        }
    }

    override fun createState() = SecuritySettingsUiState(
        pinEnabled = pinEnabled,
        pinDisableAllowed = pinComponent.canDisablePin(),
        biometricsEnabled = pinComponent.isBiometricAuthEnabled,
        duressPinEnabled = duressPinEnabled,
        duressAvailable = pinComponent.isDuressAvailable(),
        // Inside a duress or a hidden wallet the warning would tell that another wallet exists.
        warnAboutPushOnDuress = localStorage.pushNotificationsEnabled &&
            userManager.getUserLevel() == UserManager.MAIN_USER_LEVEL,
        balanceAutoHideEnabled = balanceAutoHideEnabled,
        balanceHideOnFlipEnabled = balanceHideOnFlipEnabled,
        balanceHideOnFlipSupported = balanceHideOnFlipManager.isSupported,
        showFlipNewDot = showFlipNewDot,
        transactionAutoHideEnabled = transactionHiddenManager.transactionHiddenFlow.value.transactionHidden,
        displayLevel = transactionHiddenManager.transactionHiddenFlow.value.transactionDisplayLevel,
        transactionAutoHideSeparatePinExists =
            transactionHiddenManager.transactionHiddenFlow.value.transactionAutoHidePinExists,
        autoLockIntervalName = localStorage.autoLockInterval.title,
        transferPasscodeEnabled = localStorage.transferPasscodeEnabled,
        isSaveAccessCodeForHardwareWalletEnabled = cardSdkConfigRepository.isBiometricsRequestPolicy,
        isSystemPinRequired = localStorage.isSystemPinRequired,
        isDeviceSecure = systemInfoManager.isDeviceSecure,
        isSystemPinRequiredEnabled = !localStorage.isSystemPinRequired
    )

    fun enableBiometrics() {
        pinComponent.isBiometricAuthEnabled = true
        emitState()
    }

    fun onTransferPasscodeEnabledChange(enabled: Boolean) {
        localStorage.transferPasscodeEnabled = enabled
        emitState()
    }

    fun onTransactionAutoHideEnabledChange(enabled: Boolean, emitState: Boolean = true) {
        transactionHiddenManager.setAutoHideEnabled(enabled)
        if (emitState) {
            emitState()
        }
    }

    fun onDisableTransactionAutoHidePin() {
        transactionHiddenManager.clearSeparatePin()
        if (balanceHiddenManager.balanceAutoHidden) {
            balanceHiddenManager.setBalanceAutoHidden(false)
        }
        if (!pinComponent.isPinSet) {
            transactionHiddenManager.setTransactionHideEnabled(false)
        }
        emitState()
    }

    fun disableBiometrics() {
        pinComponent.isBiometricAuthEnabled = false
        emitState()
    }

    fun disablePin() {
        calculatorModeService.disable()
        pinComponent.disablePin()
        if (localStorage.transactionHideSecretPin == null) {
            onTransactionAutoHideEnabledChange(enabled = false, emitState = false)
        }
        pinComponent.isBiometricAuthEnabled = false
        localStorage.transferPasscodeEnabled = false
        emitState()
    }

    fun disableDuressPin() {
        pinComponent.disableDuressPin()
        emitState()
    }

    fun disablePushNotifications() {
        localStorage.pushNotificationsEnabled = false
        emitState()
    }

    fun onSetBalanceAutoHidden(enabled: Boolean) {
        balanceAutoHideEnabled = enabled
        emitState()
        balanceHiddenManager.setBalanceAutoHidden(enabled)
    }

    fun onSetBalanceHideOnFlip(enabled: Boolean) {
        balanceHideOnFlipEnabled = enabled
        emitState()
        balanceHideOnFlipManager.setEnabled(enabled)
    }

    fun update() {
        emitState()
    }

    fun enableSaveAccessCodeForHardwareWallet(enabled: Boolean) {
        cardSdkConfigRepository.isBiometricsRequestPolicy = enabled
        emitState()
    }

    fun onSystemPinRequiredChange(enabled: Boolean) {
        localStorage.isSystemPinRequired = enabled
        emitState()
    }
}

data class SecuritySettingsUiState(
    val pinEnabled: Boolean,
    val pinDisableAllowed: Boolean,
    val biometricsEnabled: Boolean,
    val duressPinEnabled: Boolean,
    val duressAvailable: Boolean,
    val warnAboutPushOnDuress: Boolean,
    val balanceAutoHideEnabled: Boolean,
    val balanceHideOnFlipEnabled: Boolean,
    val balanceHideOnFlipSupported: Boolean,
    val showFlipNewDot: Boolean,
    val transactionAutoHideEnabled: Boolean,
    val displayLevel: TransactionDisplayLevel,
    val transactionAutoHideSeparatePinExists: Boolean,
    val transferPasscodeEnabled: Boolean,
    val autoLockIntervalName: StringResource,
    val isSaveAccessCodeForHardwareWalletEnabled: Boolean,
    val isSystemPinRequired: Boolean,
    val isDeviceSecure: Boolean,
    val isSystemPinRequiredEnabled: Boolean,
)

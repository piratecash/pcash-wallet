package cash.p.terminal.modules.main

import android.content.Intent
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.ILocalStorage
import cash.p.terminal.core.managers.DefaultUserManager
import cash.p.terminal.modules.calculator.domain.CalculatorModeService
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.managers.UserManager
import com.reown.walletkit.client.Wallet
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IKeyStoreManager
import io.horizontalsystems.core.ILoginRecordRepository
import io.horizontalsystems.core.IPinComponent
import io.horizontalsystems.core.ISystemInfoManager
import io.horizontalsystems.core.entities.AutoDeletePeriod
import io.horizontalsystems.core.security.KeyStoreValidationError
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivityViewModel(
    private val userManager: DefaultUserManager,
    private val accountManager: IAccountManager,
    private val systemInfoManager: ISystemInfoManager,
    private val localStorage: ILocalStorage,
    private val checkPremiumUseCase: CheckPremiumUseCase,
    private val calculatorModeService: CalculatorModeService,
    private val dispatcherProvider: DispatcherProvider,
    pinComponent: IPinComponent,
    private val keyStoreManager: IKeyStoreManager,
    private val loginRecordRepository: ILoginRecordRepository,
) : ViewModel() {

    private val logger = Logger.withTag("MainActivityViewModel")

    val isLockedFlow = pinComponent.isLockedFlow

    // Survives configuration changes only: pages hold live state a killed process loses, so a new
    // process starts over at the root.
    val navBackStack = NavBackStack<HSPage>(MainPage())

    val navigateToMainLiveData = MutableLiveData(false)
    val wcEvent = MutableLiveData<Wallet.Model?>()

    val intentLiveData = MutableLiveData<Intent?>()

    init {
        viewModelScope.launch {
            combine(userManager.currentUserLevelFlow, isLockedFlow) { level, isLocked ->
                level.takeIf { it != UserManager.DEFAULT_USER_LEVEL && !isLocked }
            }.distinctUntilChanged()
                .filterNotNull()
                .collect { level ->
                    launch { updatePremiumStatus() }
                    launch { cleanupExpiredLoginRecords(level) }
                }
        }
        viewModelScope.launch {
            // Only real user-initiated level changes pop to main.
            // Startup-time level initialization doesn't emit here, so it can't close deeplink sheets.
            userManager.userLevelChangedFlow.collect {
                navigateToMainLiveData.postValue(true)
            }
        }
        viewModelScope.launch {
            WCDelegate.walletEvents.collect {
                wcEvent.postValue(it)
            }
        }
    }

    private suspend fun updatePremiumStatus() {
        try {
            withContext(dispatcherProvider.io) {
                if (!checkPremiumUseCase.update().isPremium()) {
                    calculatorModeService.revokeIfMainPremiumLost()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // An optional refresh: no failure of it may cancel the unlock collector.
            logger.e(e) { "Failed to refresh premium status" }
        }
    }

    private suspend fun cleanupExpiredLoginRecords(level: Int) {
        val period = AutoDeletePeriod.fromValue(localStorage.getAutoDeleteLogsPeriod(level))
        if (period != AutoDeletePeriod.NEVER) {
            loginRecordRepository.deleteExpired(level, period)
        }
    }

    fun setIntent(intent: Intent) {
        intentLiveData.postValue(intent)
    }

    fun intentHandled() {
        intentLiveData.postValue(null)
    }

    fun onWcEventHandled() {
        wcEvent.postValue(null)
    }

    fun validate() {
        if (systemInfoManager.isSystemLockOff) {
            throw MainScreenValidationError.NoSystemLock()
        }

        try {
            keyStoreManager.validateKeyStore()
        } catch (e: KeyStoreValidationError.UserNotAuthenticated) {
            throw MainScreenValidationError.UserAuthentication()
        } catch (e: KeyStoreValidationError.KeyIsInvalid) {
            throw MainScreenValidationError.KeyInvalidated()
        } catch (e: RuntimeException) {
            throw MainScreenValidationError.KeystoreRuntimeException()
        }

        if (accountManager.isAccountsEmpty && !localStorage.mainShowedOnce) {
            throw MainScreenValidationError.Welcome()
        }
    }

    fun onNavigatedToMain() {
        navigateToMainLiveData.postValue(false)
    }

    fun selectBalanceTabOnNextLaunch() {
        localStorage.selectBalanceTabOnNextLaunch = true
    }
}

sealed class MainScreenValidationError : Exception() {
    class Welcome : MainScreenValidationError()
    class NoSystemLock : MainScreenValidationError()
    class KeyInvalidated : MainScreenValidationError()
    class UserAuthentication : MainScreenValidationError()
    class KeystoreRuntimeException : MainScreenValidationError()
}

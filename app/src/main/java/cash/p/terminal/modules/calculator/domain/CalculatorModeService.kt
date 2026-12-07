package cash.p.terminal.modules.calculator.domain

import cash.p.terminal.core.ILocalStorage
import cash.p.terminal.modules.settings.appearance.AppIcon
import cash.p.terminal.modules.settings.appearance.AppIconService
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.IPinComponent

class CalculatorModeService(
    private val localStorage: ILocalStorage,
    private val appIconService: AppIconService,
    private val pinComponent: IPinComponent,
    private val checkPremiumUseCase: CheckPremiumUseCase,
) {
    private val logger = Logger.withTag("CalculatorModeService")

    fun enable(
        pinExistedBefore: Boolean,
        disablePushNotifications: Boolean = false,
    ) {
        if (localStorage.isCalculatorModeEnabled) return

        if (disablePushNotifications) {
            localStorage.pushNotificationsEnabled = false
        }
        localStorage.calculatorModeCreatedPin = !pinExistedBefore

        val currentIcon = localStorage.appIcon ?: AppIcon.Main
        if (currentIcon != AppIcon.Calculator) {
            localStorage.previousAppIconName = currentIcon.name
        }
        appIconService.setAppIcon(AppIcon.Calculator)
    }

    fun disable(keepPin: Boolean = false) {
        if (!localStorage.isCalculatorModeEnabled) return
        disableAndSwitchTo(previousAppIcon(), keepPin)
    }

    suspend fun revokeIfMainPremiumLost() {
        if (!localStorage.isCalculatorModeEnabled) return
        val lost = checkPremiumUseCase.isMainPremiumLost()
        if (lost) disableAfterPremiumLoss()
        logger.d { "Calculator premium check done, revoked=$lost" }
    }

    private fun disableAfterPremiumLoss() {
        // Re-read: another unlock's check may have revoked it meanwhile and consumed the previous icon.
        if (!localStorage.isCalculatorModeEnabled) return

        appIconService.setAppIcon(
            appIcon = previousAppIcon(),
            updateLauncherAliases = false,
        )
        localStorage.calculatorModeCreatedPin = false
        localStorage.calculatorModeLauncherAliasUpdatePending = true
    }

    fun disableAndSwitchTo(newIcon: AppIcon, keepPin: Boolean = false) {
        val shouldClearPin = !keepPin && localStorage.calculatorModeCreatedPin
        appIconService.setAppIcon(newIcon)
        if (shouldClearPin) {
            pinComponent.disablePin()
        }
        localStorage.calculatorModeCreatedPin = false
    }

    private fun previousAppIcon(): AppIcon =
        localStorage.previousAppIconName
            ?.let(AppIcon::fromString)
            ?: AppIcon.Main
}

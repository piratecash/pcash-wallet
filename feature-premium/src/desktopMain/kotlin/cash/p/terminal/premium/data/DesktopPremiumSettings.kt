package cash.p.terminal.premium.data

import cash.p.terminal.premium.domain.PremiumReserveSettings
import cash.p.terminal.premium.domain.PremiumSettings
import cash.p.terminal.wallet.managers.UserManager

/** Same keys and defaults as the Android preferences, per user level. */
internal class DesktopPremiumSettings(
    private val levelSettings: LevelSettings,
    private val userManager: UserManager,
) : PremiumSettings, PremiumReserveSettings {

    override fun getAmlCheckReceivedEnabled(): Boolean = flag(AML_ENABLED) ?: false

    override fun setAmlCheckReceivedEnabled(enabled: Boolean) = setFlag(AML_ENABLED, enabled)

    override fun getAmlCheckShowAlert(): Boolean = flag(AML_SHOW_ALERT) ?: true

    override fun setAmlCheckShowAlert(show: Boolean) = setFlag(AML_SHOW_ALERT, show)

    override var reserveEnabled: Boolean
        get() = flag(RESERVE_ENABLED) ?: true
        set(value) = setFlag(RESERVE_ENABLED, value)

    override var warnEnabled: Boolean
        get() = flag(LOSS_WARNING_ENABLED) ?: true
        set(value) = setFlag(LOSS_WARNING_ENABLED, value)

    private fun flag(key: String) = levelSettings.flag(userManager.getUserLevel(), key)

    private fun setFlag(key: String, value: Boolean) = levelSettings.setFlag(userManager.getUserLevel(), key, value)

    private companion object {
        const val AML_ENABLED = "aml_check_received_enabled"
        const val AML_SHOW_ALERT = "aml_check_received_show_alert"
        const val RESERVE_ENABLED = "premium_reserve_enabled"
        const val LOSS_WARNING_ENABLED = "premium_loss_warning_enabled"
    }
}

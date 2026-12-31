package cash.p.terminal.core.crash

import android.content.SharedPreferences
import cash.p.terminal.core.utils.nullableBoolean
import cash.p.terminal.core.utils.nullableString
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

internal class AndroidCrashSharingStorage(
    preferences: SharedPreferences,
    override val sharedByDefault: Boolean = DistributionCrashReporting.SHARED_BY_DEFAULT,
) : CrashSharingStorage {

    private var storedChoice by preferences.nullableBoolean("share_crash_data_enabled")

    override val sharingChoice: Boolean?
        get() = storedChoice

    private var storedInstallationId by preferences.nullableString("crash_installation_id")

    @OptIn(ExperimentalUuidApi::class)
    override val installationId: String
        get() = storedInstallationId ?: Uuid.random().toString().also { storedInstallationId = it }

    override fun saveChoice(enabled: Boolean) {
        storedChoice = enabled
    }
}

package cash.p.terminal.shared.desktop.crash

import cash.p.terminal.core.crash.CrashSharingStorage
import io.horizontalsystems.core.DesktopSettingsStore
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

class DesktopCrashSharingStorage(private val store: DesktopSettingsStore) : CrashSharingStorage {

    override val sharingChoice: Boolean?
        get() = store.flag(SHARE_CRASH_DATA)

    override val sharedByDefault = false

    @OptIn(ExperimentalUuidApi::class)
    override val installationId: String
        get() = store.string(INSTALLATION_ID)
            ?: Uuid.random().toString().also { store.setString(INSTALLATION_ID, it) }

    override fun saveChoice(enabled: Boolean) = store.setFlag(SHARE_CRASH_DATA, enabled)

    private companion object {
        const val SHARE_CRASH_DATA = "shareCrashData"
        const val INSTALLATION_ID = "crashInstallationId"
    }
}

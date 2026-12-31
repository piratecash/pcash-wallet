package cash.p.terminal.shared.desktop.crash

import io.horizontalsystems.core.DesktopSettingsStore
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopCrashSharingStorageTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val settings by lazy { DesktopSettingsStore(File(temporaryFolder.root, "settings.preferences_pb")) }
    private val storage by lazy { DesktopCrashSharingStorage(settings) }

    @Test
    fun isSharing_nothingAnswered_isFalse() {
        assertNull(storage.sharingChoice)
        assertFalse(storage.isSharing)
    }

    @Test
    fun saveChoice_yes_isReadByANewInstance() {
        storage.saveChoice(true)

        assertTrue(DesktopCrashSharingStorage(settings).isSharing)
    }

    @Test
    fun clearAll_answered_asksAgainUnderANewInstallationId() {
        storage.saveChoice(true)
        val installationId = storage.installationId
        assertEquals(installationId, DesktopCrashSharingStorage(settings).installationId)

        settings.clearAll()

        assertNull(storage.sharingChoice)
        assertNotEquals(installationId, storage.installationId)
    }
}

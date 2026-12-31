package cash.p.terminal.core.crash

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AndroidCrashSharingStorageTest {

    private val preferences = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("crash_sharing_test", Context.MODE_PRIVATE)

    @Test
    fun sharingChoice_nothingStored_isNullAndFollowsTheDefault() {
        assertNull(storage(sharedByDefault = true).sharingChoice)
        assertEquals(true, storage(sharedByDefault = true).isSharing)
        assertEquals(false, storage(sharedByDefault = false).isSharing)
    }

    @Test
    fun sharingChoice_refusalOfAnEarlierVersion_isKept() {
        preferences.edit { putBoolean("share_crash_data_enabled", false) }

        assertEquals(false, storage(sharedByDefault = true).sharingChoice)
        assertEquals(false, storage(sharedByDefault = true).isSharing)
    }

    @Test
    fun sharingChoice_written_isReadByANewInstance() {
        storage().saveChoice(true)

        assertEquals(true, storage().sharingChoice)
    }

    @Test
    fun installationId_isStableUntilTheSettingsAreErased() {
        val first = storage().installationId
        assertEquals(first, storage().installationId)

        preferences.edit { clear() }

        assertNotEquals(first, storage().installationId)
    }

    private fun storage(sharedByDefault: Boolean = false) = AndroidCrashSharingStorage(preferences, sharedByDefault)
}

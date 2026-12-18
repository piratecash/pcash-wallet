package cash.p.terminal.core.managers

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LocalStorageManagerSmartMiddleTest {

    private fun createPrefs(name: String) =
        ApplicationProvider.getApplicationContext<Application>()
            .getSharedPreferences(name, Context.MODE_PRIVATE)

    @Test
    fun smartMiddleEnabled_defaultIsTrue() {
        val storage = LocalStorageManager(createPrefs("smart_middle_default_test"))

        assertTrue(storage.smartMiddleEnabled)
        assertTrue(storage.smartMiddleEnabledFlow.value)
    }

    @Test
    fun smartMiddleEnabled_persistsAcrossInstancesAndUpdatesFlow() {
        val prefs = createPrefs("smart_middle_persist_test")
        val storage = LocalStorageManager(prefs)

        storage.smartMiddleEnabled = false

        assertFalse(storage.smartMiddleEnabled)
        assertFalse(storage.smartMiddleEnabledFlow.value)

        val reloaded = LocalStorageManager(prefs)
        assertFalse(reloaded.smartMiddleEnabled)
        assertFalse(reloaded.smartMiddleEnabledFlow.value)
    }

    @Test
    fun clear_resetsSmartMiddleEnabledFlowToDefaultTrue() {
        val storage = LocalStorageManager(createPrefs("smart_middle_clear_test"))
        storage.smartMiddleEnabled = false
        assertFalse(storage.smartMiddleEnabledFlow.value)

        storage.clear()

        assertTrue(storage.smartMiddleEnabled)
        assertTrue(storage.smartMiddleEnabledFlow.value)
    }
}

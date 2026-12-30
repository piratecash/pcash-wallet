package cash.p.terminal.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class AndroidFeatureFlagsStorageTest {

    private val preferences = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("default", Context.MODE_PRIVATE)

    @Test
    fun featureFlags_nothingStored_areAbsentAndNeverUpdated() {
        val storage = AndroidFeatureFlagsStorage(preferences)

        assertNull(storage.featureFlags)
        assertEquals(0L, storage.featureFlagsUpdatedAt)
    }

    @Test
    fun featureFlags_written_areReadByTheNextInstance() {
        AndroidFeatureFlagsStorage(preferences).apply {
            featureFlags = """{"markets":{"enabled":false}}"""
            featureFlagsUpdatedAt = 1_700_000_000_000L
        }

        val storage = AndroidFeatureFlagsStorage(preferences)

        assertEquals("""{"markets":{"enabled":false}}""", storage.featureFlags)
        assertEquals(1_700_000_000_000L, storage.featureFlagsUpdatedAt)
    }
}

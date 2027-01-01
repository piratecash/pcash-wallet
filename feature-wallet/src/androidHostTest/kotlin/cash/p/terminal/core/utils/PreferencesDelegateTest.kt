package cash.p.terminal.core.utils

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class PreferencesDelegateTest {

    private enum class Mode { Light, Dark }

    private val preferences = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("delegate", Context.MODE_PRIVATE)
    private var mode by preferences.delegate("mode", Mode.Light)

    @Test
    fun delegate_enumWritten_isReadBack() {
        mode = Mode.Dark

        assertEquals(Mode.Dark, mode)
    }

    @Test
    fun delegate_storedEnumNameNoLongerExists_returnsDefault() {
        preferences.edit { putString("mode", "Sepia") }

        assertEquals(Mode.Light, mode)
    }
}

package cash.p.terminal.ui_compose.components

import android.app.Application
import android.media.AudioAttributes
import android.os.VibrationAttributes
import android.os.VibrationEffect.Composition.PRIMITIVE_CLICK
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowVibrator

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HudHelperVibrateTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    @Config(sdk = [36])
    fun vibrate_motorWithClick_playsSystemClickAsTouch() {
        val vibrator = shadowOf(context.getSystemService(VibratorManager::class.java).defaultVibrator)
        vibrator.setSupportedPrimitives(listOf(PRIMITIVE_CLICK))

        HudHelper.vibrate(context)

        assertEquals(listOf(PRIMITIVE_CLICK), vibrator.primitiveSegmentsInPrimitiveEffects.map { it.id })
        assertTouchUsage(vibrator)
    }

    @Test
    @Config(sdk = [36])
    fun vibrate_motorWithoutClick_plays50msPulseAsTouch() {
        val vibrator = shadowOf(context.getSystemService(VibratorManager::class.java).defaultVibrator)

        HudHelper.vibrate(context)

        assertEquals(50L, vibrator.milliseconds)
        assertTrue(vibrator.primitiveSegmentsInPrimitiveEffects.isEmpty())
        assertTouchUsage(vibrator)
    }

    @Test
    @Config(sdk = [30])
    fun vibrate_android11MotorWithClick_playsSystemClickAsSonification() {
        val vibrator = shadowOf(context.getSystemService(Vibrator::class.java))
        vibrator.setSupportedPrimitives(listOf(PRIMITIVE_CLICK))

        HudHelper.vibrate(context)

        assertEquals(listOf(PRIMITIVE_CLICK), vibrator.primitiveEffects.orEmpty().map { it.id })
        assertEquals(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION, vibrator.audioAttributesFromLastVibration?.usage)
    }

    @Test
    @Config(sdk = [27])
    fun vibrate_beforeAndroid11_plays50msPulse() {
        val vibrator = shadowOf(context.getSystemService(Vibrator::class.java))

        HudHelper.vibrate(context)

        assertEquals(50L, vibrator.milliseconds)
    }

    @Test
    @Config(sdk = [36])
    fun vibrate_touchFeedbackOff_noVibration() {
        val vibrator = shadowOf(context.getSystemService(VibratorManager::class.java).defaultVibrator)
        vibrator.setSupportedPrimitives(listOf(PRIMITIVE_CLICK))
        Settings.System.putInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 0)

        HudHelper.vibrate(context)

        assertEquals(0L, vibrator.milliseconds)
        assertTrue(vibrator.primitiveSegmentsInPrimitiveEffects.isEmpty())
    }

    private fun assertTouchUsage(vibrator: ShadowVibrator) {
        val attributes = vibrator.vibrationAttributesFromLastVibration as VibrationAttributes
        assertEquals(VibrationAttributes.USAGE_TOUCH, attributes.usage)
    }
}

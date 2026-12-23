package cash.p.terminal.ui_compose.components

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.View
import androidx.annotation.DrawableRes
import cash.p.terminal.ui_compose.R
import org.jetbrains.compose.resources.DrawableResource

object HudHelper {

    fun showInProcessMessage(
        contenView: View,
        text: String,
        duration: SnackbarDuration = SnackbarDuration.SHORT,
        gravity: SnackbarGravity = SnackbarGravity.BOTTOM,
        showProgressBar: Boolean = true
    ): CustomSnackbar? {
        return showHudNotification(
            contentView = contenView,
            text = text,
            variant = if (showProgressBar) AppSnackbarVariant.InProgress else AppSnackbarVariant.Message,
            duration = duration,
            gravity = gravity,
        )
    }

    fun showSuccessMessage(
        contenView: View,
        resId: Int,
        duration: SnackbarDuration = SnackbarDuration.SHORT,
        gravity: SnackbarGravity = SnackbarGravity.BOTTOM,
        @DrawableRes icon: Int? = null,
    ): CustomSnackbar? {
        return showHudNotification(
            contentView = contenView,
            text = contenView.context.getString(resId),
            variant = AppSnackbarVariant.Success,
            duration = duration,
            gravity = gravity,
            icon = icon,
        )
    }

    fun showSuccessMessage(
        contenView: View,
        text: String,
        duration: SnackbarDuration = SnackbarDuration.SHORT,
        gravity: SnackbarGravity = SnackbarGravity.BOTTOM
    ): CustomSnackbar? {
        return showHudNotification(
            contentView = contenView,
            text = text,
            variant = AppSnackbarVariant.Success,
            duration = duration,
            gravity = gravity,
        )
    }

    fun showSuccessMessage(contentView: View, text: String, icon: DrawableResource): CustomSnackbar? {
        return showHudNotification(
            contentView = contentView,
            text = text,
            variant = AppSnackbarVariant.Success,
            duration = SnackbarDuration.SHORT,
            gravity = SnackbarGravity.BOTTOM,
            iconResource = icon,
        )
    }

    fun showMessage(
        contentView: View,
        text: String,
        duration: SnackbarDuration = SnackbarDuration.SHORT,
        gravity: SnackbarGravity = SnackbarGravity.BOTTOM,
        @DrawableRes icon: Int? = null,
        iconResource: DrawableResource? = null,
        action: HudAction? = null,
    ): CustomSnackbar? {
        return showHudNotification(
            contentView = contentView,
            text = text,
            variant = AppSnackbarVariant.Message,
            duration = duration,
            gravity = gravity,
            icon = icon,
            iconResource = iconResource,
            action = action,
        )
    }

    fun showErrorMessage(
        contenView: View,
        textRes: Int,
        gravity: SnackbarGravity = SnackbarGravity.BOTTOM
    ) {
        showErrorMessage(contenView, contenView.context.getString(textRes), gravity)
    }

    fun showErrorMessage(
        contentView: View,
        text: String,
        gravity: SnackbarGravity = SnackbarGravity.BOTTOM,
        duration: SnackbarDuration = SnackbarDuration.LONG,
        iconResource: DrawableResource? = null,
    ): CustomSnackbar? {
        return showHudNotification(
            contentView = contentView,
            text = text,
            variant = AppSnackbarVariant.Error,
            duration = duration,
            gravity = gravity,
            iconResource = iconResource,
        )
    }

    fun showErrorMessage(
        contenView: View,
        resId: Int,
        duration: SnackbarDuration = SnackbarDuration.SHORT,
        gravity: SnackbarGravity = SnackbarGravity.BOTTOM,
        @DrawableRes icon: Int? = null,
    ): CustomSnackbar? {
        return showHudNotification(
            contentView = contenView,
            text = contenView.context.getString(resId),
            variant = AppSnackbarVariant.Error,
            duration = duration,
            gravity = gravity,
            icon = icon,
        )
    }

    fun showWarningMessage(
        contentView: View,
        resId: Int,
        duration: SnackbarDuration = SnackbarDuration.SHORT,
        gravity: SnackbarGravity = SnackbarGravity.BOTTOM
    ): CustomSnackbar? = showWarningMessage(contentView, contentView.context.getString(resId), duration, gravity)

    fun showWarningMessage(
        contentView: View,
        text: String,
        duration: SnackbarDuration = SnackbarDuration.SHORT,
        gravity: SnackbarGravity = SnackbarGravity.BOTTOM
    ): CustomSnackbar? {
        return showHudNotification(
            contentView = contentView,
            text = text,
            variant = AppSnackbarVariant.Warning,
            duration = duration,
            gravity = gravity,
            icon = R.drawable.ic_attention_24,
        )
    }

    fun showPremiumMessage(
        contentView: View,
        text: String,
        duration: SnackbarDuration = SnackbarDuration.SHORT,
        gravity: SnackbarGravity = SnackbarGravity.BOTTOM
    ): CustomSnackbar? {
        return showHudNotification(
            contentView = contentView,
            text = text,
            variant = AppSnackbarVariant.Premium,
            duration = duration,
            gravity = gravity,
        )
    }

    /** Key/touch click: the system click where the motor has one, else a pulse cheap motors can feel. */
    fun vibrate(context: Context) {
        if (!isTouchFeedbackEnabled(context)) return
        val vibrator = getVibrator(context) ?: return
        vibrator.vibrateAsTouch(keyClickEffect(vibrator))
    }

    private fun isTouchFeedbackEnabled(context: Context): Boolean =
        Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0

    private fun keyClickEffect(vibrator: Vibrator): VibrationEffect =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)
        ) {
            VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .compose()
        } else {
            VibrationEffect.createOneShot(KEY_CLICK_FALLBACK_MS, VibrationEffect.DEFAULT_AMPLITUDE)
        }

    // Touch usage applies the user's touch intensity; Android 11 does not infer it for a composition.
    private fun Vibrator.vibrateAsTouch(effect: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        } else {
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .build()
            @Suppress("DEPRECATION")
            vibrate(effect, attributes)
        }
    }

    // Two short pulses (Pixel "flip to Shhh" style): buzz, pause, buzz.
    fun vibrateDouble(context: Context, pulseMs: Long = 30L, gapMs: Long = 90L) {
        val timings = longArrayOf(0L, pulseMs, gapMs, pulseMs)
        val vibrationEffect = VibrationEffect.createWaveform(timings, -1)
        getVibrator(context)?.vibrate(vibrationEffect)
    }

    private fun getVibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager =
                context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vibratorManager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    private fun showHudNotification(
        contentView: View,
        text: String,
        variant: AppSnackbarVariant,
        duration: SnackbarDuration,
        gravity: SnackbarGravity,
        @DrawableRes icon: Int? = null,
        iconResource: DrawableResource? = null,
        action: HudAction? = null,
    ): CustomSnackbar? {

        val snackbar = CustomSnackbar.make(
            contentView = contentView,
            text = text,
            variant = variant,
            duration = duration,
            gravity = gravity,
            iconRes = icon,
            iconResource = iconResource,
            action = action,
        )
        snackbar?.show()

        return snackbar
    }

    // Cheap motors do not spin up on ~20 ms; Samsung's own touch feedback there is 45-70 ms.
    private const val KEY_CLICK_FALLBACK_MS = 50L
}

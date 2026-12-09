package cash.p.terminal.feature.logging.settings

import androidx.compose.runtime.Composable
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.camera_permission_denied_message
import cash.p.terminal.resources.camera_permission_denied_title
import org.jetbrains.compose.resources.StringResource

interface LoginCameraPermission {
    val isGranted: Boolean
    val shouldShowRationale: Boolean

    /** False where no system page for the permission exists; the dialog then offers no such button. */
    val canOpenSettings: Boolean get() = true

    val deniedTitle: StringResource get() = Res.string.camera_permission_denied_title
    val deniedMessage: StringResource get() = Res.string.camera_permission_denied_message

    fun request()
    fun openSettings()
}

interface LoginCameraAccess {
    /** [onResult] reports the outcome of every [LoginCameraPermission.request]. */
    @Composable
    fun rememberPermission(onResult: (granted: Boolean) -> Unit): LoginCameraPermission
}

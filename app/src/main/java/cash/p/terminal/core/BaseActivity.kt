package cash.p.terminal.core

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import cash.p.terminal.strings.helpers.LocaleHelper
import io.horizontalsystems.core.CoreApp
import java.io.File

abstract class BaseActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                window.setHideOverlayWindows(true)
            } catch (e: SecurityException) {
                // Some devices deny this normal permission (app cloners, broken package state): run unprotected.
                logError(e, "HIDE_OVERLAY_WINDOWS not granted: ${containerSigns()}")
            }
        }

        // Check if SQLCipher failed to load - redirect to error screen
        if (App.sqlCipherLoadFailed) {
            val intent = Intent(this, NativeLibraryErrorActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            startActivity(intent)
            finish()
            return
        }

        LocaleHelper.syncDefaultLocales(this)
        window.decorView.layoutDirection =
            if (CoreApp.instance.isLocaleRTL()) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    }

    /** App cloners fake Process.myUid() and keep our data under their own dir; the kernel uid and the path show it. */
    private fun containerSigns(): String {
        val kernelUid = tryOrNull {
            File("/proc/self/status").useLines { lines -> lines.first { it.startsWith("Uid:") } }
                .split(Regex("\\s+"))[1].toInt()
        }
        val standardDataDir = applicationInfo.dataDir?.removeSuffix("/$packageName")
            ?.matches(Regex("/data/(data|user/\\d+)|/mnt/expand/[^/]+/user/\\d+"))
        return "uidSpoofed=${kernelUid?.let { it != Process.myUid() } ?: "unknown"}" +
                " foreignDataDir=${standardDataDir?.not() ?: "unknown"}"
    }
}

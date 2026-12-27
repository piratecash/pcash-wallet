package cash.p.terminal.modules.softwareupdate

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.core.graphics.drawable.toBitmap
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.launcher_main_preview
import org.jetbrains.compose.resources.painterResource
import java.text.DateFormat
import java.util.Date

@Composable
internal actual fun rememberAppIconPainter(): Painter {
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    return remember(inspection) {
        if (inspection) {
            null
        } else {
            tryOrNull {
                val icon = context.packageManager.getApplicationIcon(context.applicationInfo)
                BitmapPainter(icon.toBitmap().asImageBitmap())
            }
        }
    } ?: painterResource(Res.drawable.launcher_main_preview)
}

@Composable
internal actual fun shortFileSizeText(bytes: Long): String =
    Formatter.formatShortFileSize(LocalContext.current, bytes)

internal actual fun lastCheckDateText(timestampMillis: Long): String =
    DateFormat.getDateInstance(DateFormat.LONG).format(Date(timestampMillis))

internal actual fun releaseDateText(timestampMillis: Long): String =
    DateUtils.getRelativeTimeSpanString(timestampMillis).toString()

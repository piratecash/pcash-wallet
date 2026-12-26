package cash.p.terminal.modules.softwareupdate

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.file_size_megabytes
import cash.p.terminal.resources.launcher_main_preview
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

@Composable
internal actual fun rememberAppIconPainter(): Painter = painterResource(Res.drawable.launcher_main_preview)

@Composable
internal actual fun shortFileSizeText(bytes: Long): String =
    stringResource(Res.string.file_size_megabytes, (bytes / 1_000_000.0).roundToInt())

internal actual fun lastCheckDateText(timestampMillis: Long): String =
    DateFormat.getDateInstance(DateFormat.LONG).format(Date(timestampMillis))

// The JVM has no localized "5 days ago" formatter.
internal actual fun releaseDateText(timestampMillis: Long): String = lastCheckDateText(timestampMillis)

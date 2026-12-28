package cash.p.terminal.modules.softwareupdate

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter

@Composable
internal expect fun rememberAppIconPainter(): Painter

@Composable
internal expect fun shortFileSizeText(bytes: Long): String

internal expect fun lastCheckDateText(timestampMillis: Long): String

/** How long ago a release came out, where the platform can say it in the user's language. */
internal expect fun releaseDateText(timestampMillis: Long): String

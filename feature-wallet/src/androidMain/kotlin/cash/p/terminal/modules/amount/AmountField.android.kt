package cash.p.terminal.modules.amount

import android.content.ClipData
import androidx.compose.ui.platform.ClipEntry

internal actual fun ClipEntry.digitsOnly(): ClipEntry {
    val digits = clipData.getItemAt(0).text?.toString().orEmpty().filter(Char::isDigit)
    return ClipEntry(ClipData.newPlainText(clipData.description.label, digits))
}

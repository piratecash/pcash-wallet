package cash.p.terminal.modules.amount

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.asAwtTransferable
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun ClipEntry.digitsOnly(): ClipEntry {
    val text = asAwtTransferable?.getTransferData(DataFlavor.stringFlavor) as? String
    return ClipEntry(StringSelection(text.orEmpty().filter(Char::isDigit)))
}

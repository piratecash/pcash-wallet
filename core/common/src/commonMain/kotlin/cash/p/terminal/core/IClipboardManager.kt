package cash.p.terminal.core

interface IClipboardManager {
    fun copyText(text: String)

    /** For seeds and private keys: marked sensitive, cleared after a minute if still there. Main thread only. */
    fun copySecret(text: String)

    /** For values masked on screen: kept out of the system clipboard preview where there is one, never cleared. */
    fun copySensitive(text: String) = copyText(text)
    fun getCopiedText(): String
    val hasPrimaryClip: Boolean
}

/** `null` when there is no text to paste, so that "Paste" keeps what is already typed. */
fun IClipboardManager.copiedTextOrNull(): String? = getCopiedText().ifEmpty { null }

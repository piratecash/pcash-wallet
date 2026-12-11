package cash.p.terminal.navigation

import androidx.navigation3.runtime.NavEntry

/** How a page shows on desktop; Android ignores it. Desktop draws no bottom sheets. */
sealed interface DesktopPresentation {
    data object Screen : DesktopPresentation

    /** A window over the dimmed current screen; [closeOnClickOutside] is false for windows holding input. */
    data class Window(val closeOnClickOutside: Boolean) : DesktopPresentation
}

private const val DESKTOP_WINDOW_KEY = "desktopWindow"
private const val CAPTURE_PROTECTED_KEY = "captureProtected"

internal fun HSPage.presentationMetadata(): Map<String, Any> = buildMap {
    if (desktopPresentation is DesktopPresentation.Window) put(DESKTOP_WINDOW_KEY, desktopPresentation)
    if (!screenshotEnabled) put(CAPTURE_PROTECTED_KEY, true)
}

/** The window presentation of this entry's page, or null when it is a screen. */
val NavEntry<*>.desktopWindow: DesktopPresentation.Window?
    get() = metadata[DESKTOP_WINDOW_KEY] as? DesktopPresentation.Window

/** The entry's page keeps the window out of screen capture. */
val NavEntry<*>.captureProtected: Boolean
    get() = metadata[CAPTURE_PROTECTED_KEY] == true

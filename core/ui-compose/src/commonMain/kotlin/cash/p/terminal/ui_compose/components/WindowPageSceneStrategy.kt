package cash.p.terminal.ui_compose.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import cash.p.terminal.navigation.BottomSheetDismissRegistry
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.LocalBottomSheetDismissRegistry
import cash.p.terminal.navigation.captureProtected
import cash.p.terminal.navigation.desktopWindow

/** Renders a page declared as a desktop window inside [WindowCard], over the pages below it. */
internal class WindowPageScene<T : Any>(
    override val key: Any,
    override val previousEntries: List<NavEntry<T>>,
    override val overlaidEntries: List<NavEntry<T>>,
    private val entry: NavEntry<T>,
    private val window: DesktopPresentation.Window,
    private val onBack: () -> Unit,
) : OverlayScene<T> {
    override val entries: List<NavEntry<T>> = listOf(entry)

    override val content: @Composable () -> Unit = {
        // Same contract as the sheet scene: a registered BottomSheetDismissHandler decides how it closes.
        val dismissRegistry = remember { BottomSheetDismissRegistry() }
        WindowCard(
            onDismissRequest = { dismissRegistry.handler?.invoke() ?: onBack() },
            closeOnClickOutside = window.closeOnClickOutside,
            // A protected window must be gone in the frame its capture protection is released.
            animate = !entry.captureProtected,
        ) {
            CompositionLocalProvider(LocalBottomSheetDismissRegistry provides dismissRegistry) {
                entry.Content()
            }
        }
    }

    // Skips onBack: Nav3 passes a new one on each stack change, and an unequal scene never resumes the window below.
    override fun equals(other: Any?): Boolean = other is WindowPageScene<*> &&
        key == other.key &&
        previousEntries == other.previousEntries &&
        overlaidEntries == other.overlaidEntries &&
        entry == other.entry &&
        window == other.window

    override fun hashCode(): Int = listOf(key, previousEntries, overlaidEntries, entry, window).hashCode()
}

/** Desktop host only: shows entries whose page declares [DesktopPresentation.Window] as windows. */
class WindowPageSceneStrategy<T : Any> : SceneStrategy<T> {
    override fun SceneStrategyScope<T>.calculateScene(entries: List<NavEntry<T>>): Scene<T>? {
        val lastEntry = entries.lastOrNull() ?: return null
        val window = lastEntry.desktopWindow ?: return null
        return WindowPageScene(
            key = lastEntry.contentKey,
            previousEntries = entries.dropLast(1),
            overlaidEntries = entries.dropLast(1),
            entry = lastEntry,
            window = window,
            onBack = onBack,
        )
    }
}

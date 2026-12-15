package cash.p.terminal.ui_compose.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import cash.p.terminal.navigation.BottomSheetDismissRegistry
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.LocalBottomSheetDismissRegistry
import cash.p.terminal.navigation.LocalHostLifecycleOwner
import cash.p.terminal.navigation.captureProtected
import cash.p.terminal.navigation.desktopWindow

/** Renders a page declared as a desktop window inside [WindowCard], over the pages below it. */
internal class WindowPageScene(
    override val key: Any,
    override val previousEntries: List<NavEntry<HSPage>>,
    override val overlaidEntries: List<NavEntry<HSPage>>,
    private val entry: NavEntry<HSPage>,
    private val window: DesktopPresentation.Window,
    private val navigation: HSNavigation,
    private val onBack: () -> Unit,
) : OverlayScene<HSPage> {
    override val entries: List<NavEntry<HSPage>> = listOf(entry)

    override val content: @Composable () -> Unit = {
        // Same contract as the sheet scene: a registered BottomSheetDismissHandler decides how it closes.
        val dismissRegistry = remember { BottomSheetDismissRegistry() }
        CompositionLocalProvider(LocalLifecycleOwner provides windowLifecycleOwner()) {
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
    }

    // Nav3's overlay owner can inherit a just-popped screen's destroyed owner (Compose runtime b/574059467):
    // parent on the host, keep "only the top overlay resumes". Remove once Compose runtime is 1.14+.
    @Composable
    private fun windowLifecycleOwner() = rememberLifecycleOwner(
        maxLifecycle = if (navigation.lastOrNull()?.contentKey() == entry.contentKey) {
            Lifecycle.State.RESUMED
        } else {
            Lifecycle.State.STARTED
        },
        parent = LocalHostLifecycleOwner.current,
    )

    // Skips onBack: Nav3 passes a new one on each stack change, and an unequal scene never resumes the window below.
    override fun equals(other: Any?): Boolean = other is WindowPageScene &&
        key == other.key &&
        previousEntries == other.previousEntries &&
        overlaidEntries == other.overlaidEntries &&
        entry == other.entry &&
        window == other.window

    override fun hashCode(): Int = listOf(key, previousEntries, overlaidEntries, entry, window).hashCode()
}

/** Desktop host only: shows entries whose page declares [DesktopPresentation.Window] as windows. */
class WindowPageSceneStrategy(private val navigation: HSNavigation) : SceneStrategy<HSPage> {
    override fun SceneStrategyScope<HSPage>.calculateScene(entries: List<NavEntry<HSPage>>): Scene<HSPage>? {
        val lastEntry = entries.lastOrNull() ?: return null
        val window = lastEntry.desktopWindow ?: return null
        return WindowPageScene(
            key = lastEntry.contentKey,
            previousEntries = entries.dropLast(1),
            overlaidEntries = entries.dropLast(1),
            entry = lastEntry,
            window = window,
            navigation = navigation,
            onBack = onBack,
        )
    }
}

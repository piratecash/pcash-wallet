package cash.p.terminal.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner

/** Sends back events into one dispatcher and tells whether any handler there would take one. */
class BackEventInput : NavigationEventInput() {
    var hasEnabledHandlers by mutableStateOf(false)
        private set
    private var attached = false

    override fun onAdded(dispatcher: NavigationEventDispatcher) {
        attached = true
    }

    override fun onRemoved() {
        attached = false
        hasEnabledHandlers = false
    }

    override fun onHasEnabledHandlersChanged(hasEnabledHandlers: Boolean) {
        this.hasEnabledHandlers = hasEnabledHandlers
    }

    fun back() {
        if (attached) dispatchOnBackCompleted()
    }
}

@Composable
fun BindBackEventInput(owner: NavigationEventDispatcherOwner, input: BackEventInput) {
    DisposableEffect(owner, input) {
        val dispatcher = owner.navigationEventDispatcher
        dispatcher.addInput(input)
        onDispose { dispatcher.removeInput(input) }
    }
}

/**
 * The main window's dispatcher, the one Esc feeds. Windows register their back handlers here; full pages
 * stay on the navigation host's own dispatcher, so Esc never navigates between pages.
 */
class OverlayBackNavigation(val owner: NavigationEventDispatcherOwner, val input: BackEventInput)

val LocalOverlayBackNavigation = staticCompositionLocalOf<OverlayBackNavigation?> { null }

/** Puts [content]'s back handlers on the window dispatcher; without one (Android) nothing changes. */
@Composable
fun OverlayNavigationEventScope(content: @Composable () -> Unit) {
    val overlay = LocalOverlayBackNavigation.current ?: return content()
    CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides overlay.owner, content = content)
}

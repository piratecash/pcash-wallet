package cash.p.terminal.shared.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import cash.p.terminal.navigation.BackEventInput
import cash.p.terminal.navigation.BindBackEventInput
import cash.p.terminal.navigation.LocalOverlayBackNavigation
import cash.p.terminal.navigation.OverlayBackNavigation

/** The Back command (Cmd+[, Alt+←, mouse back): closes the top window if any, else goes back a page. */
class DesktopBackNavigation {
    internal val overlayInput = BackEventInput()
    internal val pageInput = BackEventInput()

    val canGoBack: Boolean
        get() = overlayInput.hasEnabledHandlers || pageInput.hasEnabledHandlers

    fun back() {
        if (overlayInput.hasEnabledHandlers) overlayInput.back() else pageInput.back()
    }
}

internal val LocalDesktopBackNavigation = staticCompositionLocalOf<DesktopBackNavigation?> { null }

/** Binds [back] to the window's dispatcher, the one Esc feeds, and hands it to the windows and the page host. */
@Composable
fun ProvideDesktopBackNavigation(back: DesktopBackNavigation, content: @Composable () -> Unit) {
    val windowOwner = LocalNavigationEventDispatcherOwner.current ?: return content()
    BindBackEventInput(windowOwner, back.overlayInput)
    val overlay = remember(windowOwner, back) { OverlayBackNavigation(windowOwner, back.overlayInput) }
    CompositionLocalProvider(
        LocalOverlayBackNavigation provides overlay,
        LocalDesktopBackNavigation provides back,
        content = content,
    )
}

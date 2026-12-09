package cash.p.terminal.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import cash.p.terminal.navigation.BackEventInput
import cash.p.terminal.navigation.BindBackEventInput
import cash.p.terminal.shared.main.DesktopBackNavigation
import cash.p.terminal.shared.main.ProvideDesktopBackNavigation

/** The main window: [esc] feeds its dispatcher the way CMP feeds it the Esc key, [back] is the Back command. */
internal class TestMainWindow {
    val owner = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = NavigationEventDispatcher()
    }
    val esc = BackEventInput()
    val back = DesktopBackNavigation()

    @Composable
    fun Provide(content: @Composable () -> Unit) {
        BindBackEventInput(owner, esc)
        CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
            ProvideDesktopBackNavigation(back, content)
        }
    }
}

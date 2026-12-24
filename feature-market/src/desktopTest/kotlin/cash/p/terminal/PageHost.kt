package cash.p.terminal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import cash.p.terminal.ui_compose.components.HudMessenger
import cash.p.terminal.ui_compose.components.LocalHudMessenger
import cash.p.terminal.ui_compose.components.LocalUrlOpener
import cash.p.terminal.ui_compose.components.UrlOpener
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.LocalHostLifecycleOwner
import cash.p.terminal.navigation.rememberSharedViewModelStoreNavEntryDecorator
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.mockk.mockk
import org.koin.compose.KoinIsolatedContext
import org.koin.core.KoinApplication

/** What the app gives a page around its content: view models from [koin], navigation events, theme. */
@Composable
internal fun PageHost(koin: KoinApplication, content: @Composable () -> Unit) {
    val owner = remember {
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
    }
    KoinIsolatedContext(koin) {
        CompositionLocalProvider(
            LocalViewModelStoreOwner provides owner,
            LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
            LocalHostLifecycleOwner provides LocalLifecycleOwner.current,
            LocalHudMessenger provides mockk<HudMessenger>(relaxed = true),
            LocalUrlOpener provides mockk<UrlOpener>(relaxed = true),
        ) {
            ComposeAppTheme(content = content)
        }
    }
}

/** The back stack of [navigation] as the app shows it, so that pages can close themselves. */
@Composable
internal fun NavigationHost(koin: KoinApplication, navigation: HSNavigation) = PageHost(koin) {
    NavDisplay(
        backStack = navigation.backStack,
        onBack = { navigation.navigateUp() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberSharedViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = { page -> NavEntry(page, page.contentKey()) { page.Content(navigation) } },
    )
}

/** An empty page under the one a test opens: the root entry cannot be closed. */
internal class RootPage : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) = Unit
}

package cash.p.terminal.shared.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import cash.p.terminal.navigation.BindBackEventInput
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.LocalCoveredByWindowPage
import cash.p.terminal.navigation.LocalHostLifecycleOwner
import cash.p.terminal.navigation.rememberSharedViewModelStoreNavEntryDecorator
import cash.p.terminal.ui_compose.components.AppSnackbar
import cash.p.terminal.ui_compose.components.ConnectionStatusView
import cash.p.terminal.ui_compose.components.HudAction
import cash.p.terminal.ui_compose.components.LocalHudMessenger
import cash.p.terminal.ui_compose.components.LocalUrlOpener
import cash.p.terminal.ui_compose.components.UrlOpener
import cash.p.terminal.ui_compose.components.WindowPageSceneStrategy
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import org.jetbrains.compose.resources.painterResource

private const val SNACKBAR_DURATION_MS = 3_000L
private const val SNACKBAR_ACTION_DURATION_MS = 7_000L

@Composable
fun DesktopNavHost(
    navigation: HSNavigation,
    hudMessenger: DesktopHudMessenger,
    urlOpener: UrlOpener,
    captureProtection: ScreenCaptureProtection,
    modifier: Modifier = Modifier,
) {
    // Desktop draws no bottom sheets: a page is a window or a screen.
    val windowStrategy = remember(navigation) { WindowPageSceneStrategy(navigation) }
    // Pages' own back handlers live here, apart from the window dispatcher: Esc never leaves a page.
    val navigationEventOwner = remember {
        object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
    }
    LocalDesktopBackNavigation.current?.let { BindBackEventInput(navigationEventOwner, it.pageInput) }
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides navigationEventOwner,
        LocalHostLifecycleOwner provides LocalLifecycleOwner.current,
        LocalHudMessenger provides hudMessenger,
        LocalUrlOpener provides urlOpener,
    ) {
        Box(modifier.fillMaxSize()) {
            NavDisplay(
                backStack = navigation.backStack,
                onBack = { navigation.navigateUp() },
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberSharedViewModelStoreNavEntryDecorator(),
                ),
                sceneStrategies = listOf(windowStrategy),
                entryProvider = { page ->
                    NavEntry(page, page.contentKey(), page.metadata()) {
                        if (!page.screenshotEnabled) ScreenCaptureProtectedEffect(captureProtection)
                        val covered = navigation.isCoveredByWindowPage(page)
                        CompositionLocalProvider(LocalCoveredByWindowPage provides covered) {
                            PageWithConnectionPanel(page, navigation)
                        }
                    }
                },
            )
            HudSnackbar(hudMessenger, Modifier.align(Alignment.BottomCenter))
        }
    }
}

// Sheets stay out: on Android too the page under a sheet keeps running.
private fun HSNavigation.isCoveredByWindowPage(page: HSPage): Boolean =
    backStack.drop(backStack.indexOf(page) + 1)
        .any { !it.bottomSheet && it.desktopPresentation is DesktopPresentation.Window }

@Composable
private fun PageWithConnectionPanel(page: HSPage, navigation: HSNavigation) {
    val inWindow = page.desktopPresentation is DesktopPresentation.Window
    if (page.bottomSheet || inWindow || !page.showConnectionPanel) return page.Content(navigation)
    Box(Modifier.fillMaxSize()) {
        page.Content(navigation)
        ConnectionStatusView(modifier = Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun HudSnackbar(hudMessenger: DesktopHudMessenger, modifier: Modifier = Modifier) {
    var transientMessage by remember { mutableStateOf<HudMessage?>(null) }
    val persistentHint by hudMessenger.persistentHint.collectAsStateWithLifecycle()
    LaunchedEffect(hudMessenger) {
        hudMessenger.messages.collectLatest {
            transientMessage = it
            if (it == null) return@collectLatest
            delay(if (it.action != null) SNACKBAR_ACTION_DURATION_MS else SNACKBAR_DURATION_MS)
            transientMessage = null
        }
    }
    (transientMessage ?: persistentHint)?.let { shown ->
        AppSnackbar(
            text = shown.text,
            variant = shown.variant,
            icon = shown.icon?.let { icon -> painterResource(icon) },
            modifier = modifier.padding(16.dp),
            action = shown.action?.let { action ->
                HudAction(action.label) {
                    action.onClick()
                    if (transientMessage === shown) transientMessage = null
                }
            },
        )
    }
}

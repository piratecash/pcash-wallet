package cash.p.terminal.modules.walletconnect

import androidx.compose.runtime.snapshotFlow
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpFrom
import kotlinx.coroutines.flow.first

/** Waits until nothing covers [page], then closes it and never the page beneath it. */
internal suspend fun HSNavigation.closeOnceOnTop(page: HSPage) {
    snapshotFlow { lastOrNull() }.first { it === page }
    navigateUpFrom(page)
}

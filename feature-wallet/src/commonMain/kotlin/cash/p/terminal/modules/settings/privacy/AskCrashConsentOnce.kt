package cash.p.terminal.modules.settings.privacy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import cash.p.terminal.core.crash.CrashSharing
import cash.p.terminal.core.managers.ReleaseNotesManager
import cash.p.terminal.navigation.HSNavigation
import org.koin.compose.koinInject

/** [mainPageOpen]: the wallet is unlocked and nothing covers its main page. */
@Composable
fun AskCrashConsentOnce(navigation: HSNavigation, mainPageOpen: Boolean) {
    val crashSharing = koinInject<CrashSharing>()
    val releaseNotesManager = koinInject<ReleaseNotesManager>()
    LaunchedEffect(mainPageOpen) {
        if (mainPageOpen && crashSharing.needsAnswer && !releaseNotesManager.shouldShowChangeLog()) {
            navigation.slideFromBottom(CrashConsentSheet())
        }
    }
}

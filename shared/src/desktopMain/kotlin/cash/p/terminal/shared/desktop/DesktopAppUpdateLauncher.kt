package cash.p.terminal.shared.desktop

import androidx.compose.runtime.Composable
import cash.p.terminal.modules.softwareupdate.AppUpdateLauncher
import cash.p.terminal.modules.softwareupdate.domain.InstallSourceProvider
import cash.p.terminal.network.github.domain.entity.AppRelease
import cash.p.terminal.ui_compose.components.LocalUrlOpener

/** The browser downloads the file for this OS; the user installs it. */
class DesktopAppUpdateLauncher(private val installSourceProvider: InstallSourceProvider) : AppUpdateLauncher {

    @Composable
    override fun rememberUpdateAction(): (AppRelease?) -> Unit {
        val urlOpener = LocalUrlOpener.current
        return { release -> installSourceProvider.updateDestinationUrl(release)?.let(urlOpener::open) }
    }
}

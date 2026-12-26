package cash.p.terminal.modules.softwareupdate

import androidx.compose.runtime.Composable
import cash.p.terminal.network.github.domain.entity.AppRelease

/** The platform way to get an update: a store flow, a store page or a download. */
interface AppUpdateLauncher {
    /** Returns the "Update now" action; the release is `null` when a store reported the update. */
    @Composable
    fun rememberUpdateAction(): (AppRelease?) -> Unit
}

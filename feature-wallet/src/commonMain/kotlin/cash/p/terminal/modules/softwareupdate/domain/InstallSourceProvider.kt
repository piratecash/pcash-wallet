package cash.p.terminal.modules.softwareupdate.domain

import cash.p.terminal.network.github.domain.entity.AppRelease
import cash.p.terminal.network.github.domain.entity.ReleaseAsset

interface InstallSourceProvider {
    val installSource: InstallSource

    /** Where "Update now" should send the user, based on how the app was installed. */
    fun updateDestinationUrl(release: AppRelease?): String?

    /** The file of [release] that installs the app on this platform. */
    fun installFile(release: AppRelease): ReleaseAsset?

    /** `false` hides [release] from the user: there is nothing to install on this platform yet. */
    fun canUpdateTo(release: AppRelease): Boolean
}

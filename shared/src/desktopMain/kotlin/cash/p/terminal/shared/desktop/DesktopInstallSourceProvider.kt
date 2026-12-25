package cash.p.terminal.shared.desktop

import cash.p.terminal.modules.softwareupdate.domain.InstallSource
import cash.p.terminal.modules.softwareupdate.domain.InstallSourceProvider
import cash.p.terminal.network.github.domain.entity.AppRelease
import cash.p.terminal.network.github.domain.entity.ReleaseAsset
import cash.p.terminal.shared.desktop.qrscanner.DesktopOs

class DesktopInstallSourceProvider(os: DesktopOs) : InstallSourceProvider {

    // Endings of the files tools/desktop/release-files.sh publishes.
    private val fileEnding = when (os) {
        DesktopOs.MacOs -> "apple-arm64.zip"
        DesktopOs.Windows -> "windows-x64.msi"
        DesktopOs.Linux -> "linux-x64.deb"
    }

    override val installSource = InstallSource.OTHER

    override fun updateDestinationUrl(release: AppRelease?): String? = release?.let(::installFile)?.downloadUrl

    override fun installFile(release: AppRelease): ReleaseAsset? = release.assetEndingWith(fileEnding)

    /** A release can come out before its desktop files, or without them. */
    override fun canUpdateTo(release: AppRelease): Boolean = installFile(release) != null
}

package cash.p.terminal.shared.desktop

import cash.p.terminal.network.github.domain.entity.AppRelease
import cash.p.terminal.network.github.domain.entity.ReleaseAsset
import cash.p.terminal.shared.desktop.qrscanner.DesktopOs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class DesktopInstallSourceProviderTest {

    private val fullRelease = release(
        "p.cash-apple-arm64.zip.asc", "p.cash-apple-arm64.zip.sha256", "p.cash-apple-arm64.zip",
        "p.cash-linux-x64.deb.asc", "p.cash-linux-x64.deb.sha256", "p.cash-linux-x64.deb",
        "p.cash-windows-x64.msi.asc", "p.cash-windows-x64.msi.sha256", "p.cash-windows-x64.msi",
        "p.cash.apk", "p.cash.apk.sha256",
    )

    @Test
    fun updateDestinationUrl_fullRelease_isTheInstallerOfTheOs() {
        val urls = DesktopOs.entries.associateWith { os ->
            DesktopInstallSourceProvider(os).updateDestinationUrl(fullRelease)
        }

        assertEquals(
            mapOf(
                DesktopOs.MacOs to "https://example.com/p.cash-apple-arm64.zip",
                DesktopOs.Windows to "https://example.com/p.cash-windows-x64.msi",
                DesktopOs.Linux to "https://example.com/p.cash-linux-x64.deb",
            ),
            urls,
        )
    }

    @Test
    fun canUpdateTo_apkOnlyRelease_isFalseOnEveryOs() {
        val release = release("p.cash.apk", "p.cash.apk.sha256")

        DesktopOs.entries.forEach { os ->
            assertFalse(DesktopInstallSourceProvider(os).canUpdateTo(release), "$os")
            assertNull(DesktopInstallSourceProvider(os).updateDestinationUrl(release), "$os")
        }
    }

    @Test
    fun canUpdateTo_onlyOneOsPublished_isTrueForThatOsOnly() {
        val release = release("p.cash-linux-x64.deb")

        assertTrue(DesktopInstallSourceProvider(DesktopOs.Linux).canUpdateTo(release))
        assertFalse(DesktopInstallSourceProvider(DesktopOs.MacOs).canUpdateTo(release))
        assertFalse(DesktopInstallSourceProvider(DesktopOs.Windows).canUpdateTo(release))
    }

    private fun release(vararg files: String) = AppRelease(
        version = "2.4.0",
        minor = "2.4",
        tagName = "v2.4.0-fdroid",
        publishedAt = Instant.fromEpochMilliseconds(0),
        htmlUrl = "https://example.com/release",
        assets = files.map { ReleaseAsset(it, sizeBytes = 1L, downloadUrl = "https://example.com/$it") },
    )
}

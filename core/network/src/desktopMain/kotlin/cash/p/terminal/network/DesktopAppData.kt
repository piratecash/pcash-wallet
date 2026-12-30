package cash.p.terminal.network

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission

// Only initialized by the signed macOS launcher, before any services start.
private object MacStorage {
    external fun open(): Array<String>
}

@Volatile
private var protectedPaths: Pair<File, File>? = null

fun initializeProtectedMacStorage() {
    check(protectedPaths == null)
    System.loadLibrary("pcash_storage")
    val (wallet, tor) = MacStorage.open()
    protectedPaths = File(wallet) to File(tor)
}

// Tor is a separate executable. It gets access only to its own container.
fun desktopTorDataDirectory(): File = protectedPaths?.second ?: desktopAppDataFile("tor")

/** The per-OS private application data directory, created if needed. */
fun desktopAppDataDirectory(): File {
    protectedPaths?.let { return it.first }
    val userHome = checkNotNull(System.getProperty("user.home"))
    val osName = System.getProperty("os.name").orEmpty()
    val dataDirectory = when {
        osName.startsWith("Mac", ignoreCase = true) ->
            // Unpackaged and development builds must not follow the migrated wallet link.
            File(userHome, "Library/Application Support/p.cash-development")
        osName.startsWith("Windows", ignoreCase = true) ->
            File(System.getenv("APPDATA") ?: userHome, "p.cash")
        else ->
            File(System.getenv("XDG_DATA_HOME") ?: "$userHome/.local/share", "p.cash")
    }
    check(dataDirectory.isDirectory || dataDirectory.mkdirs()) {
        "Unable to create application data directory: $dataDirectory"
    }
    return dataDirectory
}

/** Resolves [name] inside the per-OS private application data directory, creating it if needed. */
fun desktopAppDataFile(name: String): File = File(desktopAppDataDirectory(), name)

/** Same directory, restricted to the current user — directories of earlier installs included. */
fun secureDesktopAppDataDirectory(): File = desktopAppDataDirectory().also(::restrictToOwner)

internal fun restrictToOwner(directory: File) {
    try {
        Files.setPosixFilePermissions(
            directory.toPath(),
            setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE),
        )
    } catch (e: UnsupportedOperationException) {
        // Windows has no POSIX permissions; the directory inherits the user's ACL.
    }
}

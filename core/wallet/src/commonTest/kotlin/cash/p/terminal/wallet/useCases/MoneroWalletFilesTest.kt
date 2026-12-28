package cash.p.terminal.wallet.useCases

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MoneroWalletFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val files by lazy { MoneroWalletFiles(File(folder.root, "wallet")) }

    @Test
    fun delete_keysMissing_removesTheRestAndSucceeds() {
        files.cache.writeText("cache")
        files.address.writeText("address")

        assertTrue(files.delete())

        assertEquals(emptyList<File>(), files.all.filter(File::exists))
    }

    @Test
    fun delete_cacheCannotBeDeleted_stillRemovesKeysAndFails() {
        // A non-empty directory in place of the file: delete() refuses it.
        File(files.cache, "child").apply { parentFile.mkdirs() }.writeText("x")
        files.keys.writeText("keys")

        assertFalse(files.delete())

        assertFalse(files.keys.exists())
    }

    @Test
    fun delete_folderNotAccessible_fails() {
        files.keys.writeText("keys")
        try {
            assumeTrue("Windows and root keep access", folder.root.setExecutable(false) && !files.keys.exists())

            assertFalse(files.delete())
        } finally {
            folder.root.setExecutable(true)
        }
        assertTrue(files.keys.exists())
    }
}

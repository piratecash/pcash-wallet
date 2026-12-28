package cash.p.terminal.wallet.useCases

import java.io.File
import kotlin.io.path.notExists

class MoneroWalletFiles(walletFile: File) {
    val cache = walletFile
    val keys = walletFile.resolveSibling("${walletFile.name}.keys")
    val address = walletFile.resolveSibling("${walletFile.name}.address.txt")
    val required = listOf(cache, keys)
    val all = required + address

    /** Tries every file; one that is certainly missing is not a failure, an unreachable one is. */
    fun delete(): Boolean = all.map { it.delete() || it.toPath().notExists() }.all { it }
}

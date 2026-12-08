package cash.p.terminal.core.usecase

import cash.p.terminal.core.tryOrNull
import co.touchlab.kermit.Logger
import cash.p.terminal.core.utils.MoneroConfig
import cash.p.terminal.core.utils.MoneroWalletSeedConverter
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.SeedAccountType
import com.m2049r.xmrwallet.model.Wallet
import com.m2049r.xmrwallet.model.WalletManager
import com.m2049r.xmrwallet.service.MoneroWalletService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class MoneroWalletUseCase(
    private val moneroWalletServiceProvider: MoneroWalletServiceProvider,
    private val generateMoneroWalletUseCase: GenerateMoneroWalletUseCase,
    private val moneroWalletStorage: MoneroWalletStorage,
) {
    private val logger = Logger.withTag("MoneroWalletUseCase")
    private val moneroWalletService: MoneroWalletService get() = moneroWalletServiceProvider.service

    suspend fun createNew(): AccountType? = withContext(Dispatchers.IO) {
        val walletInnerName = generateMoneroWalletUseCase() ?: return@withContext null

        // check if the wallet we want to create already exists
        val walletFolder: File = moneroWalletStorage.walletsRootOrNull() ?: return@withContext null
        if (!walletFolder.isDirectory()) {
            logger.e { "Wallet dir " + walletFolder.absolutePath + "is not a directory" }
            return@withContext null
        }
        val cacheFile = File(walletFolder, walletInnerName)
        val keysFile = File(walletFolder, "$walletInnerName.keys")
        val addressFile = File(walletFolder, "$walletInnerName.address.txt")

        if (cacheFile.exists() || keysFile.exists() || addressFile.exists()) {
            logger.e { "Some wallet files already exist for ${cacheFile.absolutePath}" }
            return@withContext null
        }

        val newWalletFile = File(walletFolder, walletInnerName)
        val crazyPass = moneroWalletStorage.newWalletPassword()
        val currentNode = MoneroConfig.autoSelectNode()

        // get it from the connected node if we have one
        val restoreHeight = if (currentNode?.testRpcService() == true) {
            currentNode.height
        } else {
            -1
        }
        closeOpenedWallet()
        val newWallet = WalletManager.getInstance()
            .createWallet(
                newWalletFile,
                crazyPass,
                "English",
                restoreHeight
            )
        val walletStatus: Wallet.Status = newWallet.status
        if (!walletStatus.isOk) {
            logger.e { walletStatus.errorString }
        }
        val words = newWallet.getSeed("").split(" ")
        val height = newWallet.restoreHeight
        newWallet.close()

        return@withContext if (walletStatus.isOk) {
            AccountType.MnemonicMonero(
                words = words,
                password = crazyPass,
                height = height,
                walletInnerName = walletInnerName
            )
        } else {
            null
        }
    }

    suspend fun copyWalletFiles(fromAccount: AccountType.MnemonicMonero): AccountType.MnemonicMonero? =
        withContext(Dispatchers.IO) {
            val newWalletInnerName = generateMoneroWalletUseCase() ?: return@withContext null

            val walletFolder: File = moneroWalletStorage.walletsRootOrNull() ?: return@withContext null
            if (!walletFolder.isDirectory()) {
                logger.e { "Wallet dir " + walletFolder.absolutePath + "is not a directory" }
                return@withContext null
            }

            return@withContext if (copyFiles(
                    walletFolder,
                    fromAccount.walletInnerName,
                    newWalletInnerName
                )
            ) {
                AccountType.MnemonicMonero(
                    words = fromAccount.words,
                    password = fromAccount.password,
                    height = fromAccount.height,
                    walletInnerName = newWalletInnerName
                )
            } else {
                null
            }
        }

    private suspend fun copyFiles(
        dir: File,
        fromWalletInnerName: String,
        newWalletInnerName: String
    ): Boolean = withContext(Dispatchers.IO) {
        if (!dir.isDirectory) return@withContext false

        dir.listFiles()?.forEach { file ->
            val name = file.name
            if (name.startsWith("$fromWalletInnerName.")) {
                val extension = name.substringAfter('.', "")
                val newName = if (extension.isNotEmpty()) {
                    "$newWalletInnerName.$extension"
                } else {
                    newWalletInnerName
                }
                val target = File(dir, newName)
                if (target.exists()) {
                    logger.d { "Target file $target already exists, skipping copy" }
                    return@withContext false
                }
                Files.copy(file.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }

        return@withContext true
    }

    suspend fun restoreFromSeedAccount(
        accountType: SeedAccountType,
        height: Long
    ): AccountType.MnemonicMonero? =
        restore(MoneroWalletSeedConverter.getLegacySeed(accountType), height)

    suspend fun restore(
        words: List<String>,
        height: Long,
        crazyPassExisting: String? = null,
        walletInnerNameExisting: String? = null
    ): AccountType.MnemonicMonero? =
        withContext(Dispatchers.IO) {
            if (words.size != MoneroConfig.WORD_COUNT) {
                logger.d { "Wrong words count" }
            }

            val walletInnerName =
                walletInnerNameExisting ?: generateMoneroWalletUseCase() ?: return@withContext null

            val crazyPass = crazyPassExisting ?: moneroWalletStorage.newWalletPassword()
            val walletFolder: File = moneroWalletStorage.walletsRootOrNull() ?: return@withContext null
            val newWalletFile = File(walletFolder, walletInnerName)
            closeOpenedWallet()
            val newWallet = WalletManager.getInstance()
                .recoveryWallet(newWalletFile, crazyPass, words.joinToString(" "), "", height)

            val walletStatus: Wallet.Status = newWallet.status
            if (!walletStatus.isOk) {
                logger.e { walletStatus.errorString }
            }
            closeAndDropCache(newWallet, newWalletFile)

            return@withContext if (walletStatus.isOk) {
                AccountType.MnemonicMonero(
                    words = words,
                    password = crazyPass,
                    height = height,
                    walletInnerName = walletInnerName
                )
            } else {
                null
            }
        }

    // An open wallet locks its .keys file, and on Windows that lock stops the next open from reading it.
    private fun closeAndDropCache(wallet: Wallet, walletFile: File) {
        if (!wallet.close()) {
            logger.e { "The recovered Monero wallet could not be closed" }
        }
        logger.d { "New Wallet ${walletFile.absolutePath}" }
        // NEXT line is VERY important for correct update
        walletFile.delete() // when recovering wallets, the cache seems corrupt - so remove it
    }

    private fun closeOpenedWallet() {
        tryOrNull { moneroWalletService.stop(false) }
    }
}

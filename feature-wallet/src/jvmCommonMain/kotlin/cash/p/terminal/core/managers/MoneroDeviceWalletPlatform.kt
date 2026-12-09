package cash.p.terminal.core.managers

import cash.p.terminal.core.usecase.MoneroWalletStorage
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.useCases.MoneroWalletFiles
import com.m2049r.xmrwallet.model.Wallet
import com.m2049r.xmrwallet.model.WalletManager
import com.piratecash.monero.signer.HardwareWalletErrorCode
import com.piratecash.monero.signer.HardwareWalletOperationException
import java.io.File

internal interface MoneroDeviceWalletNative {
    fun requireAvailable()

    suspend fun create(
        walletFile: File,
        password: String,
        restoreHeight: Long,
        account: Account,
    ): String
}

internal class DefaultMoneroDeviceWalletNative(
    private val gateway: MoneroHardwareGateway,
) : MoneroDeviceWalletNative {
    override fun requireAvailable() {
        check(WalletManager.getInstance().wallet == null) { "A Monero wallet is already open" }
    }

    override suspend fun create(
        walletFile: File,
        password: String,
        restoreHeight: Long,
        account: Account,
    ): String = gateway.execute(account) { walletPublicKey ->
        val manager = WalletManager.getInstance()
        val wallet = manager.createWalletFromDevice(
            walletFile,
            password,
            restoreHeight,
            when (account.moneroHardwareDevice) {
                is AccountType.TrezorDevice -> Wallet.Device.Trezor
                is AccountType.LedgerDevice -> Wallet.Device.Ledger
            },
        )
        var walletFaulted = false
        useWallet(manager, wallet, walletFaulted = { walletFaulted }) {
            val status = wallet.status
            if (!status.isOk) {
                throw HardwareWalletOperationException(
                    status.hardwareWalletError ?: HardwareWalletErrorCode.Protocol,
                    status.errorString,
                )
            }
            storeMoneroWalletSafely(
                failureMessage = "Failed to store Monero device wallet",
                store = wallet::storeSafe,
                onNativeFault = { _ ->
                    walletFaulted = true
                    manager.clearManagedWalletIfCurrent(wallet)
                },
            )
            walletPublicKey
        }
    }

    private fun <T> useWallet(
        manager: WalletManager,
        wallet: Wallet,
        walletFaulted: () -> Boolean,
        block: () -> T,
    ): T = useMoneroDeviceWallet(
        close = {
            if (walletFaulted()) {
                true
            } else {
                manager.close(wallet, false)
            }
        },
        closeFailure = {
            wallet.status.toHardwareWalletCloseFailure(
                "Failed to close Monero device wallet",
            )
        },
        block = block,
    )
}

internal class MoneroDeviceWalletOwnershipRetainedException(
    cause: Throwable,
) : RuntimeException(cause.message, cause)

internal fun <T> useMoneroDeviceWallet(
    close: () -> Boolean,
    closeFailure: () -> Throwable,
    block: () -> T,
): T {
    val result = try {
        Result.success(block())
    } catch (error: Throwable) {
        Result.failure(error)
    }
    closeMoneroDeviceWallet(close, closeFailure)?.let { failure ->
        throwOwnershipRetained(result.exceptionOrNull(), failure)
    }
    return result.getOrThrow()
}

private fun throwOwnershipRetained(
    operationFailure: Throwable?,
    closeFailure: Throwable,
): Nothing {
    val cause = operationFailure?.apply { addSuppressed(closeFailure) } ?: closeFailure
    throw MoneroDeviceWalletOwnershipRetainedException(cause)
}

private fun closeMoneroDeviceWallet(
    close: () -> Boolean,
    closeFailure: () -> Throwable,
): Throwable? =
    try {
        if (close()) null else closeFailure()
    } catch (error: Throwable) {
        error
    }

internal class MoneroDeviceWalletFileStore(private val storage: MoneroWalletStorage) {

    fun newPassword(): String = storage.newWalletPassword()

    /** The first name with no file on disk, so a new wallet never replaces another wallet's files. */
    fun freeBaseName(account: Account): String {
        val first = storage.deviceWalletBaseName(account, 0)
        // One fixed name per account: only this account's failed attempt can hold it, and prepare() clears that.
        if (first == storage.deviceWalletBaseName(account, 1)) return first
        return generateSequence(0) { it + 1 }
            .map { attempt -> storage.deviceWalletBaseName(account, attempt) }
            .first { name -> files(name).all.none(File::exists) }
    }

    fun walletFile(baseName: String): File = files(baseName).cache

    fun prepare(baseName: String) {
        val root = storage.walletsRoot()
        require(root.isDirectory || root.mkdirs()) { "Monero wallet directory is unavailable" }
        check(cleanup(baseName)) { "Unable to remove incomplete Monero wallet files" }
    }

    fun valid(baseName: String): Boolean =
        files(baseName).required.all { it.isFile && it.length() > 0 }

    fun cleanup(baseName: String): Boolean =
        files(baseName).all.fold(true) { allDeleted, file ->
            (!file.exists() || file.delete()) && allDeleted
        }

    private fun files(baseName: String) = MoneroWalletFiles(storage.walletsRoot().resolve(baseName))
}

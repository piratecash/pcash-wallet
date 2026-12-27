package cash.p.terminal.shared.desktop

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import cash.p.terminal.core.StorageLockedException
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WalletConnectAvailability
import cash.p.terminal.network.data.WalletConnectAppMetaData
import cash.p.terminal.shared.desktop.vault.DesktopStorageSession
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.shared.desktop.vault.DesktopVaultFiles
import cash.p.terminal.shared.desktop.vault.SqlCipherDriverFactory
import co.touchlab.kermit.Logger
import com.reown.android.CoreClient
import com.reown.android.DesktopPlatform
import com.reown.android.relay.ConnectionType
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.sqlcipher.SqlCipherDriver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger as JulLogger

/**
 * Starts the WalletConnect SDK, once per vault: it stays open over locks and session switches, until the vault is
 * erased. When its storage does not open, WalletConnect stays unavailable; its files are never deleted because of that.
 */
class DesktopWalletConnect(
    private val vault: DesktopVault,
    private val files: DesktopVaultFiles,
    private val driverFactory: SqlCipherDriverFactory,
    private val sdk: WalletConnectSdk,
    private val availability: WalletConnectAvailability,
    private val sessionManager: Lazy<WCSessionManager>,
    private val dispatcherProvider: DispatcherProvider,
) {
    private val logger = Logger.withTag("DesktopWalletConnect")

    // Both under the vault lock.
    private var openAttempted = false
    private var driver: SqlCipherDriver? = null

    suspend fun start() {
        try {
            // Under the vault lock, so that a wipe cannot run between the check and the creation of the files.
            vault.mutex.withLock {
                if (openAttempted) return
                openSdk(vault.openSession() ?: throw StorageLockedException())
                availability.onInitialized()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return onFailure(e)
        } catch (e: LinkageError) {
            return onFailure(e)
        }
        WCDelegate.initialize()
        dispatcherProvider.applicationScope.launch { sessionManager.value.start() }
    }

    /** The caller holds the vault lock. Throws when the SDK may still have its files open. */
    suspend fun close() {
        if (!openAttempted) return
        availability.onClosed()
        try {
            sdk.shutdown()
        } catch (e: LinkageError) {
            throw IllegalStateException("The SDK could not be stopped", e)
        } finally {
            // Wipes its copy of the key.
            driver?.close()
            driver = null
            WCDelegate.onSdkClosed()
            openAttempted = false
        }
    }

    private fun openSdk(session: DesktopStorageSession) {
        val namesSecret = session.sharedNamesSecret() ?: throw StorageLockedException()
        val key = session.walletConnectKey ?: throw StorageLockedException()
        val directory = File(files.kitsDirectory, files.opaqueName(namesSecret, DIRECTORY))
        check(directory.isDirectory || directory.mkdirs()) { "The directory was not created" }
        openAttempted = true
        val keyedDriver = driverFactory.create(key).also { driver = it }
        sdk.initialize(directory, OpaqueNamesDriver(keyedDriver, files, namesSecret))
    }

    // Without the message: it may name the files.
    private fun onFailure(e: Throwable) = logger.w { "WalletConnect is unavailable: ${e::class.simpleName}" }

    private companion object {
        const val DIRECTORY = "walletconnect"
    }
}

/** The SDK names its databases after itself; on disk they get names that say nothing. */
private class OpaqueNamesDriver(
    private val driver: SQLiteDriver,
    private val files: DesktopVaultFiles,
    private val namesSecret: String,
) : SQLiteDriver by driver {
    override fun open(fileName: String): SQLiteConnection {
        val file = File(fileName)
        return driver.open(file.resolveSibling(files.opaqueName(namesSecret, file.name)).path)
    }
}

interface WalletConnectSdk {
    /** Throws when the databases in [storageDirectory] do not open. */
    fun initialize(storageDirectory: File, databaseDriver: SQLiteDriver)

    /**
     * Forgets the sessions and closes the databases, also after a failed [initialize], which may follow again.
     * Throws when a database may still be open.
     */
    suspend fun shutdown()
}

class ReownWalletConnectSdk(
    private val relayServerUrl: String = WalletConnectAppMetaData.relayServerUrl,
    private val telemetryEnabled: Boolean = true,
) : WalletConnectSdk {
    private val logger = Logger.withTag("ReownWalletConnectSdk")

    // The SDK logs topics and dApps. Held here, because JUL forgets the level of a logger nobody references.
    private val sdkLogger = JulLogger.getLogger("WalletConnectV2")

    override fun initialize(storageDirectory: File, databaseDriver: SQLiteDriver) {
        sdkLogger.level = Level.OFF
        CoreClient.initialize(
            platform = DesktopPlatform(storageDirectory, databaseDriver, APPLICATION_ID, userAgentOs()),
            metaData = WCDelegate.appMetaData,
            relayServerUrl = relayServerUrl,
            connectionType = ConnectionType.AUTOMATIC,
            telemetryEnabled = telemetryEnabled,
            // Only the relay reports here, and the SDK reconnects by itself.
            onError = { logger.w { "Relay error: ${it.throwable::class.simpleName}" } },
        )
        var failure: Throwable? = IllegalStateException("WalletKit gave no answer")
        // Answers before it returns.
        WalletKit.initialize(
            Wallet.Params.Init(core = CoreClient),
            onSuccess = { failure = null },
            onError = { failure = it.throwable },
        )
        failure?.let { throw it }
    }

    override suspend fun shutdown() {
        try {
            // For the dApps, which hear of it only when the relay is connected: the rows go with the files anyway.
            WalletKit.deleteAllSessionsLocally()
        } catch (e: Exception) {
            logger.w { "The sessions were not deleted: ${e::class.simpleName}" }
        } finally {
            CoreClient.shutdown()
        }
    }

    private fun userAgentOs(): String =
        "${System.getProperty("os.name").lowercase().replace(" ", "")}-${System.getProperty("os.version")}"

    private companion object {
        const val APPLICATION_ID = "cash.p.terminal"
    }
}

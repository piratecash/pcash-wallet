package cash.p.terminal.shared.desktop.session

import cash.p.terminal.core.managers.TonConnectManager
import cash.p.terminal.modules.walletconnect.ConnectionLinkResult
import cash.p.terminal.modules.walletconnect.SupportState
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WalletConnectAvailability
import cash.p.terminal.modules.walletconnect.WalletConnectEntry
import cash.p.terminal.shared.desktop.DesktopBalancePlatformActions
import cash.p.terminal.shared.desktop.ReownWalletConnectSdk
import cash.p.terminal.shared.desktop.WalletConnectSdk
import cash.p.terminal.shared.desktop.vault.CreateOutcome
import cash.p.terminal.shared.desktop.vault.DURESS_PASSWORD
import cash.p.terminal.shared.desktop.vault.DesktopVaultFiles
import cash.p.terminal.shared.desktop.vault.DesktopVaultState
import cash.p.terminal.shared.desktop.vault.MAIN_PASSWORD
import cash.p.terminal.shared.desktop.vault.UnlockOutcome
import cash.p.terminal.shared.desktop.vault.WipeOutcome
import cash.p.terminal.shared.desktop.vault.password
import cash.p.terminal.modules.pin.LevelOutcome
import cash.p.terminal.shared.desktop.journal.DesktopLoginJournalSecrets
import cash.p.terminal.shared.desktop.journal.JournalSecretOutcome
import cash.p.terminal.shared.desktop.vault.RESET_PASSWORD
import com.reown.android.CoreClient
import com.reown.walletkit.client.WalletKit
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopWalletConnectTest {
    private val dataDirectory = createTempDirectory("desktop-wc").toFile()
    private var graph: DesktopWalletGraph? = null

    @AfterTest
    fun tearDown() = runBlocking<Unit> {
        graph?.stop()
        CoreClient.shutdown()
        dataDirectory.deleteRecursively()
    }

    @Test
    fun start_realSdk_keepsItsEncryptedFilesUnderOpaqueNamesUntilTheWipe() = runBlocking<Unit> {
        val graph = startGraph(offlineRealSdk())
        assertTrue(kitFiles(graph).isEmpty(), "something was created before the first unlock")

        assertEquals(CreateOutcome.SUCCESS, graph.vault.create(password(MAIN_PASSWORD)))

        assertTrue(isAvailable(graph))
        assertTrue(WalletKit.getListOfActiveSessions().isEmpty())
        assertEquals(Level.OFF, Logger.getLogger("WalletConnectV2").level)
        val databases = kitFiles(graph).filter { it.isFile && it.readBytes().size > SQLITE_HEADER.length }
        assertTrue(databases.size >= SDK_DATABASES, "found only $databases")
        assertTrue(databases.none { String(it.readBytes(), Charsets.ISO_8859_1).startsWith(SQLITE_HEADER) })
        assertEquals(emptyList(), kitFiles(graph).map(File::getName).filterNot(DesktopKitFilesScanTest::isAllowedName))

        // Another root closes the storage session; the SDK keeps working on its own databases.
        assertEquals(LevelOutcome.SUCCESS, graph.vault.createHiddenWallet(password(DURESS_PASSWORD)))
        graph.vault.lock()
        assertEquals(UnlockOutcome.Success, graph.vault.unlock(password(DURESS_PASSWORD)))
        assertTrue(WalletKit.getListOfActiveSessions().isEmpty())

        assertEquals(WipeOutcome.SUCCESS, graph.wipe())
        assertEquals(emptyList(), kitFiles(graph))
        WalletKit.getListOfActiveSessions()
        assertEquals(emptyList(), kitFiles(graph), "the SDK recreated its files")
    }

    /** The packaged app orders the jars by itself, so an old copy may win there even when it loses here. */
    @Test
    fun runtimeClasspath_bouncyCastle_hasNoCopyTooOldForTheSdk() {
        val copies = javaClass.classLoader
            .getResources("org/bouncycastle/crypto/params/Ed25519PrivateKeyParameters.class")
            .toList()
            .map { it.path.substringBefore("!").substringAfterLast("/") }

        assertTrue(copies.isNotEmpty())
        assertEquals(emptyList(), copies.filter { "jdk15on" in it })
    }

    @Test
    fun start_storageDoesNotOpen_onlyWalletConnectIsUnavailableAndItsFilesStay() =
        assertOnlyWalletConnectUnavailable(IOException("corrupted"))

    @Test
    fun start_nativeLibraryDoesNotLoad_onlyWalletConnectIsUnavailableAndItsFilesStay() =
        assertOnlyWalletConnectUnavailable(UnsatisfiedLinkError("no native"))

    private fun assertOnlyWalletConnectUnavailable(failure: Throwable) = runBlocking<Unit> {
        val sdk = TestWalletConnectSdk(failure)
        val graph = startGraph(sdk)

        assertEquals(CreateOutcome.SUCCESS, graph.vault.create(password(MAIN_PASSWORD)))

        assertFalse(isAvailable(graph))
        assertEquals(SupportState.Unavailable, graph.koin.get<WalletConnectEntry>().supportState())
        assertEquals(SDK_DATABASES, durableFiles(sdk.directories.single()).size)

        // The rest of the wallet still follows the vault: each root gets its own accounts.
        val account = mnemonicAccount(isBackedUp = true)
        graph.accountManager.save(account)
        assertEquals(LevelOutcome.SUCCESS, graph.vault.createHiddenWallet(password(DURESS_PASSWORD)))
        relogin(graph, DURESS_PASSWORD)
        assertEquals(emptyList(), graph.accountManager.accounts)
        relogin(graph, MAIN_PASSWORD)
        assertEquals(listOf(account.id), graph.accountManager.accounts.map { it.id })
    }

    @Test
    fun start_lockAndAnotherRoot_openTheSdkOnceInOneDirectoryOfTheVault() = runBlocking<Unit> {
        val sdk = TestWalletConnectSdk(IOException("no network"))
        val graph = startGraph(sdk)
        assertTrue(sdk.directories.isEmpty())

        assertEquals(CreateOutcome.SUCCESS, graph.vault.create(password(MAIN_PASSWORD)))
        assertEquals(LevelOutcome.SUCCESS, graph.vault.createHiddenWallet(password(DURESS_PASSWORD)))
        relogin(graph, MAIN_PASSWORD)
        relogin(graph, DURESS_PASSWORD)
        assertEquals(1, sdk.directories.size)

        // The next process may start from the other root: same directory, same key.
        graph.restart()
        assertEquals(UnlockOutcome.Success, graph.vault.unlock(password(DURESS_PASSWORD)))
        assertEquals(2, sdk.directories.size)
        assertEquals(1, sdk.directories.distinct().size)
        assertEquals(SDK_DATABASES, durableFiles(sdk.directories.first()).size)
    }

    @Test
    fun secureReset_openSdk_closesItBeforeTheEraseAndOpensItForTheNewVault() = runBlocking<Unit> {
        val sdk = TestWalletConnectSdk()
        val graph = startGraph(sdk)
        assertEquals(CreateOutcome.SUCCESS, graph.vault.create(password(MAIN_PASSWORD)))
        val erased = sdk.connections.toList()

        secureReset(graph)

        assertEquals(SDK_DATABASES, erased.count { it.closedBeforeTheErase }, "closed before the files were deleted")
        assertEquals(2, sdk.directories.distinct().size, "each vault has a directory of its own")
        assertTrue(isAvailable(graph))
    }

    @Test
    fun secureReset_twice_startsTheSdkForEachVault() = runBlocking<Unit> {
        val sdk = TestWalletConnectSdk()
        val graph = startGraph(sdk)
        assertEquals(CreateOutcome.SUCCESS, graph.vault.create(password(MAIN_PASSWORD)))

        secureReset(graph)
        secureReset(graph, DURESS_PASSWORD)

        assertEquals(3, sdk.directories.distinct().size)
        assertEquals(2 * SDK_DATABASES, sdk.connections.count { it.closedBeforeTheErase })
        assertEquals(SDK_DATABASES, sdk.connections.count { !it.isClosed })
        assertTrue(isAvailable(graph))
    }

    @Test
    fun secureReset_startFailedHalfWay_closesWhatWasOpened() = runBlocking<Unit> {
        val sdk = TestWalletConnectSdk(IOException("corrupted"))
        val graph = startGraph(sdk)
        assertEquals(CreateOutcome.SUCCESS, graph.vault.create(password(MAIN_PASSWORD)))

        secureReset(graph)

        assertEquals(SDK_DATABASES, sdk.connections.count { it.closedBeforeTheErase })
        assertEquals(2, sdk.directories.distinct().size)
        assertFalse(isAvailable(graph))
    }

    @Test
    fun secureReset_sdkDidNotStop_restartsWithoutDeletingItsFiles() =
        assertRestartedWithoutDeletingTheFiles(IllegalStateException("still working"))

    @Test
    fun secureReset_nativeLibraryDoesNotLoad_restartsWithoutDeletingItsFiles() =
        assertRestartedWithoutDeletingTheFiles(UnsatisfiedLinkError("no native"))

    private fun assertRestartedWithoutDeletingTheFiles(shutdownFailure: Throwable) = runBlocking<Unit> {
        val sdk = TestWalletConnectSdk(onShutdown = { throw shutdownFailure })
        val graph = startGraph(sdk)
        assertEquals(CreateOutcome.SUCCESS, graph.vault.create(password(MAIN_PASSWORD)))

        setResetPassword(graph, RESET_PASSWORD)
        graph.vault.lock()
        assertEquals(UnlockOutcome.Failed, graph.vault.unlock(password(RESET_PASSWORD)))

        assertEquals(SDK_DATABASES, durableFiles(sdk.directories.single()).size)
        assertEquals(DesktopVaultState.NoVault, graph.vault.state.value)
        assertFalse(graph.koin.get<DesktopVaultFiles>().vaultFile.exists())
        assertFalse(isAvailable(graph))
        verify(exactly = 1) { graph.relauncher.relaunch(any()) }
    }

    /** The SDK of this test is not running, so a rejection through it would fail. */
    @Test
    fun close_proposalArrivedAfterTheSessionClosed_isForgottenWithoutTheSdk() = runBlocking<Unit> {
        val sdk = TestWalletConnectSdk(onShutdown = { WCDelegate.sessionProposalEvent = Pair(mockk(), mockk()) })
        val graph = startGraph(sdk)
        assertEquals(CreateOutcome.SUCCESS, graph.vault.create(password(MAIN_PASSWORD)))

        secureReset(graph)

        assertNull(WCDelegate.sessionProposalEvent)
        assertTrue(isAvailable(graph))
    }

    @Test
    fun secureReset_realSdk_keepsOnlyTheFilesOfTheNewVault() = runBlocking<Unit> {
        val graph = startGraph(offlineRealSdk())
        assertEquals(CreateOutcome.SUCCESS, graph.vault.create(password(MAIN_PASSWORD)))
        val erasedPairing = checkNotNull(CoreClient.Pairing.create())
        val erased = kitFiles(graph).toSet()

        secureReset(graph)

        assertTrue(isAvailable(graph))
        assertTrue(WalletKit.getListOfActiveSessions().isEmpty())
        assertTrue(erased.none(File::exists))
        val pairing = checkNotNull(CoreClient.Pairing.create())

        // The next process finds in the files what the new vault has put there, and nothing of the erased one.
        CoreClient.shutdown()
        graph.restart()
        assertEquals(UnlockOutcome.Success, graph.vault.unlock(password(RESET_PASSWORD)))
        assertTrue(isAvailable(graph))
        val pairings = CoreClient.Pairing.getPairings().map { it.topic }
        assertTrue(pairing.topic in pairings)
        assertFalse(erasedPairing.topic in pairings)
    }

    @Test
    fun openConnectionLink_notAWalletConnectLink_isOfferedToTonConnect() = runBlocking<Unit> {
        val ton = mockk<TonConnectManager> {
            every { openConnectionLink(any(), any()) } answers { firstArg<String>() == "tc://link" }
        }
        val entry = mockk<WalletConnectEntry> {
            coEvery { openConnectionLink(any()) } returns null
            coEvery { openConnectionLink("wc:link") } returns ConnectionLinkResult.InvalidLink
        }
        val actions = DesktopBalancePlatformActions(entry, ton)

        assertEquals(ConnectionLinkResult.InvalidLink, actions.openConnectionLink("wc:link", this))
        assertEquals(ConnectionLinkResult.Paired, actions.openConnectionLink("tc://link", this))
        assertNull(actions.openConnectionLink("0xAddress", this))
        verify(exactly = 0) { ton.openConnectionLink("wc:link", any()) }
    }

    private suspend fun relogin(graph: DesktopWalletGraph, password: String) {
        graph.vault.lock()
        assertEquals(UnlockOutcome.Success, graph.vault.unlock(password(password)))
    }

    private suspend fun secureReset(graph: DesktopWalletGraph, password: String = RESET_PASSWORD) {
        setResetPassword(graph, password)
        relogin(graph, password)
    }

    private suspend fun setResetPassword(graph: DesktopWalletGraph, password: String) {
        val secrets = graph.koin.get<DesktopLoginJournalSecrets>()
        assertEquals(JournalSecretOutcome.SUCCESS, secrets.setSecureResetPassword(password(password)))
    }

    private fun offlineRealSdk() = ReownWalletConnectSdk("ws://127.0.0.1:1?projectId=project", telemetryEnabled = false)

    private fun startGraph(sdk: WalletConnectSdk) =
        DesktopWalletGraph(dataDirectory, walletConnectSdk = sdk).start().also { graph = it }

    private fun isAvailable(graph: DesktopWalletGraph) = graph.koin.get<WalletConnectAvailability>().isAvailable

    private fun kitFiles(graph: DesktopWalletGraph): List<File> {
        val kits = graph.koin.get<DesktopVaultFiles>().kitsDirectory
        return kits.walkTopDown().filter { it != kits }.toList()
    }

    private fun durableFiles(directory: File) =
        directory.listFiles().orEmpty().filterNot { '-' in it.name }

    private companion object {
        const val SQLITE_HEADER = "SQLite format 3"
        const val SDK_DATABASES = 3
    }
}

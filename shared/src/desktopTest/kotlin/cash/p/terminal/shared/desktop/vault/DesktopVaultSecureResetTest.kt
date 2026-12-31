package cash.p.terminal.shared.desktop.vault

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.DefaultCurrencyManager
import cash.p.terminal.core.managers.SpamManager
import cash.p.terminal.core.managers.TransactionHiddenManager
import cash.p.terminal.core.tor.TorPlatform
import cash.p.terminal.modules.multiswap.providers.SwapProvidersRepository
import cash.p.terminal.shared.desktop.DesktopWalletSettingsStorage
import cash.p.terminal.shared.desktop.balanceHiddenManager
import cash.p.terminal.shared.desktop.tor.DesktopTorSettings
import cash.p.terminal.vault.UnlockResult
import cash.p.terminal.vault.VaultAction
import cash.p.terminal.wallet.favorites.MarketFavoritesManager
import io.horizontalsystems.core.BackgroundManagerState
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DesktopSettingsStore
import io.horizontalsystems.core.IEncryptionManager
import io.horizontalsystems.core.ILockoutStorage
import io.mockk.Runs
import io.mockk.andThenJust
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeTrue
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermission
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopVaultSecureResetTest {

    private val settingsDirectory = createTempDirectory("secure-reset-settings").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val settingsStore = DesktopSettingsStore(File(settingsDirectory, "settings.preferences_pb"), scope)
    private val walletSettings =
        DesktopWalletSettingsStorage(settingsStore, mockk(relaxed = true), mockk(relaxed = true))
    private val favoritesManager = mockk<MarketFavoritesManager>(relaxed = true)
    private val currencyManager = mockk<CurrencyManager>(relaxed = true)

    @AfterTest
    fun tearDown() {
        scope.cancel()
        settingsDirectory.deleteRecursively()
    }

    @Test
    fun unlock_resetPasswordAtColdStart_opensAFreshEmptyVaultWithIt() = resetScenario { fixture ->
        fixture.walletWithResetPassword()
        fixture.publishTag(VaultAction.ERASE_CONTACTS, ERASE_PASSWORD, fixture.session.rootSlot)
        fixture.files.contactsFile.apply { parentFile?.mkdirs() }.writeText("sealed")

        assertEquals(UnlockOutcome.Success, fixture.relogin(RESET_PASSWORD))

        assertIs<DesktopVaultState.Unlocked>(fixture.vault.state.value)
        assertEquals(emptyMap(), fixture.visibleAccounts())
        assertFalse(fixture.files.contactsFile.exists())
        assertEquals(1, fixture.walletLayer.storageErasures)
        listOf(MAIN_PASSWORD, ERASE_PASSWORD).forEach {
            assertEquals(UnlockResult.WrongPassword, fixture.passwordVault.unlock(password(it)), it)
        }
        assertFalse(
            fixture.passwordVault.matchesEraseTag(
                VaultAction.SECURE_RESET,
                password(RESET_PASSWORD),
                fixture.session.rootSlot,
            )
        )
        fixture.reloginOk(RESET_PASSWORD)
        assertEquals(emptyMap(), fixture.visibleAccounts())
    }

    @Test
    fun unlock_resetWithTheSessionOpen_releasesTheWalletBeforeTheEraseAndPublishesAfter() = resetScenario { fixture ->
        fixture.walletWithResetPassword()
        val before = fixture.session
        fixture.vault.lock()
        var erasedWhileLocked = false
        var releasedBetweenTheSlotAndTheFiles = false
        val kitFile = File(fixture.files.kitsDirectory, "kit").apply { parentFile.mkdirs() }
        kitFile.writeText("open")
        fixture.walletLayer.onErasing = {
            releasedBetweenTheSlotAndTheFiles =
                !fixture.files.vaultFile.exists() && kitFile.exists()
        }
        fixture.walletLayer.onErased = {
            erasedWhileLocked =
                fixture.vault.state.value == DesktopVaultState.Locked && fixture.vault.openSession() == null
        }

        assertEquals(UnlockOutcome.Success, fixture.vault.unlock(password(RESET_PASSWORD)))

        assertEquals(
            listOf("onSessionClosing", "awaitReleased", "onPreferencesReset", "onStorageErasing", "onStorageErased"),
            fixture.walletLayer.calls,
        )
        assertTrue(releasedBetweenTheSlotAndTheFiles)
        assertFalse(kitFile.exists())
        assertTrue(erasedWhileLocked)
        assertNotSame(before, (fixture.vault.state.value as DesktopVaultState.Unlocked).session)
        assertEquals(emptyMap(), fixture.visibleAccounts())
    }

    @Test
    fun verifyPassword_resetPasswordInsideTheApp_erasesNothingAndCountsAsWrong() = resetScenario { fixture ->
        fixture.walletWithResetPassword()
        val slot = fixture.session.rootSlot

        assertIs<UnlockOutcome.WrongPassword>(fixture.vault.verifyPassword(password(RESET_PASSWORD)))
        assertIs<UnlockOutcome.WrongPassword>(
            fixture.vault.verifyPassword(password(RESET_PASSWORD)) {
                fixture.passwordVault.matchesEraseTag(VaultAction.ERASE_CONTACTS, it, slot)
            }
        )
        assertEquals(
            ChangePasswordOutcome.WRONG_PASSWORD,
            fixture.vault.changePassword(password(RESET_PASSWORD), password(NEW_PASSWORD)),
        )

        assertEquals(3, fixture.lockoutStorage.failedAttempts)
        assertEquals(0, fixture.walletLayer.storageErasures)
        fixture.reloginOk()
        assertEquals(setOf(VaultLevelsFixture.MAIN_ACCOUNT), fixture.visibleAccounts().keys)
    }

    @Test
    fun unlock_settingsClearFailsOnce_erasesNothingAndTheRetryFinishesTheReset() {
        val store = mockk<DesktopSettingsStore>(relaxed = true)
        every { store.clearAll(any()) } throws IOException("datastore is busy") andThenJust Runs
        resetScenario(preferencesReset(store)) { fixture ->
            fixture.walletWithResetPassword()
            fixture.restart()

            assertIs<UnlockOutcome.WrongPassword>(fixture.vault.unlock(password(RESET_PASSWORD)))
            assertTrue(fixture.files.vaultFile.exists())
            assertEquals(1, fixture.lockoutStorage.failedAttempts)
            assertEquals(0, fixture.walletLayer.storageErasures)
            assertFalse("onStorageErasing" in fixture.walletLayer.calls)

            assertEquals(UnlockOutcome.Success, fixture.vault.unlock(password(RESET_PASSWORD)))
            assertEquals(emptyMap(), fixture.visibleAccounts())
        }
    }

    @Test
    fun unlock_favoritesClearFails_keepsTheWalletWithDefaultSettingsAndNoStalePassword() {
        coEvery { favoritesManager.clear() } throws IOException("favorites are busy") andThenJust Runs
        resetScenario { fixture ->
            val transactionHiddenManager = transactionHiddenManager()
            fixture.walletLayer.preferenceHolders = listOf(transactionHiddenManager)
            fixture.walletWithResetPassword()
            transactionHiddenManager.setSeparatePin("1234")
            settingsStore.launchPage = "market"
            fixture.restart()

            assertIs<UnlockOutcome.WrongPassword>(fixture.vault.unlock(password(RESET_PASSWORD)))

            assertEquals(null, settingsStore.launchPage)
            verify { currencyManager.setBaseCurrencyCode(DefaultCurrencyManager.DEFAULT_CURRENCY_CODE) }
            assertFalse(transactionHiddenManager.transactionHiddenFlow.value.transactionAutoHidePinExists)
            assertTrue(fixture.files.vaultFile.exists())
            fixture.reloginOk()
            assertEquals(setOf(VaultLevelsFixture.MAIN_ACCOUNT), fixture.visibleAccounts().keys)
        }
    }

    @Test
    fun unlock_orphanSlotCopyCannotBeDeleted_keepsTheWalletTheFailedAttemptsAndTheQueuedJournalEntries() =
        resetScenario(lockoutStorage = settingsStore) { fixture ->
            fixture.walletWithResetPassword()
            settingsStore.failedAttempts = 2
            // A non-empty directory in a temp copy's place makes File.delete fail on every OS.
            val orphan = File(fixture.dataDirectory, "vault.pcv.123.tmp")
            File(orphan, "content").apply { parentFile.mkdirs() }.writeBytes(byteArrayOf(1))
            fixture.restart()
            val generation = fixture.vault.mailbox.wipeGeneration

            assertIs<UnlockOutcome.WrongPassword>(fixture.vault.unlock(password(RESET_PASSWORD)))

            assertTrue(fixture.files.vaultFile.exists())
            assertEquals(generation, fixture.vault.mailbox.wipeGeneration)
            assertEquals(3, settingsStore.failedAttempts)
            orphan.deleteRecursively()
            fixture.reloginOk()
            assertEquals(setOf(VaultLevelsFixture.MAIN_ACCOUNT), fixture.visibleAccounts().keys)
        }

    @Test
    fun unlock_slotFileCannotBeDeleted_keepsTheWallet() = resetScenario { fixture ->
        val directory = fixture.dataDirectory.toPath()
        assumeTrue(Files.getFileAttributeView(directory, PosixFileAttributeView::class.java) != null)
        fixture.walletWithResetPassword()
        fixture.restart()
        val permissions = Files.getPosixFilePermissions(directory)
        val readOnly = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_EXECUTE)
        Files.setPosixFilePermissions(directory, readOnly)

        try {
            assertIs<UnlockOutcome.WrongPassword>(fixture.vault.unlock(password(RESET_PASSWORD)))
            assertTrue(fixture.files.vaultFile.exists())
            assertFalse("onStorageErasing" in fixture.walletLayer.calls)
        } finally {
            Files.setPosixFilePermissions(directory, permissions)
        }

        fixture.reloginOk()
        assertEquals(setOf(VaultLevelsFixture.MAIN_ACCOUNT), fixture.visibleAccounts().keys)
    }

    @Test
    fun unlock_walletReleaseTimesOut_erasesNothingAndCountsAsWrong() = runTest {
        val fixture = VaultLevelsFixture(io = UnconfinedTestDispatcher(testScheduler))
        try {
            fixture.walletWithResetPassword()
            fixture.vault.lock()
            fixture.walletLayer.onReleased = { awaitCancellation() }

            assertIs<UnlockOutcome.WrongPassword>(fixture.vault.unlock(password(RESET_PASSWORD)))

            assertTrue(fixture.files.vaultFile.exists())
            assertEquals(0, fixture.walletLayer.storageErasures)
            assertFalse("onStorageErasing" in fixture.walletLayer.calls)
            assertEquals(1, fixture.lockoutStorage.failedAttempts)
            fixture.walletLayer.onReleased = {}
            assertEquals(UnlockOutcome.Success, fixture.vault.unlock(password(MAIN_PASSWORD)))
            assertEquals(setOf(VaultLevelsFixture.MAIN_ACCOUNT), fixture.visibleAccounts().keys)
        } finally {
            fixture.tearDown()
        }
    }

    @Test
    fun unlock_reset_putsTheCachedPreferencesBackToDefaultsButKeepsTorInTheSameWrite() {
        val store = spyk(settingsStore)
        resetScenario(preferencesReset(store)) { fixture -> resetsCachedPreferencesButKeepsTor(fixture, store) }
    }

    private suspend fun resetsCachedPreferencesButKeepsTor(fixture: VaultLevelsFixture, store: DesktopSettingsStore) {
        val transactionHiddenManager = transactionHiddenManager()
        val balanceHiddenManager = balanceHiddenManager(settingsStore, fixture.dispatcherProvider)
        val swapProviders = SwapProvidersRepository(walletSettings)
        val spamManager = spamManager(fixture.dispatcherProvider)
        fixture.walletLayer.preferenceHolders =
            listOf(transactionHiddenManager, balanceHiddenManager, swapProviders, spamManager)
        val torSettings = DesktopTorSettings(settingsStore, mockk<TorPlatform> { every { isSupported } returns true })
        fixture.walletWithResetPassword()
        transactionHiddenManager.setSeparatePin("1234")
        balanceHiddenManager.setBalanceAutoHidden(true)
        swapProviders.disable(OLD_PROVIDER)
        spamManager.updateFilterHideSuspiciousTx(false)
        torSettings.torEnabled = true
        fixture.restart()

        assertEquals(UnlockOutcome.Success, fixture.vault.unlock(password(RESET_PASSWORD)))

        assertFalse(transactionHiddenManager.transactionHiddenFlow.value.transactionAutoHidePinExists)
        balanceHiddenManager.autoHide()
        assertFalse(balanceHiddenManager.balanceHiddenFlow.value)
        assertEquals(emptySet(), swapProviders.disabledIds.value)
        assertTrue(spamManager.hideSuspiciousTx)
        swapProviders.disable(NEW_PROVIDER)
        assertEquals(setOf(NEW_PROVIDER), walletSettings.disabledProviderIds)
        assertTrue(torSettings.torEnabled)
        val kept = settingsStore.lockoutKeys + DesktopTorSettings.TOR_ENABLED
        verify(exactly = 1) { store.clearAll(kept) }
        verify(exactly = 0) { store.setFlag(DesktopTorSettings.TOR_ENABLED, any()) }
    }

    @Test
    fun unlock_settingsStoreUnwritable_answersWrongPasswordInsteadOfHanging() {
        val store = mockk<DesktopSettingsStore>(relaxed = true)
        every { store.clearAll(any()) } throws IOException("read-only file system")
        resetScenario(preferencesReset(store), UnwritableLockoutStorage()) { fixture ->
            fixture.walletWithResetPassword()
            fixture.restart()

            val outcome = fixture.vault.unlock(password(RESET_PASSWORD))
            assertEquals(UnlockOutcome.WrongPassword(attemptsLeft = null), outcome)
            assertTrue(fixture.files.vaultFile.exists())
        }
    }

    @Test
    fun unlock_creationFailsAfterTheErase_restartsTheProcessOnceAndNeverCreatesInIt() {
        val preferencesReset = mockk<DesktopPreferencesReset>(relaxed = true)
        val incompleteReset = mockk<IncompleteResetHandler>(relaxed = true)
        resetScenario(preferencesReset) { fixture ->
            fixture.incompleteReset = incompleteReset
            fixture.walletWithResetPassword()
            fixture.restart()
            fixture.driverFactory.failAll = true

            assertEquals(UnlockOutcome.Failed, fixture.vault.unlock(password(RESET_PASSWORD)))

            assertEquals(DesktopVaultState.NoVault, fixture.vault.state.value)
            assertFalse(fixture.files.vaultFile.exists())
            verify(exactly = 1) { incompleteReset.restartAfterIncompleteReset() }
            fixture.driverFactory.failAll = false
            assertEquals(CreateOutcome.FAILED, fixture.vault.create(password(RESET_PASSWORD)))
            coVerify(exactly = 1) { preferencesReset.resetStored(any()) }
        }
    }

    @Test
    fun unlock_lockedOut_erasesNothing() = resetScenario { fixture ->
        fixture.walletWithResetPassword()
        fixture.restart()
        repeat(MAX_WRONG_ATTEMPTS) { fixture.vault.unlock(password(NEW_PASSWORD)) }

        assertIs<UnlockOutcome.LockedOut>(fixture.vault.unlock(password(RESET_PASSWORD)))

        assertTrue(fixture.files.vaultFile.exists())
        assertEquals(0, fixture.walletLayer.storageErasures)
    }

    @Test
    fun unlock_resetPasswordOfTheDuressLevel_erasesEveryLevel() = resetScenario { fixture ->
        fixture.mainWithDuress()
        fixture.reloginOk(DURESS_PASSWORD)
        fixture.publishTag(VaultAction.SECURE_RESET, RESET_PASSWORD, fixture.session.rootSlot)

        assertEquals(UnlockOutcome.Success, fixture.relogin(RESET_PASSWORD))

        assertEquals(emptyMap(), fixture.visibleAccounts())
        listOf(MAIN_PASSWORD, DURESS_PASSWORD).forEach {
            assertEquals(UnlockResult.WrongPassword, fixture.passwordVault.unlock(password(it)), it)
        }
    }

    /** One account at the main level, whose secure-reset password is [RESET_PASSWORD]. */
    private suspend fun VaultLevelsFixture.walletWithResetPassword() {
        create()
        addAccount(VaultLevelsFixture.MAIN_ACCOUNT)
        publishTag(VaultAction.SECURE_RESET, RESET_PASSWORD, session.rootSlot)
    }

    private fun resetScenario(
        preferencesReset: DesktopPreferencesReset = preferencesReset(settingsStore),
        lockoutStorage: ILockoutStorage = FakeLockoutStorage(),
        block: suspend (VaultLevelsFixture) -> Unit,
    ) = runBlocking {
        val fixture = VaultLevelsFixture(preferencesReset, lockoutStorage)
        try {
            block(fixture)
        } finally {
            fixture.tearDown()
        }
    }

    private fun preferencesReset(store: DesktopSettingsStore) = DesktopPreferencesReset(
        settingsStore = store,
        favoritesManager = favoritesManager,
        currencyManager = currencyManager,
        chartIndicatorManager = mockk(relaxed = true),
        languageManager = mockk(relaxed = true),
        themeService = mockk(relaxed = true),
        launchScreenService = mockk(relaxed = true),
        balanceViewTypeManager = mockk(relaxed = true),
        ledgerTokenDescriptors = mockk(relaxed = true),
    )

    private fun transactionHiddenManager() = TransactionHiddenManager(
        localStorage = walletSettings,
        encryptionManager = mockk<IEncryptionManager> { every { encrypt(any()) } answers { firstArg() } },
        pinStateInfo = mockk(relaxed = true),
        backgroundManager = mockk { every { stateFlow } returns MutableStateFlow(BackgroundManagerState.Unknown) },
    )

    private fun spamManager(dispatcherProvider: TestDispatcherProvider) = SpamManager(
        localStorage = walletSettings,
        spamAddressStorage = mockk(relaxed = true),
        transactionAdapterManager = mockk { every { adaptersReadyFlow } returns MutableStateFlow(emptyMap()) },
        dispatcherProvider = dispatcherProvider,
    )

    private class UnwritableLockoutStorage : ILockoutStorage {
        override var failedAttempts: Int?
            get() = null
            set(_) = throw IOException("read-only file system")
        override var lockoutUptime: Long?
            get() = null
            set(_) = throw IOException("read-only file system")
    }

    private companion object {
        const val ERASE_PASSWORD = "Erase-password7"
        const val OLD_PROVIDER = "old-provider"
        const val NEW_PROVIDER = "new-provider"
        const val MAX_WRONG_ATTEMPTS = 20
    }
}

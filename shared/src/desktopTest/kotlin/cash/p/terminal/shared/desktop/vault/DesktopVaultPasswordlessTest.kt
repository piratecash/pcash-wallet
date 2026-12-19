package cash.p.terminal.shared.desktop.vault

import cash.p.terminal.shared.desktop.journal.journalScenario
import cash.p.terminal.vault.PasswordVault
import cash.p.terminal.vault.VaultAction
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DesktopVaultPasswordlessTest {

    @Test
    fun enterWithoutPassword_emptyPassword_unlocksWithPasswordEmptyBeforePublish() = runBlocking {
        val fixture = DesktopVaultFixture()
        try {
            fixture.vault().apply { create(password(EMPTY)); close() }
            // A real I/O thread, so the unconfined watcher runs inside the write that publishes Unlocked.
            val vault = fixture.vault(io = Dispatchers.IO)
            var emptyAtPublish: Boolean? = null
            val watcher = launch(Dispatchers.Unconfined) {
                vault.state.first { it is DesktopVaultState.Unlocked }
                emptyAtPublish = vault.passwordEmpty.value
            }

            assertTrue(vault.enterWithoutPassword())

            watcher.join()
            assertEquals(true, emptyAtPublish)
        } finally {
            fixture.tearDown()
        }
    }

    @Test
    fun enterWithoutPassword_markerWithRealPassword_staysLockedNoAttemptNoJournal() = levelsScenario { fixture ->
        val events = RecordingLoginEvents().also { fixture.loginEvents = it }
        fixture.create()
        fixture.passwordlessMark.mainPasswordEmpty = true
        fixture.restart()

        assertFalse(fixture.vault.enterWithoutPassword())

        assertEquals(DesktopVaultState.Locked, fixture.vault.state.value)
        assertNull(fixture.lockoutStorage.failedAttempts)
        assertEquals(0, events.failedUnlocks)
        assertFalse(fixture.passwordlessMark.mainPasswordEmpty)
    }

    @Test
    fun enterWithoutPassword_emptyMatchesEraseTag_contactsKeptNoAttempt() = levelsScenario { fixture ->
        val events = RecordingLoginEvents().also { fixture.loginEvents = it }
        fixture.create()
        val slot = fixture.session.rootSlot
        fixture.publishTag(VaultAction.ERASE_CONTACTS, EMPTY, slot)
        fixture.files.contactsFile.apply { parentFile.mkdirs() }.writeText("contacts")
        fixture.passwordlessMark.mainPasswordEmpty = true
        fixture.restart()

        assertFalse(fixture.vault.enterWithoutPassword())

        assertTrue(fixture.files.contactsFile.exists())
        assertEquals(0, events.erasures)
        assertEquals(0, events.failedUnlocks)
        assertNull(fixture.lockoutStorage.failedAttempts)
        // The same input typed on the lock screen erases: the silent attempt did see the erase tag.
        fixture.vault.unlock(password(EMPTY))
        assertEquals(1, events.erasures)
    }

    @Test
    fun enterWithoutPassword_markerNotSet_staysLockedWithoutVaultAccess() = runBlocking {
        val fixture = DesktopVaultFixture()
        try {
            fixture.vault().apply { create(password(EMPTY)); close() }
            fixture.passwordlessMark.mainPasswordEmpty = false
            val passwordVault = spyk(PasswordVault(fixture.files.vaultFile, TEST_ARGON2))
            val vault = fixture.vault(passwordVault = passwordVault)

            assertFalse(vault.enterWithoutPassword())

            assertEquals(DesktopVaultState.Locked, vault.state.value)
            verify(exactly = 0) { passwordVault.unlock(any()) }
        } finally {
            fixture.tearDown()
        }
    }

    @Test
    fun unlock_silentWithNonEmptyPassword_refusedWithoutVaultAccess() = runBlocking {
        val fixture = DesktopVaultFixture()
        try {
            fixture.vault().apply { create(password(MAIN_PASSWORD)); close() }
            fixture.passwordlessMark.mainPasswordEmpty = true
            val passwordVault = spyk(PasswordVault(fixture.files.vaultFile, TEST_ARGON2))
            val vault = fixture.vault(passwordVault = passwordVault)

            assertEquals(UnlockOutcome.Failed, vault.unlock(password(MAIN_PASSWORD), silent = true))

            assertEquals(DesktopVaultState.Locked, vault.state.value)
            verify(exactly = 0) { passwordVault.unlock(any()) }
        } finally {
            fixture.tearDown()
        }
    }

    @Test
    fun enterWithoutPassword_alreadyUnlocked_returnsFalseAndKeepsTheSession() = levelsScenario { fixture ->
        fixture.create(EMPTY)
        val session = fixture.session

        assertFalse(fixture.vault.enterWithoutPassword())

        assertSame(session, fixture.session)
    }

    @Test
    fun enterWithoutPassword_duringLockout_entersAndKeepsCounterAndDeadline() = levelsScenario { fixture ->
        fixture.create(EMPTY)
        fixture.vault.lock()
        repeat(LOCKOUT_ATTEMPTS) { fixture.vault.unlock(password(MAIN_PASSWORD)) }
        val attempts = assertNotNull(fixture.lockoutStorage.failedAttempts)
        val deadline = fixture.lockoutStorage.lockoutUptime
        fixture.restart()

        assertTrue(fixture.vault.enterWithoutPassword())

        assertEquals(attempts, fixture.lockoutStorage.failedAttempts)
        assertEquals(deadline, fixture.lockoutStorage.lockoutUptime)
    }

    @Test
    fun enterWithoutPassword_storageFailsAfterProof_counterUnchanged() = runBlocking {
        val fixture = DesktopVaultFixture()
        try {
            fixture.vault().apply {
                create(password(EMPTY))
                lock()
                unlock(password(MAIN_PASSWORD))
                close()
            }
            val vault = fixture.vault(driverFactory = failingDriverFactory())

            assertFalse(vault.enterWithoutPassword())

            assertEquals(DesktopVaultState.Locked, vault.state.value)
            assertEquals(1, fixture.lockoutStorage.failedAttempts)
        } finally {
            fixture.tearDown()
        }
    }

    @Test
    fun enterWithoutPassword_warmAfterLock_entersTheSameSession() = levelsScenario { fixture ->
        fixture.create(EMPTY)
        val session = fixture.session
        fixture.vault.lock()

        assertTrue(fixture.vault.enterWithoutPassword())

        assertSame(session, fixture.session)
        assertTrue(fixture.vault.passwordEmpty.value)
    }

    @Test
    fun enterWithoutPassword_warmJournalNotReady_switchKeepsPasswordEmptyTrue() = journalScenario { journal ->
        val fixture = journal.levels
        fixture.create(EMPTY)
        val journalFile = fixture.files.journalFile(fixture.session.rootSlot)
        journal.breakFile(journalFile)
        fixture.reloginOk(EMPTY)
        val brokenSession = fixture.session
        fixture.vault.lock()
        journal.restoreFile(journalFile)

        assertTrue(fixture.vault.enterWithoutPassword())

        val vault = fixture.vault
        assertIs<DesktopVaultState.Unlocked>(vault.state.value)
        assertTrue(brokenSession !== fixture.session)
        assertTrue(vault.passwordEmpty.value)
    }

    @Test
    fun create_secondPressWithOtherPassword_keepsPasswordEmptyOfTheFirst() = levelsScenario { fixture ->
        fixture.create(EMPTY)

        assertEquals(CreateOutcome.SUCCESS, fixture.vault.create(password(MAIN_PASSWORD)))

        assertTrue(fixture.vault.passwordEmpty.value)
        assertTrue(fixture.passwordlessMark.mainPasswordEmpty)
    }

    @Test
    fun unlock_manualEmptyWithoutMarker_setsMarker() = levelsScenario { fixture ->
        fixture.create(EMPTY)
        fixture.passwordlessMark.mainPasswordEmpty = false

        fixture.reloginOk(EMPTY)

        assertTrue(fixture.passwordlessMark.mainPasswordEmpty)
        assertTrue(fixture.vault.passwordEmpty.value)
    }

    @Test
    fun changePassword_toEmpty_refusedAndOldStillOpens() = levelsScenario { fixture ->
        fixture.create()

        assertEquals(
            ChangePasswordOutcome.FAILED,
            fixture.vault.changePassword(password(MAIN_PASSWORD), password(EMPTY)),
        )

        assertFalse(fixture.vault.passwordEmpty.value)
        fixture.reloginOk(MAIN_PASSWORD)
    }

    @Test
    fun changePassword_emptyToStrong_clearsMarkerAndState() = levelsScenario { fixture ->
        fixture.create(EMPTY)

        assertEquals(
            ChangePasswordOutcome.SUCCESS,
            fixture.vault.changePassword(password(EMPTY), password(MAIN_PASSWORD)),
        )

        assertFalse(fixture.vault.passwordEmpty.value)
        assertFalse(fixture.passwordlessMark.mainPasswordEmpty)
    }

    private class RecordingLoginEvents : VaultLoginEvents {
        var failedUnlocks = 0
        var erasures = 0

        override fun onEntered(session: DesktopStorageSession) = Unit

        override fun onFailedUnlock() {
            failedUnlocks++
        }

        override fun onEraseContacts() {
            erasures++
        }
    }

    private companion object {
        const val EMPTY = ""
        const val LOCKOUT_ATTEMPTS = 5
    }
}

private suspend fun DesktopVault.enterWithoutPassword(): Boolean =
    unlock(CharArray(0), silent = true) == UnlockOutcome.Success

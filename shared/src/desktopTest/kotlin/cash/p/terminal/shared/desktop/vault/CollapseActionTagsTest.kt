package cash.p.terminal.shared.desktop.vault

import cash.p.terminal.vault.UnlockResult
import cash.p.terminal.vault.VaultAction
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CollapseActionTagsTest {

    @Test
    fun collapseLevelsAbove_envelopeFreeFailsAfterTheTagClear_retiredResetPasswordDoesNothingAtColdStart() =
        levelsScenario { fixture ->
            mainWithResetPasswordInDuress(fixture)

            collapseFailingFromAdoption(fixture, readOnly = fixture.dataDirectory)
            fixture.restart()

            assertEquals(UnlockResult.WrongPassword, fixture.passwordVault.unlock(password(RESET_PASSWORD)))
            assertIs<UnlockResult.Success>(fixture.passwordVault.unlock(password(DURESS_PASSWORD))).session.close()
            fixture.reloginOk()
            assertNull(fixture.session.chain.root.meta.collapse)
            assertEquals(UnlockResult.WrongPassword, fixture.passwordVault.unlock(password(DURESS_PASSWORD)))
        }

    @Test
    fun collapseLevelsAbove_crashAfterEnvelopesFreed_retiredResetPasswordDoesNothingAtColdStart() =
        levelsScenario { fixture ->
            mainWithResetPasswordInDuress(fixture)
            fixture.checkpoints.crashAt(StorageCheckpoint.COLLAPSE_ENVELOPES_FREED)

            fixture.assertCrashes { fixture.router.collapseLevelsAbove(0) }
            fixture.restart()

            assertEquals(UnlockResult.WrongPassword, fixture.passwordVault.unlock(password(RESET_PASSWORD)))
        }

    @Test
    fun collapseLevelsAbove_tagClearFails_freesNothingAndTheNextLoginFinishes() = levelsScenario { fixture ->
        mainWithResetPasswordInDuress(fixture)

        collapseFailingFromAdoption(fixture, readOnly = fixture.files.vaultDirectory)
        fixture.restart()

        assertEquals(UnlockResult.SecureReset, fixture.passwordVault.unlock(password(RESET_PASSWORD)))
        assertIs<UnlockResult.Success>(fixture.passwordVault.unlock(password(DURESS_PASSWORD))).session.close()
        fixture.reloginOk()
        assertNull(fixture.session.chain.root.meta.collapse)
        assertEquals(UnlockResult.WrongPassword, fixture.passwordVault.unlock(password(RESET_PASSWORD)))
        assertEquals(UnlockResult.WrongPassword, fixture.passwordVault.unlock(password(DURESS_PASSWORD)))
    }

    private suspend fun mainWithResetPasswordInDuress(fixture: VaultLevelsFixture) {
        fixture.mainWithDuress()
        fixture.reloginOk(DURESS_PASSWORD)
        fixture.publishTag(VaultAction.SECURE_RESET, RESET_PASSWORD, fixture.session.rootSlot)
        fixture.reloginOk()
    }

    /** [readOnly] takes no new file once the accounts are adopted, so the collapse fails within its finish. */
    private fun collapseFailingFromAdoption(fixture: VaultLevelsFixture, readOnly: File) {
        var madeReadOnly = false
        fixture.checkpoints.onReached = {
            if (it == StorageCheckpoint.COLLAPSE_ACCOUNTS_ADOPTED) madeReadOnly = readOnly.setWritable(false)
        }
        try {
            assertFails { fixture.router.collapseLevelsAbove(0) }
            // Otherwise the failure above could be anything but the write this test is about.
            assertTrue(madeReadOnly)
        } finally {
            fixture.checkpoints.onReached = {}
            readOnly.setWritable(true)
        }
    }
}

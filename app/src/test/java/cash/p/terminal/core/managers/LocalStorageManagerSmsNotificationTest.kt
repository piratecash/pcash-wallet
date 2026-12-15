package cash.p.terminal.core.managers

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LocalStorageManagerSmsNotificationTest {

    private val storage = LocalStorageManager(
        ApplicationProvider.getApplicationContext<Application>()
            .getSharedPreferences("local_storage_sms_test", Context.MODE_PRIVATE)
    )

    @Test
    fun getSmsNotificationEnabled_neverToggledWithSavedConfig_true() {
        saveConfig()

        assertTrue(storage.getSmsNotificationEnabled(LEVEL))
    }

    @Test
    fun getSmsNotificationEnabled_neverToggledNoConfig_false() {
        assertFalse(storage.getSmsNotificationEnabled(LEVEL))
    }

    @Test
    fun getSmsNotificationEnabled_toggledOffWithSavedConfig_false() {
        saveConfig()
        storage.setSmsNotificationEnabled(LEVEL, false)

        assertFalse(storage.getSmsNotificationEnabled(LEVEL))
    }

    @Test
    fun getSmsNotificationEnabled_toggledOnOtherLevel_doesNotAffectLevel() {
        storage.setSmsNotificationEnabled(LEVEL + 1, true)

        assertFalse(storage.getSmsNotificationEnabled(LEVEL))
    }

    @Test
    fun saveSmsNotificationConfig_persistsAllFieldsAndEnabledAtomically() {
        storage.saveSmsNotificationConfig(
            level = LEVEL,
            accountId = "account-1",
            address = "u1recipient",
            memo = "duress memo",
            enabled = true,
        )

        assertEquals("account-1", storage.getSmsNotificationAccountId(LEVEL))
        assertEquals("u1recipient", storage.getSmsNotificationAddress(LEVEL))
        assertEquals("duress memo", storage.getSmsNotificationMemo(LEVEL))
        assertTrue(storage.getSmsNotificationEnabled(LEVEL))
    }

    @Test
    fun saveSmsNotificationConfig_enabledFalse_persistsConfigWithDisabledFlag() {
        storage.saveSmsNotificationConfig(
            level = LEVEL,
            accountId = "account-1",
            address = "u1recipient",
            memo = "duress memo",
            enabled = false,
        )

        assertEquals("account-1", storage.getSmsNotificationAccountId(LEVEL))
        assertEquals("u1recipient", storage.getSmsNotificationAddress(LEVEL))
        assertEquals("duress memo", storage.getSmsNotificationMemo(LEVEL))
        assertFalse(storage.getSmsNotificationEnabled(LEVEL))
    }

    @Test
    fun clearSmsNotificationConfig_existingConfig_clearsAllFieldsAndDisablesLevelOnly() {
        storage.saveSmsNotificationConfig(
            level = LEVEL,
            accountId = "account-1",
            address = "u1recipient",
            memo = "duress memo",
            enabled = true,
        )
        storage.saveSmsNotificationConfig(
            level = LEVEL + 1,
            accountId = "account-2",
            address = "u1other",
            memo = "other memo",
            enabled = true,
        )

        storage.clearSmsNotificationConfig(LEVEL)

        assertNull(storage.getSmsNotificationAccountId(LEVEL))
        assertNull(storage.getSmsNotificationAddress(LEVEL))
        assertNull(storage.getSmsNotificationMemo(LEVEL))
        assertFalse(storage.getSmsNotificationEnabled(LEVEL))
        assertEquals("account-2", storage.getSmsNotificationAccountId(LEVEL + 1))
        assertTrue(storage.getSmsNotificationEnabled(LEVEL + 1))
    }

    private fun saveConfig() {
        storage.setSmsNotificationAccountId(LEVEL, "account-1")
        storage.setSmsNotificationAddress(LEVEL, "zs1recipient")
    }

    private companion object {
        const val LEVEL = 0
    }
}

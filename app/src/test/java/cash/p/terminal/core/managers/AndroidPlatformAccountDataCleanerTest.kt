package cash.p.terminal.core.managers

import cash.p.terminal.core.ILocalStorage
import cash.p.terminal.modules.pin.core.PinDbStorage
import cash.p.terminal.tangem.domain.usecase.IClearPendingTangemImportUseCase
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Test

class AndroidPlatformAccountDataCleanerTest {

    private val smsNotificationSettings = mockk<ILocalStorage>(relaxed = true)
    private val pinDbStorage = mockk<PinDbStorage>(relaxed = true)
    private val clearPendingTangemImportUseCase = mockk<IClearPendingTangemImportUseCase>(relaxed = true)
    private val cleaner = AndroidPlatformAccountDataCleaner(
        smsNotificationSettings,
        pinDbStorage,
        clearPendingTangemImportUseCase,
    )

    @Test
    fun clear_smsNotificationConfigured_clearsSmsSettings() {
        val accountId = "acc-sms"

        every { pinDbStorage.getAllLevels() } returns listOf(0, 1, 2)
        every { smsNotificationSettings.getSmsNotificationAccountId(0) } returns "other-account"
        every { smsNotificationSettings.getSmsNotificationAccountId(1) } returns accountId
        every { smsNotificationSettings.getSmsNotificationAccountId(2) } returns null

        cleaner.clear(accountId)

        // Should only clear level 1 where accountId matches
        verify(exactly = 0) { smsNotificationSettings.clearSmsNotificationConfig(0) }
        verify(exactly = 1) { smsNotificationSettings.clearSmsNotificationConfig(1) }
        verify(exactly = 0) { smsNotificationSettings.clearSmsNotificationConfig(2) }
    }

    @Test
    fun clear_noSmsNotification_doesNotClearSettings() {
        val accountId = "acc-no-sms"

        every { pinDbStorage.getAllLevels() } returns listOf(0, 1)
        every { smsNotificationSettings.getSmsNotificationAccountId(any()) } returns "other-account"

        cleaner.clear(accountId)

        verify(exactly = 0) { smsNotificationSettings.clearSmsNotificationConfig(any()) }
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationAccountId(any(), any()) }
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationAddress(any(), any()) }
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationMemo(any(), any()) }
        verify(exactly = 0) { smsNotificationSettings.setSmsNotificationEnabled(any(), any()) }
    }

    @Test
    fun clear_account_removesOnlyItsManualAssetOrder() {
        every { pinDbStorage.getAllLevels() } returns emptyList()

        cleaner.clear("acc-1")

        verify(exactly = 1) { smsNotificationSettings.removeManualAssetOrder("acc-1") }
        verify(exactly = 0) { smsNotificationSettings.removeManualAssetOrder(neq("acc-1")) }
    }

    @Test
    fun clear_account_clearsPendingTangemImportSynchronously() {
        every { pinDbStorage.getAllLevels() } returns emptyList()

        cleaner.clear("acc-1")

        verify(exactly = 1) { clearPendingTangemImportUseCase.clearSync("acc-1") }
    }
}

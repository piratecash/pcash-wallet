package cash.p.terminal.tangem.domain.usecase

import cash.p.terminal.tangem.domain.sdk.TangemSdkManager
import com.tangem.TangemSdk
import com.tangem.common.CompletionResult
import com.tangem.common.UserCodeType
import com.tangem.common.card.Card
import com.tangem.common.core.CompletionCallback
import com.tangem.common.services.InMemoryStorage
import com.tangem.common.services.secure.ClearableSecureStorage
import com.tangem.common.services.secure.SecureStorage
import com.tangem.operations.backup.BackupService
import com.tangem.operations.backup.PrimaryCard
import com.tangem.sdk.storage.create
import io.horizontalsystems.core.CoreApp
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TangemBackupSessionTest {

    private lateinit var storage: ClearableSecureStorage
    private lateinit var sdkManager: TangemSdkManager
    private lateinit var session: TangemBackupSession

    @Before
    fun setUp() {
        mockkObject(CoreApp.Companion)
        every { CoreApp.instance } returns mockk<CoreApp>(relaxed = true)
        mockkConstructor(BackupService::class)

        storage = spyk(InMemoryStorage())
        sdkManager = mockk(relaxed = true) {
            every { tangemSdk } returns mockk<TangemSdk>(relaxed = true)
        }
        val storageProvider = object : ITangemImportBackupStorageProvider {
            override fun getStorage(): SecureStorage = storage
        }
        session = TangemBackupSession(sdkManager, storageProvider)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun backupStorageProvider_createsDedicatedStorageIsolatedFromDefaultSdkStorage() {
        val dedicatedStorage = InMemoryStorage()
        mockkStatic("com.tangem.sdk.storage.AndroidSecureStorageKt")
        every { SecureStorage.create(CoreApp.instance, "tangemImportBackupStorage") } returns dedicatedStorage

        val result = AndroidTangemImportBackupStorageProvider().getStorage()

        assertEquals(dedicatedStorage, result)
        verify(exactly = 1) { SecureStorage.create(CoreApp.instance, "tangemImportBackupStorage") }
    }

    @Test
    fun session_doesNotHoldStrongReferenceToTangemSdkOrBackupService() {
        val inspectedClasses = listOf(TangemBackupSession::class.java) +
            TangemBackupSession::class.java.declaredClasses.toList()
        val fieldTypes = inspectedClasses.flatMap { it.declaredFields.map { field -> field.type } }

        assertTrue(TangemBackupSession::class.java.declaredClasses.any { it.simpleName == "SessionEntry" })
        assertFalse(fieldTypes.any { TangemSdk::class.java.isAssignableFrom(it) })
        assertFalse(fieldTypes.any { BackupService::class.java.isAssignableFrom(it) })
    }

    @Test
    fun setAccessCode_rejectsEmptyShortWhitespaceAndDefaultCode() {
        val invalidCodes = listOf(
            "",
            "123",
            " 1234",
            "1234 ",
            UserCodeType.AccessCode.defaultValue,
        )

        invalidCodes.forEach { code ->
            val result = session.setAccessCode("acc-1", code)
            assertTrue("Expected failure for '$code'", result is CompletionResult.Failure)
        }

        verify(exactly = 0) { anyConstructed<BackupService>().setAccessCode(any()) }
    }

    @Test
    fun setAccessCode_validCode_delegatesToBackupService() {
        every { anyConstructed<BackupService>().setAccessCode("123456") } returns CompletionResult.Success(Unit)

        val result = session.setAccessCode("acc-1", "123456")

        assertTrue(result is CompletionResult.Success)
        verify(exactly = 1) { anyConstructed<BackupService>().setAccessCode("123456") }
    }

    @Test
    fun proceedBackup_capturesNextStateFromCompletingServiceInstanceInsideCallback() = runTest {
        val card = mockk<Card>(relaxed = true)
        var serviceCount = 0
        var inCompletionCallback = false
        var callbackFinished = false
        every { sdkManager.tangemSdk } answers {
            serviceCount += 1
            mockk(relaxed = true)
        }
        every { anyConstructed<BackupService>().currentState } answers {
            when {
                serviceCount == 1 && inCompletionCallback -> BackupService.State.Finished
                serviceCount == 1 && !callbackFinished -> BackupService.State.FinalizingBackupCard(1)
                else -> BackupService.State.Preparing
            }
        }
        every { anyConstructed<BackupService>().proceedBackup(any(), any()) } answers {
            inCompletionCallback = true
            try {
                secondArg<CompletionCallback<Card>>()(CompletionResult.Success(card))
            } finally {
                inCompletionCallback = false
                callbackFinished = true
            }
        }

        val result = session.proceedBackup("acc-1")

        val proceedResult = (result as CompletionResult.Success).data
        assertEquals(card, proceedResult.card)
        assertEquals(BackupService.State.Finished, proceedResult.nextState)
        assertTrue(proceedResult.isFinished)
        verify(exactly = 1) { sdkManager.tangemSdk }
        assertEquals(BackupService.State.Preparing, session.currentState("acc-1"))
    }

    @Test
    fun addBackup_nullPrimaryCard_reusesRetainedPrimaryWithoutOverwriting() = runTest {
        val card = mockk<Card>(relaxed = true)
        every { anyConstructed<BackupService>().addBackupCard(any()) } answers {
            firstArg<CompletionCallback<Card>>()(CompletionResult.Success(card))
        }

        val result = session.addBackup("acc-1", primaryCard = null)

        assertEquals(card, (result as CompletionResult.Success).data)
        verify(exactly = 0) { anyConstructed<BackupService>().setPrimaryCard(any()) }
    }

    @Test
    fun addBackup_nonNullPrimaryCard_setsPrimaryCard() = runTest {
        val card = mockk<Card>(relaxed = true)
        val primaryCard = mockk<PrimaryCard>(relaxed = true)
        every { anyConstructed<BackupService>().addBackupCard(any()) } answers {
            firstArg<CompletionCallback<Card>>()(CompletionResult.Success(card))
        }

        session.addBackup("acc-1", primaryCard = primaryCard)

        verify(exactly = 1) { anyConstructed<BackupService>().setPrimaryCard(primaryCard) }
    }

    @Test
    fun discardSavedBackup_deletesScopedKeyWithoutAccessingTangemSdk() {
        storage.store("data-a".toByteArray(), "tangem_import_acc-a:BackupData")
        storage.store("data-b".toByteArray(), "tangem_import_acc-b:BackupData")

        session.discardSavedBackup("acc-a")

        assertEquals(null, storage.get("tangem_import_acc-a:BackupData"))
        assertEquals("data-b", storage.get("tangem_import_acc-b:BackupData")?.decodeToString())
        verify(exactly = 0) { sdkManager.tangemSdk }
    }

    @Test
    fun accessCodeStepEntered_tracksPerAccountAndClearsOnDiscard() {
        assertFalse(session.isAccessCodeStepEntered("acc-a"))

        session.markAccessCodeStepEntered("acc-a", true)
        assertTrue(session.isAccessCodeStepEntered("acc-a"))
        assertFalse(session.isAccessCodeStepEntered("acc-b"))

        session.discardSavedBackup("acc-a")
        assertFalse(session.isAccessCodeStepEntered("acc-a"))
    }

    @Test
    fun clearAllScopedBackups_returnsStorageResultWithoutAccessingTangemSdk() {
        session.markAccessCodeStepEntered("acc-a", true)
        every { storage.clearAll() } returns false
        assertFalse(session.clearAllScopedBackups())
        assertTrue(session.isAccessCodeStepEntered("acc-a"))

        every { storage.clearAll() } returns true
        assertTrue(session.clearAllScopedBackups())
        assertFalse(session.isAccessCodeStepEntered("acc-a"))
        verify(exactly = 0) { sdkManager.tangemSdk }
    }

    @Test
    fun clearAllScopedBackups_nonClearableStorage_returnsFalseFailClosed() {
        val plainStorage = object : SecureStorage {
            override fun get(account: String): ByteArray? = null
            override fun getAsString(key: String): String? = null
            override fun store(key: String, value: String) = Unit
            override fun store(data: ByteArray, account: String, overwrite: Boolean) = Unit
            override fun delete(account: String) = Unit
            override fun storeKey(key: ByteArray, account: String) = Unit
            override fun readKey(account: String): ByteArray? = null
        }
        val plainSession = TangemBackupSession(
            tangemSdkManager = sdkManager,
            storageProvider = object : ITangemImportBackupStorageProvider {
                override fun getStorage(): SecureStorage = plainStorage
            },
        )
        plainSession.markAccessCodeStepEntered("acc-a", true)

        assertFalse(plainSession.clearAllScopedBackups())
        assertTrue(plainSession.isAccessCodeStepEntered("acc-a"))
    }

    @Test
    fun hasIncompletedBackup_corruptedStorageData_clearsCorruptedEntryWithoutThrowing() {
        storage.store("{corrupted-json".toByteArray(), "tangem_import_acc-corrupt:BackupData")
        every { anyConstructed<BackupService>().hasIncompletedBackup } returns false

        val result = session.hasIncompletedBackup("acc-corrupt")

        assertFalse(result)
        assertEquals(null, storage.get("tangem_import_acc-corrupt:BackupData"))
    }
}

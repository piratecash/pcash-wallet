package cash.p.terminal.tangem.domain.usecase

import cash.p.terminal.wallet.AccountDeletionBlockedException
import io.horizontalsystems.core.DispatcherProvider
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ClearPendingTangemImportUseCaseTest {

    private val backupSession = mockk<ITangemBackupSession>(relaxed = true)
    private val pendingStore = mockk<IPendingTangemImportStore>(relaxed = true)

    @Test
    fun clear_discardsBackupBeforeClearingPendingStore() = runTest {
        val useCase = createUseCase(this)

        useCase.clear("acc-1")

        coVerifyOrder {
            backupSession.discardSavedBackup("acc-1")
            pendingStore.clear("acc-1")
        }
    }

    @Test
    fun clearSync_discardsBackupBeforeClearingPendingStore() {
        val useCase = ClearPendingTangemImportUseCase(
            backupSession = backupSession,
            pendingStore = pendingStore,
            dispatcherProvider = LocalTestDispatcherProvider(),
        )

        useCase.clearSync("acc-2")

        verifyOrder {
            backupSession.discardSavedBackup("acc-2")
            pendingStore.clearSync("acc-2")
        }
    }

    @Test
    fun clearAllOrThrow_bothStoresSucceed_clearsBackupThenPendingStore() = runTest {
        every { backupSession.clearAllScopedBackups() } returns true
        coEvery { pendingStore.clearAll() } returns true
        val useCase = createUseCase(this)

        useCase.clearAllOrThrow()

        coVerifyOrder {
            backupSession.clearAllScopedBackups()
            pendingStore.clearAll()
        }
    }

    @Test
    fun clearAllOrThrow_backupClearFails_throwsAndSkipsPendingStoreClear() = runTest {
        every { backupSession.clearAllScopedBackups() } returns false
        val useCase = createUseCase(this)

        try {
            useCase.clearAllOrThrow()
            throw AssertionError("Expected AccountDeletionBlockedException")
        } catch (_: AccountDeletionBlockedException) {
            verify(exactly = 1) { backupSession.clearAllScopedBackups() }
            coVerify(exactly = 0) { pendingStore.clearAll() }
        }
    }

    @Test
    fun clearAllOrThrow_pendingStoreClearFails_throwsAccountDeletionBlockedException() = runTest {
        every { backupSession.clearAllScopedBackups() } returns true
        coEvery { pendingStore.clearAll() } returns false
        val useCase = createUseCase(this)

        var thrown: Throwable? = null
        try {
            useCase.clearAllOrThrow()
        } catch (error: Throwable) {
            thrown = error
        }

        assertThrows(AccountDeletionBlockedException::class.java) {
            throw requireNotNull(thrown)
        }
        coVerifyOrder {
            backupSession.clearAllScopedBackups()
            pendingStore.clearAll()
        }
    }

    private fun createUseCase(scope: TestScope): ClearPendingTangemImportUseCase {
        val dispatcher = StandardTestDispatcher(scope.testScheduler)
        return ClearPendingTangemImportUseCase(
            backupSession = backupSession,
            pendingStore = pendingStore,
            dispatcherProvider = LocalTestDispatcherProvider(dispatcher, scope),
        )
    }

    private class LocalTestDispatcherProvider(
        dispatcher: CoroutineDispatcher = StandardTestDispatcher(),
        scope: CoroutineScope = TestScope(dispatcher),
    ) : DispatcherProvider {
        override val io: CoroutineDispatcher = dispatcher
        override val default: CoroutineDispatcher = dispatcher
        override val main: CoroutineDispatcher = dispatcher
        override val applicationScope: CoroutineScope = scope
    }
}

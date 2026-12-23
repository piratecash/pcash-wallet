package cash.p.terminal.core.managers

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.tangem.domain.usecase.IClearPendingTangemImportUseCase
import cash.p.terminal.tangem.domain.usecase.IPendingTangemImportStore
import cash.p.terminal.tangem.domain.usecase.PendingTangemImport
import cash.p.terminal.tangem.domain.usecase.TangemImportStage
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAccountsStorage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.reactivex.BackpressureStrategy
import io.reactivex.subjects.PublishSubject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class TangemImportAccountDeletionCleanerTest {

    private val deletedSubject = PublishSubject.create<Unit>()
    private val accountManager = mockk<IAccountManager>(relaxed = true) {
        every { accountsDeletedFlowable } returns deletedSubject.toFlowable(BackpressureStrategy.BUFFER)
    }
    private val accountsStorage = mockk<IAccountsStorage>(relaxed = true)
    private val pendingStore = mockk<IPendingTangemImportStore>(relaxed = true)
    private val clearPendingUseCase = mockk<IClearPendingTangemImportUseCase>(relaxed = true)

    @Test
    fun start_deletedPendingAccount_clearsOnlyDeletedAndPreservesHiddenLiveAccount() = runTest {
        coEvery { pendingStore.getAllPending() } returns listOf(
            pending("deleted-id"),
            pending("hidden-live-id"),
        )
        every { accountsStorage.allStoredAccountIds } returns listOf("hidden-live-id", "other-live")

        cleaner().start()
        runCurrent()
        deletedSubject.onNext(Unit)
        runCurrent()

        coVerify(exactly = 1) { clearPendingUseCase.clear("deleted-id") }
        coVerify(exactly = 0) { clearPendingUseCase.clear("hidden-live-id") }
    }

    @Test
    fun start_calledTwice_registersSingleCollector() = runTest {
        val cleaner = cleaner()
        coEvery { pendingStore.getAllPending() } returns listOf(pending("deleted-id"))
        every { accountsStorage.allStoredAccountIds } returns emptyList()

        cleaner.start()
        cleaner.start()
        runCurrent()
        deletedSubject.onNext(Unit)
        runCurrent()

        coVerify(exactly = 1) { clearPendingUseCase.clear("deleted-id") }
    }

    @Test
    fun start_clearThrowsNonFatal_continuesClearingRemainingDeletedAccounts() = runTest {
        coEvery { pendingStore.getAllPending() } returns listOf(
            pending("deleted-1"),
            pending("deleted-2"),
        )
        every { accountsStorage.allStoredAccountIds } returns emptyList()
        coEvery { clearPendingUseCase.clear("deleted-1") } throws IOException("disk error")

        cleaner().start()
        runCurrent()
        deletedSubject.onNext(Unit)
        runCurrent()

        coVerify(exactly = 1) { clearPendingUseCase.clear("deleted-1") }
        coVerify(exactly = 1) { clearPendingUseCase.clear("deleted-2") }
    }

    private fun TestScope.cleaner(): TangemImportAccountDeletionCleaner =
        TangemImportAccountDeletionCleaner(
            accountManager = accountManager,
            accountsStorage = accountsStorage,
            pendingStore = pendingStore,
            clearPendingTangemImportUseCase = clearPendingUseCase,
            dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler), backgroundScope),
        )

    private fun pending(accountId: String) = PendingTangemImport(
        sourceAccountId = accountId,
        primaryCardId = "CARD-1",
        primaryWalletPublicKeys = setOf("pub"),
        backupCardIds = emptyList(),
        linkedBackupCount = 0,
        stage = TangemImportStage.AWAITING_BACKUP,
    )
}

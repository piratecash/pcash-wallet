package cash.p.terminal.core.notifications.polling

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import cash.p.terminal.core.ILocalStorage
import cash.p.terminal.core.notifications.TransactionMonitor
import cash.p.terminal.core.notifications.TransactionNotificationManager
import cash.p.terminal.modules.premium.settings.PollingInterval
import io.horizontalsystems.core.BackgroundManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

class TransactionPollingWorkerDoWorkTest {

    private val context = mockk<Context>(relaxed = true)
    private val workManager = mockk<WorkManager>(relaxed = true)
    private val transactionMonitor = mockk<TransactionMonitor>(relaxed = true)
    private val notificationManager = mockk<TransactionNotificationManager>()
    private val localStorage = mockk<ILocalStorage>(relaxed = true)
    private val backgroundManager = mockk<BackgroundManager>()
    private val walletPreparer = mockk<BackgroundWalletPreparer>()

    @Before
    fun setUp() {
        every { backgroundManager.inForeground } returns false
        every { localStorage.pushNotificationsEnabled } returns true
        every { localStorage.pushPollingInterval } returns PollingInterval.MIN_5
        every { notificationManager.hasNotificationPermission() } returns true
        every { notificationManager.isTransactionChannelEnabled() } returns true
        mockkObject(WorkManager.Companion)
        every { WorkManager.getInstance(any()) } returns workManager
        startKoin {
            modules(
                module {
                    single { transactionMonitor }
                    single { notificationManager }
                    single { localStorage }
                    single { backgroundManager }
                    single { walletPreparer }
                }
            )
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        unmockkObject(WorkManager.Companion)
    }

    @Test
    fun doWork_walletReady_pollsAndSchedulesNext() = runTest {
        coEvery { walletPreparer.prepare() } returns BackgroundWalletState.READY

        doWork()

        assertCycle(polls = 1, nextRuns = 1)
    }

    @Test
    fun doWork_walletNotReady_skipsPollAndSchedulesNext() = runTest {
        coEvery { walletPreparer.prepare() } returns BackgroundWalletState.NOT_READY

        doWork()

        assertCycle(polls = 0, nextRuns = 1)
    }

    @Test
    fun doWork_preparationThrows_schedulesNext() = runTest {
        coEvery { walletPreparer.prepare() } throws IllegalStateException("storage")

        doWork()

        assertCycle(polls = 0, nextRuns = 1)
    }

    @Test
    fun doWork_nothingToMonitor_endsChain() = runTest {
        coEvery { walletPreparer.prepare() } returns BackgroundWalletState.NOTHING_TO_MONITOR

        doWork()

        assertCycle(polls = 0, nextRuns = 0)
    }

    @Test
    fun doWork_notificationsDisabled_doesNotTouchWallet() = runTest {
        every { localStorage.pushNotificationsEnabled } returns false

        doWork()

        coVerify(exactly = 0) { walletPreparer.prepare() }
        assertCycle(polls = 0, nextRuns = 0)
    }

    private suspend fun doWork() {
        TransactionPollingWorker(context, mockk(relaxed = true)).doWork()
    }

    private fun assertCycle(polls: Int, nextRuns: Int) {
        coVerify(exactly = polls) { transactionMonitor.pollOnce() }
        verify(exactly = nextRuns) {
            workManager.enqueueUniqueWork(any<String>(), ExistingWorkPolicy.APPEND, any<OneTimeWorkRequest>())
        }
    }
}

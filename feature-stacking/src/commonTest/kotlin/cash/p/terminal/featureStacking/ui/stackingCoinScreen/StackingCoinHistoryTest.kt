package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.featureStacking.ui.StakingChartDisplayMode
import cash.p.terminal.network.pirate.domain.enity.InvestmentData
import cash.p.terminal.network.pirate.domain.enity.StakePage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import java.math.BigDecimal
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StackingCoinHistoryTest : StackingCoinViewModelTestBase() {

    @Test
    fun loadData_historyStillLoading_contentShownWithHistoryLoader() = runTest(dispatcher) {
        val pendingCompact = CompletableDeferred<InvestmentData>()
        coEvery { repository.getInvestmentData(any(), any(), any()) } coAnswers { pendingCompact.await() }
        coEvery { repository.getStakeData(any(), any(), any(), any()) } coAnswers { awaitCancellation() }
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.loading)

        pendingCompact.complete(compact(balance = "200"))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.loading)
        assertEquals(StakingScreenKind.CONTENT, state.screen)
        assertEquals("200 PIRATE", state.balance?.coins)
        assertEquals("$400", state.balance?.fiat)
        assertTrue(state.history.loading)
    }

    @Test
    fun loadData_zeroBalanceAndHistoryStillLoading_keepsLoader() = runTest(dispatcher) {
        zeroBalance()
        val pendingHistory = CompletableDeferred<StakePage>()
        coEvery { repository.getStakeData(any(), any(), any(), any()) } coAnswers { pendingHistory.await() }
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.loading)

        pendingHistory.complete(StakePage(emptyList(), 0))
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.loading)
        assertEquals(StakingScreenKind.NO_COINS, viewModel.uiState.value.screen)
    }

    @Test
    fun selectChartUnit_longHistoryLoaded_doesNotFormatRowsAgain() = runTest(dispatcher) {
        coEvery { repository.getStakeData(any(), any(), any(), any()) } returns page(50L downTo 1L)
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        val rows = viewModel.uiState.value.history.rows

        viewModel.selectChartUnit(StakingChartDisplayMode.FIAT)

        val shown = viewModel.uiState.value.history.rows
        assertEquals(50, shown.size)
        assertTrue(rows.indices.all { rows[it] === shown[it] })
    }

    @Test
    fun walletHidden_historyLoaded_masksAlreadyFormattedRows() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        assertEquals("1.5", viewModel.uiState.value.history.rows.single().amount)

        walletHidden.value = true
        advanceUntilIdle()

        assertEquals("*****", viewModel.uiState.value.history.rows.single().amount)
    }

    @Test
    fun loadMoreHistory_rowsShiftedByNewAccrual_keepsAdvancingToTheLastPage() = runTest(dispatcher) {
        // One accrual arrived after the first page: each later page starts with a row already known.
        val pages = mapOf(1 to (99L downTo 50L), 2 to (50L downTo 1L), 3 to (0L downTo 0L))
        coEvery { repository.getStakeData(any(), any(), any(), any()) } answers {
            StakePage(pages.getValue(thirdArg<Int>()).map(::income), 101)
        }
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()

        repeat(2) {
            viewModel.loadMoreHistory()
            advanceUntilIdle()
        }

        assertEquals((99L downTo 0L).toList(), viewModel.uiState.value.history.rows.map { it.id })
    }

    @Test
    fun retryChart_historyFailed_dayWindowRecovers() = runTest(dispatcher) {
        coEvery { repository.getStakeData(any(), any(), any(), any()) } throws IllegalStateException("down")
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        assertEquals(ChartStatus.ERROR, viewModel.uiState.value.chart?.current?.status)

        coEvery { repository.getStakeData(any(), any(), any(), any()) } returns StakePage(listOf(income(1)), 1)
        viewModel.retryChart()
        advanceUntilIdle()

        assertEquals(ChartStatus.READY, viewModel.uiState.value.chart?.current?.status)
        assertEquals(1, viewModel.uiState.value.history.rows.size)
    }

    @Test
    fun retryChart_allRequestsFailAgain_keepsWorkingWindows() = runTest(dispatcher) {
        coEvery { repository.getStakeData(any(), any(), any(), any()) } throws IllegalStateException("down")
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        coEvery { repository.getInvestmentChart(any(), any(), any()) } throws IllegalStateException("down")
        coEvery { repository.getCoinPriceChart(any(), any()) } throws IllegalStateException("down")

        viewModel.retryChart()
        advanceUntilIdle()

        val windows = viewModel.uiState.value.chart?.windows.orEmpty()
        assertEquals(ChartStatus.ERROR, windows[StakingChartWindow.DAY]?.status)
        assertEquals(ChartStatus.READY, windows[StakingChartWindow.WEEK]?.status)
    }

    @Test
    fun refresh_whileHistoryRetryPending_olderResponseNeverReplacesNewerRows() = runTest(dispatcher) {
        coEvery { repository.getStakeData(any(), any(), any(), any()) } throws IllegalStateException("down")
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        val older = CompletableDeferred<StakePage>()
        // Not cooperative: an answer already on its way still arrives after the cancellation.
        coEvery { repository.getStakeData(any(), any(), any(), any()) } coAnswers {
            withContext(NonCancellable) { older.await() }
        }
        viewModel.loadMoreHistory()
        advanceUntilIdle()

        val newer = StakePage(listOf(income(2), income(1)), 2)
        coEvery { repository.getStakeData(any(), any(), any(), any()) } returns newer
        viewModel.refresh()
        advanceUntilIdle()
        older.complete(StakePage(listOf(income(1).copy(amount = BigDecimal("9"))), 1))
        advanceUntilIdle()

        assertEquals(listOf("1.5", "1.5"), viewModel.uiState.value.history.rows.map { it.amount })
    }

    @Test
    fun refresh_olderRequestFailsAfterCancellation_errorIsNotShown() = runTest(dispatcher) {
        val older = CompletableDeferred<StakePage>()
        coEvery { repository.getStakeData(any(), any(), any(), any()) } coAnswers {
            withContext(NonCancellable) { older.await() }
        }
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        coEvery { repository.getStakeData(any(), any(), any(), any()) } coAnswers { awaitCancellation() }
        viewModel.refresh()
        advanceTimeBy(1)

        older.completeExceptionally(IllegalStateException("down"))
        advanceTimeBy(1)

        assertFalse(viewModel.uiState.value.history.error)
        viewModel.cancelLoad()
    }

    @Test
    fun loadMoreHistory_networkWentOffline_addressNeverReachesServer() = runTest(dispatcher) {
        coEvery { repository.getStakeData(any(), any(), any(), any()) } returns
            StakePage((99L downTo 50L).map(::income), 100)
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        every { networkGate.isBscPaused(any()) } returns true

        viewModel.loadMoreHistory()
        advanceUntilIdle()

        coVerify(exactly = 0) { repository.getStakeData(any(), any(), 2, any()) }
        assertEquals(50, viewModel.uiState.value.history.rows.size)
    }

    @Test
    fun loadMoreHistory_cancelledByReload_canBeAskedAgain() = runTest(dispatcher) {
        val first = StakePage((99L downTo 50L).map(::income), 100)
        coEvery { repository.getStakeData(any(), any(), 1, any()) } returns first
        coEvery { repository.getStakeData(any(), any(), 2, any()) } coAnswers { awaitCancellation() }
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        viewModel.loadMoreHistory()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.history.loadingMore)

        viewModel.refresh()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.history.loadingMore)
        coEvery { repository.getStakeData(any(), any(), 2, any()) } returns
            StakePage((49L downTo 0L).map(::income), 100)
        viewModel.loadMoreHistory()
        advanceUntilIdle()

        assertEquals(100, viewModel.uiState.value.history.rows.size)
    }

    @Test
    fun loadMoreHistory_reloadStartsListOver_laterPageIsNotAppendedWithGap() = runTest(dispatcher) {
        coEvery { repository.getStakeData(any(), any(), 1, any()) } returns page(99L downTo 50L)
        coEvery { repository.getStakeData(any(), any(), 2, any()) } returns page(49L downTo 0L)
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        viewModel.loadMoreHistory()
        advanceUntilIdle()
        val reloaded = CompletableDeferred<StakePage>()
        val third = CompletableDeferred<StakePage>()
        coEvery { repository.getStakeData(any(), any(), 1, any()) } coAnswers { reloaded.await() }
        coEvery { repository.getStakeData(any(), any(), 3, any()) } coAnswers { third.await() }

        viewModel.refresh()
        viewModel.loadMoreHistory()
        advanceUntilIdle()
        reloaded.complete(page(500L downTo 451L))
        advanceUntilIdle()
        third.complete(page(400L downTo 351L))
        advanceUntilIdle()

        assertEquals((500L downTo 451L).toList(), viewModel.uiState.value.history.rows.map { it.id })
    }

    @Test
    fun refresh_completesHistoryAfterFailedPage_leavesNoError() = runTest(dispatcher) {
        coEvery { repository.getStakeData(any(), any(), 1, any()) } returns StakePage(listOf(income(2)), 2)
        coEvery { repository.getStakeData(any(), any(), 2, any()) } throws IllegalStateException("down")
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        viewModel.loadMoreHistory()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.history.error)

        coEvery { repository.getStakeData(any(), any(), 1, any()) } returns StakePage(listOf(income(2), income(1)), 2)
        viewModel.refresh()
        advanceUntilIdle()

        val history = viewModel.uiState.value.history
        assertFalse(history.error)
        assertFalse(history.canLoadMore)
    }
}

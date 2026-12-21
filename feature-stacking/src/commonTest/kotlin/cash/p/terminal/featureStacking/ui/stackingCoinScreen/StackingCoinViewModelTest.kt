package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.network.pirate.domain.enity.InvestmentData
import cash.p.terminal.network.pirate.domain.enity.StakePage
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IReceiveAdapter
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.BalanceData
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.math.BigDecimal
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StackingCoinViewModelTest : StackingCoinViewModelTestBase() {

    @Test
    fun refresh_walletKnown_alsoRefreshesWalletBalance() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()

        viewModel.refresh()
        advanceUntilIdle()

        verify(exactly = 1) { adapterManager.refreshByWallet(wallet, any()) }
    }

    @Test
    fun cancelLoad_afterRefreshReplacedTheLoad_stopsFollowingTheAdapter() = runTest(dispatcher) {
        val updates = MutableSharedFlow<Unit>()
        every { balanceAdapter.balanceUpdatedFlow } returns updates
        val viewModel = createViewModel()
        viewModel.loadData()
        viewModel.refresh()
        advanceUntilIdle()
        assertEquals(1, updates.subscriptionCount.value)

        viewModel.cancelLoad()
        advanceUntilIdle()

        assertEquals(0, updates.subscriptionCount.value)
    }

    @Test
    fun baseCurrencyChanged_whileShown_reloadsFiatInNewCurrency() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        coEvery { priceProvider.price(any(), any()) } returns BigDecimal("3")
        every { currencyManager.baseCurrency } returns Currency("EUR", "E", 2)

        currencyUpdates.emit(Unit)
        advanceUntilIdle()

        assertEquals("E600", viewModel.uiState.value.balance?.fiat)
    }

    @Test
    fun baseCurrencyChanged_duringPriceRequest_lateOldPriceIsDropped() = runTest(dispatcher) {
        val oldPrice = CompletableDeferred<BigDecimal>()
        coEvery { priceProvider.price(any(), "USD") } coAnswers { oldPrice.await() }
        coEvery { priceProvider.price(any(), "EUR") } returns BigDecimal("3")
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        every { currencyManager.baseCurrency } returns Currency("EUR", "E", 2)
        currencyUpdates.emit(Unit)
        advanceUntilIdle()

        oldPrice.complete(BigDecimal("2"))
        advanceUntilIdle()

        assertEquals("E600", viewModel.uiState.value.balance?.fiat)
    }

    @Test
    fun loadData_otherWalletAndRequestsFail_dropsDataOfFormerWallet() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        every { receiveAdapter.receiveAddress } returns "0xOther"
        coEvery { repository.getInvestmentData(any(), any(), any()) } throws IllegalStateException("down")
        coEvery { repository.getStakeData(any(), any(), any(), any()) } throws IllegalStateException("down")

        viewModel.loadData()
        advanceUntilIdle()

        assertEquals(StakingScreenKind.DATA_UNAVAILABLE, viewModel.uiState.value.screen)
        assertTrue(viewModel.uiState.value.history.rows.isEmpty())
    }

    @Test
    fun loadData_zeroBalanceAndEmptyLoadedHistory_noCoins() = runTest(dispatcher) {
        zeroBalance()
        coEvery { repository.getStakeData(any(), any(), any(), any()) } returns StakePage(emptyList(), 0)

        val state = loaded()

        assertEquals(StakingScreenKind.NO_COINS, state.screen)
    }

    @Test
    fun loadData_zeroBalanceWithHistory_showsContent() = runTest(dispatcher) {
        zeroBalance()

        assertEquals(StakingScreenKind.CONTENT, loaded().screen)
    }

    @Test
    fun loadData_zeroBalanceAndHistoryFailed_isNotNoCoins() = runTest(dispatcher) {
        zeroBalance()
        coEvery { repository.getStakeData(any(), any(), any(), any()) } throws IllegalStateException("down")

        val state = loaded()

        assertEquals(StakingScreenKind.CONTENT, state.screen)
        assertTrue(state.history.error)
    }

    @Test
    fun retry_compactFailedFirst_showsUnavailableThenContent() = runTest(dispatcher) {
        coEvery { repository.getInvestmentData(any(), any(), any()) } throws IllegalStateException("down")
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        assertEquals(StakingScreenKind.DATA_UNAVAILABLE, viewModel.uiState.value.screen)

        coEvery { repository.getInvestmentData(any(), any(), any()) } returns compact(balance = "200")
        viewModel.retry()
        advanceUntilIdle()

        assertEquals(StakingScreenKind.CONTENT, viewModel.uiState.value.screen)
    }

    @Test
    fun loadData_compactFailedWithEmptyWalletAndHistory_isUnavailableNotEmpty() = runTest(dispatcher) {
        zeroBalance()
        coEvery { repository.getInvestmentData(any(), any(), any()) } throws IllegalStateException("down")
        coEvery { repository.getStakeData(any(), any(), any(), any()) } returns StakePage(emptyList(), 0)

        assertEquals(StakingScreenKind.DATA_UNAVAILABLE, loaded().screen)
    }

    @Test
    fun loadData_networkOffline_addressNeverReachesServer() = runTest(dispatcher) {
        every { networkGate.isBscPaused(any()) } returns true
        val viewModel = createViewModel()

        viewModel.loadData()
        advanceUntilIdle()

        assertEquals(StakingScreenKind.DATA_UNAVAILABLE, viewModel.uiState.value.screen)
        coVerify(exactly = 0) {
            repository.getInvestmentData(any(), any(), any())
            repository.getStakeData(any(), any(), any(), any())
            repository.getInvestmentChart(any(), any(), any())
        }
    }

    @Test
    fun loadData_justBoughtAndAddressUnseenByServer_waitsForFirstAccrual() = runTest(dispatcher) {
        every { balanceAdapter.balanceState } returns AdapterState.Syncing()
        coEvery { repository.getInvestmentData(any(), any(), any()) } returns null
        coEvery { repository.getStakeData(any(), any(), any(), any()) } returns StakePage(emptyList(), null)

        val state = loaded()

        assertEquals(StakingScreenKind.CONTENT, state.screen)
        assertEquals("200 PIRATE", state.balance?.coins)
        assertEquals(StakingNoticeUi.WaitingFirstAccrual, state.notice)
    }

    @Test
    fun loadData_wdashWithoutCoins_stillShowsPoolWithoutShare() = runTest(dispatcher) {
        zeroBalance()
        coEvery { repository.getStakeData(any(), any(), any(), any()) } returns StakePage(emptyList(), 0)

        val state = loaded(StackingType.WDASH)

        assertEquals(StakingScreenKind.NO_COINS, state.screen)
        assertNull((state.pool as StakingPoolUi.Data).share)
    }

    @Test
    fun loadData_refreshFails_keepsEarlierData() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        coEvery { repository.getInvestmentData(any(), any(), any()) } throws IllegalStateException("down")
        coEvery { repository.getStakeData(any(), any(), any(), any()) } throws IllegalStateException("down")

        viewModel.refresh()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(StakingScreenKind.CONTENT, state.screen)
        assertEquals(1, state.history.rows.size)
        assertFalse(state.refreshing)
    }

    @Test
    fun loadData_noReceiveAddressFor15Seconds_showsNoAddress() = runTest(dispatcher) {
        val watched = mockk<Account>(relaxed = true) { every { isWatchAccount } returns true }
        val watchWallet = checkNotNull(WalletFactory(mockk(relaxed = true)).create(token, watched, null))
        every { walletManager.activeWallets } returns listOf(watchWallet)
        coEvery { adapterManager.awaitAdapterForWallet<IReceiveAdapter>(any(), any()) } coAnswers {
            delay(secondArg<Long>())
            null
        }
        val viewModel = createViewModel()
        viewModel.loadData()

        advanceTimeBy(14_000)
        assertTrue(viewModel.uiState.value.loading)
        advanceTimeBy(2_000)

        val state = viewModel.uiState.value
        assertTrue(state.isWatchAccount)
        assertFalse(state.loading)
        assertEquals(StakingScreenKind.NO_ADDRESS, state.screen)
    }

    @Test
    fun loadData_hardwareAccountWithoutBscKey_savesNoWalletAndShowsNoAddress() = runTest(dispatcher) {
        val hardware = mockk<Account>(relaxed = true) { every { isHardwareWalletAccount } returns true }
        every { walletManager.activeWallets } returns emptyList()
        every { accountManager.activeAccount } returns hardware
        every { marketKit.token(any()) } returns token
        coEvery { hardwareKey(any<Account>(), any<Token>()) } returns null

        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()

        verify(exactly = 0) { walletManager.save(any()) }
        assertEquals(StakingScreenKind.NO_ADDRESS, viewModel.uiState.value.screen)
    }

    @Test
    fun loadData_reloadWhileFirstLoadPending_oldResponseNeverShown() = runTest(dispatcher) {
        val pendingOld = CompletableDeferred<InvestmentData>()
        coEvery { repository.getInvestmentData(any(), any(), any()) } coAnswers { pendingOld.await() } andThenAnswer {
            compact(balance = "300")
        }
        every { balanceAdapter.balanceState } returns AdapterState.Connecting
        every { balanceAdapter.balanceData } returns BalanceData(available = BigDecimal.ZERO)
        val viewModel = createViewModel()

        val first = viewModel.loadData()
        advanceUntilIdle()
        viewModel.loadData()
        advanceUntilIdle()
        pendingOld.complete(compact(balance = "100"))
        advanceUntilIdle()

        assertTrue(first.isCancelled)
        assertEquals("300 PIRATE", viewModel.uiState.value.balance?.coins)
    }

    @Test
    fun loadData_wdashReservesFailed_noCalculator() = runTest(dispatcher) {
        coEvery { repository.getMasternodeReserves() } throws IllegalStateException("down")

        val state = loaded(StackingType.WDASH)

        assertEquals(StakingScreenKind.CONTENT, state.screen)
        assertFalse(state.showCalculator)
        assertEquals(StakingPoolUi.Error, state.pool)
    }

    @Test
    fun loadData_wdashReservesLoaded_calculatorShown() = runTest(dispatcher) {
        assertTrue(loaded(StackingType.WDASH).showCalculator)
    }

    @Test
    fun loadData_pirateCompactLoadedReservesNotRequested_calculatorShown() = runTest(dispatcher) {
        assertTrue(loaded().showCalculator)
    }

    @Test
    fun loadData_walletHiddenWhileGlobalVisible_noRawAmountReachesState() = runTest(dispatcher) {
        walletHidden.value = true
        val raw = compact(balance = "200", mint = "7.77", unpaid = "3.33")
        coEvery { repository.getInvestmentData(any(), any(), any()) } returns raw

        val state = loaded()

        assertTrue(state.balanceHidden)
        assertEquals(HIDDEN_VALUE, state.balance?.coins)
        assertEquals(HIDDEN_VALUE, state.balance?.fiat)
        assertEquals(HIDDEN_VALUE, state.summary?.totalIncome?.coins)
        assertEquals(HIDDEN_VALUE, state.summary?.unpaid?.fiat)
        assertEquals(HIDDEN_VALUE, state.history.rows.single().amount)
        assertEquals(type.exampleAmount.toPlainString(), state.calculatorPrefill)
    }

    @Test
    fun walletHidden_afterLoadCancelledOnPause_stillHidesBalance() = runTest(dispatcher) {
        val viewModel = createViewModel()
        val load = viewModel.loadData()
        advanceUntilIdle()
        assertEquals("200 PIRATE", viewModel.uiState.value.balance?.coins)

        load.cancel()
        walletHidden.value = true
        advanceUntilIdle()

        assertEquals(HIDDEN_VALUE, viewModel.uiState.value.balance?.coins)
    }

    @Test
    fun loadData_globalHidden_hidesBalance() = runTest(dispatcher) {
        globalHidden.value = true
        walletHidden.value = true

        assertEquals(HIDDEN_VALUE, loaded().balance?.coins)
    }

    @Test
    fun loadData_adapterNotSynced_showsServerBalanceWithoutUnpaid() = runTest(dispatcher) {
        every { balanceAdapter.balanceState } returns AdapterState.Syncing()
        every { balanceAdapter.balanceData } returns BalanceData(available = BigDecimal("5"))
        coEvery { repository.getInvestmentData(any(), any(), any()) } returns compact(balance = "100", unpaid = "7")

        assertEquals("100 PIRATE", loaded().balance?.coins)
    }

    @Test
    fun loadData_adapterSynced_showsAdapterTotal() = runTest(dispatcher) {
        every { balanceAdapter.balanceData } returns
            BalanceData(available = BigDecimal("150"), stackingUnpaid = BigDecimal("9"))
        coEvery { repository.getInvestmentData(any(), any(), any()) } returns compact(balance = "100", unpaid = "7")

        assertEquals("150 PIRATE", loaded().balance?.coins)
    }

    @Test
    fun loadData_priceMissing_noFiat() = runTest(dispatcher) {
        coEvery { priceProvider.price(any(), any()) } returns null

        assertNull(loaded().balance?.fiat)
    }

    @Test
    fun refresh_priceUnavailable_keepsEarlierFiat() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        coEvery { priceProvider.price(any(), any()) } returns null

        viewModel.refresh()
        advanceUntilIdle()

        assertEquals("$400", viewModel.uiState.value.balance?.fiat)
    }

    @Test
    fun refresh_priceUnavailableAfterCurrencyChange_dropsFiatOfOldCurrency() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()
        every { currencyManager.baseCurrency } returns Currency("EUR", "€", 2)
        coEvery { priceProvider.price(any(), any()) } returns null

        viewModel.refresh()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.balance?.fiat)
    }

    @Test
    fun loadData_priceZero_noFiat() = runTest(dispatcher) {
        coEvery { priceProvider.price(any(), any()) } returns BigDecimal.ZERO

        assertNull(loaded().balance?.fiat)
    }

    @Test
    fun loadData_belowMinimumBalance_summaryAmountsAreDashes() = runTest(dispatcher) {
        every { balanceAdapter.balanceData } returns BalanceData(available = BigDecimal("40"))
        coEvery { repository.getInvestmentData(any(), any(), any()) } returns compact(balance = "40", mint = "1")

        val summary = loaded().summary

        assertNotNull(summary)
        assertNull(summary?.totalIncome)
        assertNull(summary?.nextPayout)
    }

    @Test
    fun toggleBalanceVisibility_walletKnown_togglesOnlyThatWallet() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.loadData()
        advanceUntilIdle()

        viewModel.toggleBalanceVisibility()

        verify(exactly = 1) { hiddenManager.toggleWalletBalanceHidden(any()) }
        verify(exactly = 0) { hiddenManager.toggleBalanceHidden() }
    }
}

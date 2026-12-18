package cash.p.terminal.core.managers

import cash.p.terminal.core.ITransactionsAdapter
import cash.p.terminal.core.RescannedRecord
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.TransactionRescanAdapter
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryRescanManagerTest {

    private val account = account("account-1")
    private val ethWallet = wallet(account, BlockchainType.Ethereum, TokenType.Native)
    private val tonWallet = wallet(account, BlockchainType.Ton, TokenType.Native)
    private val tonW5Wallet = wallet(account, BlockchainType.Ton, TokenType.TonW5Native)

    private val walletsFlow = MutableStateFlow(listOf(ethWallet, tonWallet, tonW5Wallet))
    private val adaptersFlow = MutableStateFlow<Map<TransactionSource, ITransactionsAdapter>>(emptyMap())
    private val pausedFlow = MutableStateFlow<Set<OfflineKey>>(emptySet())

    private val testScope = TestScope()
    private val manager = HistoryRescanManager(
        walletManager = mockk<IWalletManager> {
            every { activeWalletsFlow } returns walletsFlow
            every { activeWallets } answers { walletsFlow.value }
        },
        transactionAdapterManager = mockk<TransactionAdapterManager> {
            every { adaptersReadyFlow } returns adaptersFlow
        },
        offlineModeManager = mockk<OfflineModeManager> {
            every { effectiveFlow } returns pausedFlow
            every { isNetworkPaused(any<OfflineKey>()) } answers { firstArg<OfflineKey>() in pausedFlow.value }
        },
        dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScope.testScheduler), testScope),
    )

    @After
    fun tearDown() = manager.close()

    @Test
    fun start_kitSucceeds_goesFromRunningToCompleted() = testScope.runTest {
        val adapter = FakeRescanAdapter()
        setAdapters(ethWallet to adapter)

        manager.start(ETH)
        runCurrent()
        assertTrue(state(ETH) is HistoryRescanState.Running)

        adapter.finish()
        runCurrent()
        assertEquals(HistoryRescanState.Completed, state(ETH))
    }

    @Test
    fun start_twoTonVersions_rescansBothBeforeCompleting() = testScope.runTest {
        val v4 = FakeRescanAdapter()
        val w5 = FakeRescanAdapter()
        setAdapters(tonWallet to v4, tonW5Wallet to w5)

        manager.start(TON)
        v4.finish()
        runCurrent()
        assertTrue(state(TON) is HistoryRescanState.Running)

        w5.finish()
        runCurrent()
        assertEquals(HistoryRescanState.Completed, state(TON))
        assertEquals(1 to 1, v4.runs to w5.runs)
    }

    @Test
    fun start_oneTonVersionHasNoAdapter_failsWithoutCallingTheKit() = testScope.runTest {
        val v4 = FakeRescanAdapter()
        setAdapters(tonWallet to v4)

        manager.start(TON)
        runCurrent()

        assertEquals(HistoryRescanState.Failed, state(TON))
        assertEquals(0, v4.runs)
    }

    @Test
    fun start_adapterCannotRescan_fails() = testScope.runTest {
        setAdapters(ethWallet to mockk(relaxed = true))

        manager.start(ETH)
        runCurrent()

        assertEquals(HistoryRescanState.Failed, state(ETH))
    }

    @Test
    fun start_firstTonVersionFails_secondStillRunsToTheEnd() = testScope.runTest {
        val v4 = FakeRescanAdapter()
        val w5 = FakeRescanAdapter()
        setAdapters(tonWallet to v4, tonW5Wallet to w5)

        manager.start(TON)
        // The ethereum-kit throws a Throwable that is not an Exception.
        v4.fail(object : Throwable("node error") {})
        runCurrent()
        assertTrue(state(TON) is HistoryRescanState.Running)
        assertEquals(1, w5.runs)

        w5.finish()
        runCurrent()
        assertEquals(HistoryRescanState.Failed, state(TON))
        assertTrue(w5.completed)
    }

    @Test
    fun start_networkOffline_failsWithoutCallingTheKit() = testScope.runTest {
        val adapter = FakeRescanAdapter()
        setAdapters(ethWallet to adapter)
        pausedFlow.value = setOf(ETH)

        manager.start(ETH)
        runCurrent()

        assertEquals(HistoryRescanState.Failed, state(ETH))
        assertEquals(0, adapter.runs)
    }

    @Test
    fun effectiveFlow_networkGoesOfflineDuringRun_failsAtOnceAndStopsTheKit() = testScope.runTest {
        val eth = FakeRescanAdapter()
        val ton = FakeRescanAdapter()
        setAdapters(ethWallet to eth, tonWallet to ton, tonW5Wallet to FakeRescanAdapter())
        manager.start(ETH)
        manager.start(TON)
        runCurrent()

        pausedFlow.value = setOf(ETH)
        runCurrent()

        assertEquals(HistoryRescanState.Failed, state(ETH))
        assertTrue(eth.cancelled)
        assertTrue(state(TON) is HistoryRescanState.Running)
    }

    @Test
    fun start_previousRunStillFinishingItsRequest_keepsTheStateOfTheNewRun() = testScope.runTest {
        val lingering = FakeRescanAdapter(lingeringRequestMs = 30_000)
        setAdapters(ethWallet to lingering)
        manager.start(ETH)
        runCurrent()
        pausedFlow.value = setOf(ETH)
        runCurrent()
        assertEquals(HistoryRescanState.Failed, state(ETH))

        val next = FakeRescanAdapter()
        setAdapters(ethWallet to next)
        pausedFlow.value = emptySet()
        manager.start(ETH)
        runCurrent()
        val newRun = state(ETH)
        assertTrue(newRun is HistoryRescanState.Running)

        testScheduler.advanceTimeBy(31_000)
        runCurrent()
        assertTrue(lingering.requestFailed)
        assertSame(newRun, state(ETH))

        next.finish()
        runCurrent()
        assertEquals(HistoryRescanState.Completed, state(ETH))
    }

    @Test
    fun start_stoppedRunReportsNetworkError_doesNotGoOnToTheNextSource() = testScope.runTest {
        val w5 = FakeRescanAdapter()
        setAdapters(tonWallet to FakeRescanAdapter(lingeringRequestMs = 1_000), tonW5Wallet to w5)
        manager.start(TON)
        runCurrent()

        pausedFlow.value = setOf(TON)
        testScheduler.advanceTimeBy(2_000)
        runCurrent()

        assertEquals(HistoryRescanState.Failed, state(TON))
        assertEquals(0, w5.runs)
    }

    @Test
    fun effectiveFlow_kitFinishesBeforeTheStopReachesIt_keepsFailure() = testScope.runTest {
        val adapter = FakeRescanAdapter()
        setAdapters(ethWallet to adapter)
        manager.start(ETH)
        runCurrent()

        pausedFlow.value = setOf(ETH)
        adapter.finish()
        runCurrent()

        assertTrue(adapter.completed)
        assertEquals(HistoryRescanState.Failed, state(ETH))
    }

    @Test
    fun activeWalletsFlow_walletSwitchedDuringRun_removesStateAndStopsTheKit() = testScope.runTest {
        val lingering = FakeRescanAdapter(lingeringRequestMs = 1_000)
        setAdapters(ethWallet to lingering)
        manager.start(ETH)
        runCurrent()

        walletsFlow.value = listOf(wallet(account("account-2"), BlockchainType.Ethereum, TokenType.Native))
        runCurrent()
        assertNull(state(ETH))

        testScheduler.advanceTimeBy(2_000)
        runCurrent()
        assertTrue(lingering.requestFailed)
        assertNull(state(ETH))
    }

    @Test
    fun activeWalletsFlow_vaultClosedAfterFailure_removesState() = testScope.runTest {
        manager.start(ETH)
        runCurrent()
        assertEquals(HistoryRescanState.Failed, state(ETH))

        walletsFlow.value = emptyList()
        runCurrent()

        assertNull(state(ETH))
    }

    @Test
    fun start_pairHasNoWallets_leavesNoState() = testScope.runTest {
        walletsFlow.value = emptyList()
        runCurrent()

        manager.start(ETH)
        runCurrent()

        assertNull(state(ETH))
    }

    @Test
    fun adaptersReadyFlow_adapterRecreatedDuringRun_runContinues() = testScope.runTest {
        val old = FakeRescanAdapter()
        val recreated = FakeRescanAdapter()
        setAdapters(ethWallet to old)
        manager.start(ETH)
        runCurrent()
        val run = state(ETH)

        val tokenWallet = wallet(account, BlockchainType.Ethereum, TokenType.Eip20("0xtoken"))
        walletsFlow.value += tokenWallet
        setAdapters(ethWallet to recreated)
        runCurrent()
        assertSame(run, state(ETH))
        assertEquals(false, old.cancelled)

        old.finish()
        runCurrent()
        assertEquals(HistoryRescanState.Completed, state(ETH))
        assertEquals(0, recreated.runs)
    }

    @Test
    fun start_calledWhileRunning_isIgnored() = testScope.runTest {
        val adapter = FakeRescanAdapter()
        setAdapters(ethWallet to adapter)
        manager.start(ETH)
        runCurrent()
        val run = state(ETH)

        manager.start(ETH)
        runCurrent()

        assertSame(run, state(ETH))
        assertEquals(1, adapter.runs)
    }

    @Test
    fun start_afterFailure_runsAgain() = testScope.runTest {
        val adapter = FakeRescanAdapter()
        setAdapters(ethWallet to adapter)
        manager.start(ETH)
        adapter.fail(IOException("no connection"))
        runCurrent()
        assertEquals(HistoryRescanState.Failed, state(ETH))

        val retried = FakeRescanAdapter().apply { finish() }
        setAdapters(ethWallet to retried)
        manager.start(ETH)
        runCurrent()

        assertEquals(HistoryRescanState.Completed, state(ETH))
    }

    @Test
    fun clearCompleted_removesSuccessOnly() = testScope.runTest {
        setAdapters(ethWallet to FakeRescanAdapter().apply { finish() })
        manager.start(ETH)
        manager.start(TON)
        runCurrent()
        assertNotNull(state(ETH))

        manager.clearCompleted(ETH)
        manager.clearCompleted(TON)

        assertNull(state(ETH))
        assertEquals(HistoryRescanState.Failed, state(TON))
    }

    @Test
    fun readyFlow_backgroundHistoryDownload_isFalseUntilItEnds() = testScope.runTest {
        val adapter = FakeRescanAdapter(ready = false)
        setAdapters(ethWallet to adapter)
        val ready = collectReady(ETH)
        assertEquals(listOf(false), ready)

        manager.start(ETH)
        runCurrent()
        assertEquals(HistoryRescanState.Failed, state(ETH))
        assertEquals(0, adapter.runs)

        adapter.ready.value = true
        runCurrent()
        assertEquals(listOf(false, true), ready)
    }

    @Test
    fun readyFlow_oneTonVersionLosesItsAdapter_turnsFalse() = testScope.runTest {
        val v4 = FakeRescanAdapter()
        setAdapters(tonWallet to v4, tonW5Wallet to FakeRescanAdapter())
        val ready = collectReady(TON)
        assertEquals(listOf(true), ready)

        setAdapters(tonWallet to v4)
        runCurrent()

        assertEquals(listOf(true, false), ready)
    }

    @Test
    fun readyFlow_oneTonVersionNotSynced_isFalse() = testScope.runTest {
        setAdapters(tonWallet to FakeRescanAdapter(), tonW5Wallet to FakeRescanAdapter(ready = false))

        assertEquals(listOf(false), collectReady(TON))
    }

    @Test
    fun transactionSource_twoTonVersions_areDifferent() {
        assertNotEquals(tonWallet.transactionSource, tonW5Wallet.transactionSource)
    }

    private fun TestScope.collectReady(key: OfflineKey): List<Boolean> {
        val values = mutableListOf<Boolean>()
        backgroundScope.launch { manager.readyFlow(key).collect(values::add) }
        runCurrent()
        return values
    }

    private fun state(key: OfflineKey) = manager.states.value[key]

    private fun setAdapters(vararg adapters: Pair<Wallet, ITransactionsAdapter>) {
        adaptersFlow.value = adapters.associate { (wallet, adapter) -> wallet.transactionSource to adapter }
    }

    private class FakeRescanAdapter(
        ready: Boolean = true,
        private val lingeringRequestMs: Long = 0,
    ) : ITransactionsAdapter by mockk(relaxed = true), TransactionRescanAdapter {
        val ready = MutableStateFlow(ready)
        var runs = 0
        var completed = false
        var cancelled = false
        var requestFailed = false
        private val result = CompletableDeferred<Unit>()

        fun finish() = result.complete(Unit)
        fun fail(error: Throwable) = result.completeExceptionally(error)

        override val rescannedFlow: Flow<Unit> = emptyFlow()
        override val historyRescanReadyFlow: Flow<Boolean> = this.ready
        override fun canRescan(record: TransactionRecord) = true
        override suspend fun rescanTransaction(record: TransactionRecord): RescannedRecord? = null

        override suspend fun rescanHistory() {
            runs++
            if (lingeringRequestMs > 0) failAfterLingeringRequest()
            try {
                result.await()
                completed = true
            } finally {
                cancelled = !result.isCompleted
            }
        }

        // A request already sent ignores the cancellation and ends with a network error.
        private suspend fun failAfterLingeringRequest(): Nothing = withContext(NonCancellable) {
            delay(lingeringRequestMs)
            requestFailed = true
            throw IOException("timeout")
        }
    }

    private companion object {
        val ETH = OfflineKey("account-1", BlockchainType.Ethereum)
        val TON = OfflineKey("account-1", BlockchainType.Ton)

        fun account(id: String) = Account(
            id = id,
            name = id,
            type = AccountType.Mnemonic(emptyList(), "", MnemonicScheme.Standard),
            origin = AccountOrigin.Created,
            level = 0,
        )

        fun wallet(account: Account, blockchainType: BlockchainType, tokenType: TokenType): Wallet {
            val token = Token(
                coin = Coin(uid = blockchainType.uid, name = blockchainType.uid, code = "COIN"),
                blockchain = Blockchain(blockchainType, blockchainType.uid, null),
                type = tokenType,
                decimals = 9,
            )
            return checkNotNull(WalletFactory(mockk(relaxed = true)).create(token, account, null))
        }
    }
}

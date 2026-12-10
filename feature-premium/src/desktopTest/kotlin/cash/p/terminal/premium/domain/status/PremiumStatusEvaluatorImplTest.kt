package cash.p.terminal.premium.domain.status

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.network.binance.api.BinanceApi
import cash.p.terminal.network.bscscan.BscTokenTransfer
import cash.p.terminal.network.bscscan.BscTokenTransfersApi
import cash.p.terminal.network.bscscan.BscTransfersFailure
import cash.p.terminal.network.bscscan.BscTransfersResult
import cash.p.terminal.premium.data.config.PremiumConfig.FINALITY_BLOCKS
import cash.p.terminal.premium.data.config.PremiumConfig.SNAPSHOT_BLOCK
import cash.p.terminal.premium.data.database.PremiumDatabase
import cash.p.terminal.premium.data.database.PremiumDatabaseConstructor
import cash.p.terminal.premium.data.database.PremiumDatabaseRouter
import cash.p.terminal.premium.domain.PremiumNetworkGate
import cash.p.terminal.premium.domain.rule.DailyPriceSource
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PremiumStatusEvaluatorImplTest {

    private val database = inMemoryDatabase()
    private val levelAbove = inMemoryDatabase()
    private var sessionDatabase = database
    private val router = object : PremiumDatabaseRouter {
        override val rootLevel = 0
        override fun forLevel(level: Int) = sessionDatabase
    }
    private val binanceApi = mockk<BinanceApi>()
    private val transfersApi = mockk<BscTokenTransfersApi>()
    private val prices = object : DailyPriceSource {
        override suspend fun price(coin: PremiumCoin, dayEpochSeconds: Long) = BigDecimal.ONE
    }
    private val dispatcher = UnconfinedTestDispatcher()
    private var paused = false
    private val evaluator = PremiumStatusEvaluatorImpl(
        premiumDatabaseRouter = router,
        binanceApi = binanceApi,
        transfersApi = transfersApi,
        prices = prices,
        chain = PremiumChain(binanceApi, router),
        networkGate = object : PremiumNetworkGate {
            override fun isBscPaused(accountId: String) = paused
        },
        dispatcherProvider = TestDispatcherProvider(dispatcher, TestScope(dispatcher)),
    )

    @After
    fun tearDown() {
        database.close()
        levelAbove.close()
    }

    @Test
    fun evaluate_beforeSnapshot_promoOnFinalizedBalancesWithoutHistory() = runTest(dispatcher) {
        coEvery { binanceApi.headBlock() } returns SNAPSHOT_BLOCK
        stubBalances(SNAPSHOT_BLOCK - FINALITY_BLOCKS, Holdings(PremiumCoin.PIRATE.legacyMinimumUnits, BigInteger.ZERO))

        val status = assertIs<AddressStatus.Known>(evaluator.evaluate(ACCOUNT, ADDRESS))

        assertEquals(PremiumRuleStatus.LEGACY, status.status)
        coVerify(exactly = 0) { transfersApi.transfers(any(), any(), any(), any(), any()) }
        assertNull(storedState())
    }

    @Test
    fun evaluate_settledNoCheckpointZeroBalances_noneWithoutHistory() = runTest(dispatcher) {
        stubSettled()
        stubBalances(FINALIZED, Holdings.ZERO)

        val status = assertIs<AddressStatus.Known>(evaluator.evaluate(ACCOUNT, ADDRESS))

        assertEquals(PremiumRuleStatus.NONE, status.status)
        coVerify(exactly = 0) { transfersApi.transfers(any(), any(), any(), any(), any()) }
        assertNull(storedState())
    }

    @Test
    fun evaluate_coldStart_replaysHistoryFromZeroAndPersists() = runTest(dispatcher) {
        stubSettled()
        stubBalances(FINALIZED, LEGACY_PIRATE)
        stubTransfers(PremiumCoin.PIRATE, incoming(SNAPSHOT_BLOCK - 5, PremiumCoin.PIRATE.legacyMinimumUnits))

        val status = assertIs<AddressStatus.Known>(evaluator.evaluate(ACCOUNT, ADDRESS))

        assertEquals(PremiumRuleStatus.LEGACY, status.status)
        coVerify { transfersApi.transfers(PremiumCoin.PIRATE.contract, ADDRESS, 0, FINALIZED, any()) }
        assertEquals(FINALIZED, storedState()?.historyBlock)
    }

    @Test
    fun evaluate_balancesUnchanged_noHistoryRequest() = runTest(dispatcher) {
        stubSettled()
        stubBalances(FINALIZED, LEGACY_PIRATE)
        stubTransfers(PremiumCoin.PIRATE, incoming(SNAPSHOT_BLOCK - 5, PremiumCoin.PIRATE.legacyMinimumUnits))
        evaluator.evaluate(ACCOUNT, ADDRESS)
        stubSettled(finalized = FINALIZED + 1000)
        stubBalances(FINALIZED + 1000, LEGACY_PIRATE)

        val status = assertIs<AddressStatus.Known>(evaluator.evaluate(ACCOUNT, ADDRESS))

        assertEquals(PremiumRuleStatus.LEGACY, status.status)
        coVerify(exactly = 1) { transfersApi.transfers(PremiumCoin.PIRATE.contract, any(), any(), any(), any()) }
    }

    @Test
    fun evaluate_balancesChanged_requestsOnlyTheSuffixAfterTheCheckpoint() = runTest(dispatcher) {
        stubSettled()
        stubBalances(FINALIZED, LEGACY_PIRATE)
        stubTransfers(PremiumCoin.PIRATE, incoming(SNAPSHOT_BLOCK - 5, PremiumCoin.PIRATE.legacyMinimumUnits))
        evaluator.evaluate(ACCOUNT, ADDRESS)
        val next = FINALIZED + 1000
        stubSettled(finalized = next)
        stubBalances(next, LEGACY_PIRATE + Holdings(BigInteger.ONE, BigInteger.ZERO))
        coEvery { transfersApi.transfers(PremiumCoin.PIRATE.contract, ADDRESS, FINALIZED + 1, next, any()) } returns
            BscTransfersResult.Success(listOf(incoming(next - 1, BigInteger.ONE)))

        val status = assertIs<AddressStatus.Known>(evaluator.evaluate(ACCOUNT, ADDRESS))

        assertEquals(PremiumRuleStatus.LEGACY, status.status)
        assertEquals(next, storedState()?.historyBlock)
    }

    @Test
    fun evaluate_historyUnavailable_unknownAndNothingStored() = runTest(dispatcher) {
        stubSettled()
        stubBalances(FINALIZED, LEGACY_PIRATE)
        coEvery { transfersApi.transfers(any(), any(), any(), any(), any()) } returns
            BscTransfersResult.Unavailable(BscTransfersFailure.RATE_LIMITED)

        assertEquals(AddressStatus.Unknown, evaluator.evaluate(ACCOUNT, ADDRESS))
        assertNull(storedState())
    }

    @Test
    fun evaluate_balanceUnreadable_unknownUnlessTheOtherCoinGrantsBeforeSnapshot() = runTest(dispatcher) {
        coEvery { binanceApi.getTokenBalanceUnits(any(), any(), any()) } returns null
        // Before the snapshot either coin alone grants.
        coEvery { binanceApi.headBlock() } returns SNAPSHOT_BLOCK
        val promoTag = "0x" + (SNAPSHOT_BLOCK - FINALITY_BLOCKS).toString(16)
        coEvery { binanceApi.getTokenBalanceUnits(PremiumCoin.COSA.contract, ADDRESS, promoTag) } returns
            PremiumCoin.COSA.legacyMinimumUnits
        val granted = assertIs<AddressStatus.Known>(evaluator.evaluate(ACCOUNT, ADDRESS))
        assertEquals(PremiumRuleStatus.LEGACY, granted.status)
        assertEquals(PremiumCoin.PIRATE, granted.unreadCoin)

        coEvery { binanceApi.getTokenBalanceUnits(PremiumCoin.COSA.contract, ADDRESS, promoTag) } returns BigInteger.ONE
        assertEquals(AddressStatus.Unknown, evaluator.evaluate(ACCOUNT, ADDRESS))

        stubSettled()
        coEvery { binanceApi.getTokenBalanceUnits(any(), any(), any()) } returns null
        assertEquals(AddressStatus.Unknown, evaluator.evaluate(ACCOUNT, ADDRESS))
    }

    @Test
    fun evaluate_twice_readsSnapshotTimestampOnce() = runTest(dispatcher) {
        stubSettled()
        stubBalances(FINALIZED, Holdings.ZERO)

        evaluator.evaluate(ACCOUNT, ADDRESS)
        evaluator.evaluate(ACCOUNT, ADDRESS)

        coVerify(exactly = 1) { binanceApi.blockTimestamp(SNAPSHOT_BLOCK) }
    }

    @Test
    fun forgetAllExcept_walletDeleted_removesItsAddressState() = runTest(dispatcher) {
        stubSettled()
        stubBalances(FINALIZED, LEGACY_PIRATE)
        stubTransfers(PremiumCoin.PIRATE, incoming(SNAPSHOT_BLOCK - 5, PremiumCoin.PIRATE.legacyMinimumUnits))
        evaluator.evaluate(ACCOUNT, ADDRESS)
        assertNotNull(storedState())

        evaluator.forgetAllExcept(listOf("another-account"))

        assertNull(storedState())
    }

    @Test
    fun evaluate_levelChangesDuringHistoryScan_writesOnlyWhereTheRunBegan() = runTest(dispatcher) {
        stubSettled()
        stubBalances(FINALIZED, LEGACY_PIRATE)
        val history = CompletableDeferred<BscTransfersResult>()
        coEvery { transfersApi.transfers(PremiumCoin.PIRATE.contract, ADDRESS, any(), any(), any()) } coAnswers {
            history.await()
        }
        val run = async { evaluator.evaluate(ACCOUNT, ADDRESS) }
        runCurrent()

        sessionDatabase = levelAbove
        history.complete(BscTransfersResult.Success(listOf(incoming(SNAPSHOT_BLOCK - 5, LEGACY_PIRATE.pirate))))
        run.await()

        assertNotNull(database.premiumAddressStateDao().get(ADDRESS))
        assertNull(levelAbove.premiumAddressStateDao().get(ADDRESS))
    }

    @Test
    fun evaluate_walletDeletedDuringHistoryScan_leavesNoState() = runTest(dispatcher) {
        stubSettled()
        stubBalances(FINALIZED, LEGACY_PIRATE)
        val history = CompletableDeferred<BscTransfersResult>()
        val scanStarted = CompletableDeferred<Unit>()
        coEvery { transfersApi.transfers(PremiumCoin.PIRATE.contract, ADDRESS, any(), any(), any()) } coAnswers {
            scanStarted.complete(Unit)
            history.await()
        }
        val run = async { evaluator.evaluate(ACCOUNT, ADDRESS) }
        // Room runs on its own threads: runCurrent() would not wait for the owner row to be written.
        scanStarted.await()

        evaluator.forgetAllExcept(listOf("another-account"))
        history.complete(BscTransfersResult.Success(listOf(incoming(SNAPSHOT_BLOCK - 5, LEGACY_PIRATE.pirate))))
        run.await()

        assertNull(storedState())
    }

    @Test
    fun evaluate_offlineModeSwitchedOnDuringScan_stopsExplorerRequests() = runTest(dispatcher) {
        stubSettled()
        stubBalances(FINALIZED, LEGACY_PIRATE)
        val allowed = mutableListOf<Boolean>()
        coEvery { transfersApi.transfers(any(), ADDRESS, any(), any(), any()) } answers {
            allowed += arg<() -> Boolean>(4).invoke()
            paused = true
            BscTransfersResult.Success(emptyList())
        }

        evaluator.evaluate(ACCOUNT, ADDRESS)

        assertEquals(listOf(true, false), allowed)
    }

    @Test
    fun evaluate_offlineModeSwitchedOnBetweenBalances_secondBalanceNotRequested() = runTest(dispatcher) {
        stubSettled()
        stubBalances(FINALIZED, LEGACY_PIRATE)
        coEvery { binanceApi.getTokenBalanceUnits(PremiumCoin.PIRATE.contract, ADDRESS, any()) } answers {
            paused = true
            LEGACY_PIRATE.pirate
        }

        assertEquals(AddressStatus.Unknown, evaluator.evaluate(ACCOUNT, ADDRESS))
        coVerify(exactly = 0) { binanceApi.getTokenBalanceUnits(PremiumCoin.COSA.contract, any(), any()) }
    }

    private fun stubSettled(finalized: Long = FINALIZED) {
        coEvery { binanceApi.headBlock() } returns finalized + FINALITY_BLOCKS
        coEvery { binanceApi.blockTimestamp(SNAPSHOT_BLOCK) } returns SNAPSHOT_TIME
        coEvery { binanceApi.blockTimestamp(finalized) } returns SNAPSHOT_TIME + (finalized - SNAPSHOT_BLOCK) * 3
    }

    private fun stubBalances(block: Long, holdings: Holdings) {
        val tag = "0x" + block.toString(16)
        PremiumCoin.entries.forEach { coin ->
            coEvery { binanceApi.getTokenBalanceUnits(coin.contract, ADDRESS, tag) } returns holdings[coin]
        }
        PremiumCoin.entries.forEach { coin ->
            coEvery { transfersApi.transfers(coin.contract, ADDRESS, any(), any(), any()) } returns
                BscTransfersResult.Success(emptyList())
        }
    }

    private fun stubTransfers(coin: PremiumCoin, vararg transfers: BscTokenTransfer) {
        coEvery { transfersApi.transfers(coin.contract, ADDRESS, any(), any(), any()) } returns
            BscTransfersResult.Success(transfers.toList())
    }

    private fun incoming(block: Long, units: BigInteger) = BscTokenTransfer(
        blockNumber = block,
        timestampSeconds = SNAPSHOT_TIME + (block - SNAPSHOT_BLOCK) * 3,
        from = "0x00000000000000000000000000000000000000ff",
        to = ADDRESS,
        value = units,
    )

    private fun inMemoryDatabase(): PremiumDatabase = Room.inMemoryDatabaseBuilder<PremiumDatabase>(
        factory = PremiumDatabaseConstructor::initialize,
    ).setDriver(BundledSQLiteDriver()).build()

    private suspend fun storedState() = database.premiumAddressStateDao().get(ADDRESS)?.toState()

    private companion object {
        const val ACCOUNT = "account"
        const val ADDRESS = "0x00000000000000000000000000000000000000aa"
        const val SNAPSHOT_TIME = 1_765_238_400L
        val FINALIZED = SNAPSHOT_BLOCK + 10_000
        val LEGACY_PIRATE = Holdings(PremiumCoin.PIRATE.legacyMinimumUnits, BigInteger.ZERO)
    }
}

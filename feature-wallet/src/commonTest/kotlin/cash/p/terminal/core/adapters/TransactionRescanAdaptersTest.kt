package cash.p.terminal.core.adapters

import cash.p.terminal.core.TransactionRescanAdapter
import cash.p.terminal.core.adapters.stellar.StellarTransactionsAdapter
import cash.p.terminal.core.factories.StellarTransactionConverter
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.core.managers.StellarKitWrapper
import cash.p.terminal.core.managers.TonKitWrapper
import cash.p.terminal.data.repository.EvmTransactionRepository
import cash.p.terminal.entities.transactionrecords.PendingTransactionRecord
import cash.p.terminal.entities.transactionrecords.ton.TonTransactionRecord
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.ethereumkit.core.EthereumKit.ForwardSyncState
import io.horizontalsystems.ethereumkit.core.EthereumKit.HistoricalSyncState
import io.horizontalsystems.ethereumkit.core.EthereumKit.SyncState
import io.horizontalsystems.ethereumkit.decorations.UnknownTransactionDecoration
import io.horizontalsystems.ethereumkit.models.FullTransaction
import io.horizontalsystems.ethereumkit.models.RescannedTransaction
import io.horizontalsystems.ethereumkit.models.Transaction
import io.horizontalsystems.stellarkit.StellarKit
import io.horizontalsystems.stellarkit.room.Operation
import io.horizontalsystems.stellarkit.room.RescannedOperation
import io.horizontalsystems.tonkit.Address
import io.horizontalsystems.tonkit.models.Event
import io.horizontalsystems.tonkit.models.EventInfo
import io.horizontalsystems.tonkit.models.RescannedEvent
import io.horizontalsystems.tonkit.models.TagQuery
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.reactivex.BackpressureStrategy
import io.reactivex.subjects.PublishSubject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import io.horizontalsystems.stellarkit.SyncState as StellarSyncState
import io.horizontalsystems.tonkit.models.SyncState as TonSyncState

@OptIn(ExperimentalCoroutinesApi::class)
class TransactionRescanAdaptersTest {

    private val account = Account(
        id = "account-1",
        name = "Main",
        type = AccountType.Mnemonic(emptyList(), "", MnemonicScheme.Standard),
        origin = AccountOrigin.Created,
        level = 0,
    )

    // --- EVM ---

    private val evmSyncSubject = PublishSubject.create<SyncState>()
    private var evmSyncState: SyncState = SyncState.Syncing()
    private val forwardSyncState = MutableStateFlow<ForwardSyncState>(ForwardSyncState.Idle)
    private val historicalSyncState = MutableStateFlow<HistoricalSyncState>(HistoricalSyncState.Idle)
    private val evmKit = mockk<EthereumKit>(relaxed = true)
    private val evmToken = token(BlockchainType.Ethereum)
    private val evm = EvmTransactionsAdapter(
        evmKitWrapper = mockk<EvmKitWrapper>(relaxed = true) {
            every { evmKit } returns this@TransactionRescanAdaptersTest.evmKit
        },
        evmTransactionRepository = mockk<EvmTransactionRepository>(relaxed = true) {
            every { transactionsSyncState } answers { evmSyncState }
            every { transactionsSyncStateFlowable } returns evmSyncSubject.toFlowable(BackpressureStrategy.BUFFER)
            every { forwardSyncState } returns this@TransactionRescanAdaptersTest.forwardSyncState
            every { historicalSyncState } returns this@TransactionRescanAdaptersTest.historicalSyncState
        },
        baseToken = evmToken,
        coinManager = mockk(relaxed = true),
        source = source(evmToken),
        evmTransactionSource = mockk(relaxed = true),
        evmLabelManager = mockk(relaxed = true),
    )

    @Test
    fun canRescan_evm_requiresABlock() = runTest {
        assertTrue(evm.canRescan(evmRecord(blockNumber = 100)))
        assertFalse(evm.canRescan(evmRecord(blockNumber = null)))
        assertFalse(evm.canRescan(signedRecord(evmToken)))
    }

    @Test
    fun rescanTransaction_evm_convertsTheReReadTransaction() = runTest {
        val record = evmRecord(blockNumber = 100)
        coEvery { evmKit.rescanTransaction(match { it.contentEquals(HASH) }) } returns
            RescannedTransaction(evmTransaction(blockNumber = 100, failed = true), changed = true)

        val rescanned = checkNotNull(evm.rescanTransaction(record))

        assertEquals(record, rescanned.record)
        assertFalse(record.failed)
        assertTrue(rescanned.record.failed)
        assertTrue(rescanned.changed)
    }

    @Test
    fun rescanTransaction_evmRecordNotStored_returnsNull() = runTest {
        coEvery { evmKit.rescanTransaction(any()) } returns null

        assertNull(evm.rescanTransaction(evmRecord(blockNumber = 100)))
    }

    @Test
    fun historyRescanReadyFlow_evmFirstSync_turnsReadyOnlyWhenSynced() = runTest {
        val ready = collectReady(evm)
        assertEquals(listOf(false), ready)

        emitEvmSync(SyncState.Synced())

        assertEquals(listOf(false, true), ready)
    }

    @Test
    fun historyRescanReadyFlow_evmBackgroundPoll_staysReadyForNewCollectorsToo() = runTest {
        evmSyncState = SyncState.Synced()
        val ready = collectReady(evm)

        emitEvmSync(SyncState.Syncing())

        assertEquals(listOf(true), ready)
        assertEquals(listOf(true), collectReady(evm))
    }

    @Test
    fun historyRescanReadyFlow_evmSyncFailsThenRetries_notReadyUntilSynced() = runTest {
        evmSyncState = SyncState.Synced()
        val ready = collectReady(evm)

        emitEvmSync(SyncState.NotSynced(Throwable()))
        emitEvmSync(SyncState.Syncing())
        assertEquals(listOf(true, false), ready)

        emitEvmSync(SyncState.Synced())
        assertEquals(listOf(true, false, true), ready)
    }

    @Test
    fun historyRescanReadyFlow_evmCatchesUpWithTheChain_notReady() = runTest {
        evmSyncState = SyncState.Synced()
        val ready = collectReady(evm)

        forwardSyncState.value = ForwardSyncState.Syncing(lastSyncedTip = 100, chainTipBlock = 200)
        runCurrent()
        assertEquals(listOf(true, false), ready)
    }

    @Test
    fun historyRescanReadyFlow_evmBackgroundTokenDownload_staysReady() = runTest {
        evmSyncState = SyncState.Synced()
        historicalSyncState.value = HistoricalSyncState.Syncing(startBlock = 100, currentBlock = 50)

        assertEquals(listOf(true), collectReady(evm))
    }

    // --- TON ---

    private val tonSyncState = MutableStateFlow<TonSyncState>(TonSyncState.Syncing)
    private val tonToken = token(BlockchainType.Ton)
    private val tonKit = tonKitMock(Address.parse(TON_ADDRESS)).also {
        every { it.eventSyncStateFlow } returns tonSyncState
    }
    private val tonConverter = tonTransactionConverter(tonKit, account)
    private val ton = TonTransactionsAdapter(
        tonKitWrapper = mockk<TonKitWrapper> { every { tonKit } returns this@TransactionRescanAdaptersTest.tonKit },
        tonTransactionConverter = tonConverter,
    )

    @Test
    fun canRescan_ton_needsNoBlockButRejectsUnfinished() = runTest {
        val finished = tonConverter.createTransactionRecord(event())

        assertNull(finished.blockHeight)
        assertTrue(ton.canRescan(finished))
        assertFalse(ton.canRescan(tonConverter.createTransactionRecord(event(inProgress = true))))
        assertFalse(ton.canRescan(signedRecord(tonToken)))
    }

    @Test
    fun rescanTransaction_ton_convertsTheReReadEvent() = runTest {
        coEvery { tonKit.rescanEvent("event-1") } returns RescannedEvent(event(timestamp = 777), changed = false)

        val rescanned = checkNotNull(ton.rescanTransaction(tonConverter.createTransactionRecord(event())))

        assertEquals(777L, rescanned.record.timestamp)
        assertFalse(rescanned.changed)
    }

    @Test
    fun historyRescanReadyFlow_ton_followsEventSync() = runTest {
        val ready = collectReady(ton)

        tonSyncState.value = TonSyncState.Synced
        runCurrent()

        assertEquals(listOf(false, true), ready)
    }

    @Test
    fun getTransactionsReloadSignalFlow_ton_emitsForEventsOfAnyTagAndFirstLoad() = runTest {
        val events = MutableSharedFlow<EventInfo>()
        every { tonKit.eventFlow(any()) } returns emptyFlow()
        every { tonKit.eventFlow(TagQuery(null, null, null, null)) } returns events
        var signals = 0
        backgroundScope.launch { ton.getTransactionsReloadSignalFlow().collect { signals++ } }
        runCurrent()

        events.emit(EventInfo(listOf(event()), initial = true))
        events.emit(EventInfo(listOf(event()), initial = false))
        runCurrent()

        assertEquals(2, signals)
    }

    @Test
    fun getTransactionsByMessageHash_ton_keepsTheHashOnTheRecord() = runTest {
        coEvery { tonKit.eventsByMessageHash(listOf("message-hash")) } returns
            listOf(event().copy(extMsgHash = "message-hash"))

        val record = ton.getTransactionsByMessageHash(listOf("message-hash")).single() as TonTransactionRecord

        assertEquals("event-1", record.transactionHash)
        assertEquals("message-hash", record.externalMessageHash)
    }

    // --- Stellar ---

    private val stellarSyncState = MutableStateFlow<StellarSyncState>(StellarSyncState.Syncing)
    private val stellarToken = token(BlockchainType.Stellar)
    private val stellarKit = mockk<StellarKit>(relaxed = true) {
        every { operationsSyncStateFlow } returns stellarSyncState
    }
    private val stellarConverter = StellarTransactionConverter(
        source = source(stellarToken),
        selfAddress = "GSELF",
        coinManager = mockk(relaxed = true),
        baseToken = stellarToken,
    )
    private val stellar = StellarTransactionsAdapter(
        stellarKitWrapper = mockk<StellarKitWrapper> {
            every { stellarKit } returns this@TransactionRescanAdaptersTest.stellarKit
        },
        transactionConverter = stellarConverter,
    )

    @Test
    fun canRescan_stellar_needsNoBlockButRejectsSignedRecord() = runTest {
        val record = stellarConverter.convert(operation())

        assertNull(record.blockHeight)
        assertTrue(stellar.canRescan(record))
        assertFalse(stellar.canRescan(signedRecord(stellarToken)))
    }

    @Test
    fun rescanTransaction_stellar_convertsTheReReadOperation() = runTest {
        coEvery { stellarKit.rescanOperation(7L) } returns
            RescannedOperation(operation(memo = "restored"), changed = true)

        val rescanned = checkNotNull(stellar.rescanTransaction(stellarConverter.convert(operation())))

        assertEquals("restored", rescanned.record.memo)
        assertTrue(rescanned.changed)
    }

    @Test
    fun historyRescanReadyFlow_stellar_followsOperationsSync() = runTest {
        val ready = collectReady(stellar)

        stellarSyncState.value = StellarSyncState.Synced
        runCurrent()

        assertEquals(listOf(false, true), ready)
    }

    private fun TestScope.collectReady(adapter: TransactionRescanAdapter): List<Boolean> {
        val values = mutableListOf<Boolean>()
        backgroundScope.launch { adapter.historyRescanReadyFlow.collect(values::add) }
        runCurrent()
        return values
    }

    private fun TestScope.emitEvmSync(state: SyncState) {
        evmSyncState = state
        evmSyncSubject.onNext(state)
        runCurrent()
    }

    private suspend fun evmRecord(blockNumber: Long?) = EvmTransactionConverter(
        coinManager = mockk(relaxed = true),
        evmTransactionRepository = mockk(relaxed = true),
        source = source(evmToken),
        baseToken = evmToken,
        evmLabelManager = mockk(relaxed = true),
    ).transactionRecord(evmTransaction(blockNumber))

    private fun evmTransaction(blockNumber: Long?, failed: Boolean = false) = FullTransaction(
        transaction = Transaction(hash = HASH, timestamp = 1L, isFailed = failed, blockNumber = blockNumber),
        decoration = UnknownTransactionDecoration(null, null, mockk(relaxed = true), null, emptyList(), emptyList()),
        extra = emptyMap(),
    )

    private fun event(inProgress: Boolean = false, timestamp: Long = 1L) =
        Event("event-1", lt = 1L, timestamp, scam = false, inProgress, extra = 0L, actions = emptyList())

    private fun operation(memo: String? = null) = Operation(
        id = 7L,
        timestamp = 1L,
        pagingToken = "7",
        sourceAccount = "GOTHER",
        transactionHash = "hash",
        transactionSuccessful = true,
        fee = null,
        memo = memo,
        type = "unknown",
        payment = null,
        accountCreated = null,
        changeTrust = null,
        pathPayment = null,
        contractBalanceChanges = null,
    )

    private fun signedRecord(token: Token) = PendingTransactionRecord(
        uid = "signed",
        transactionHash = "hash",
        timestamp = 1L,
        source = source(token),
        token = token,
        amount = BigDecimal.ONE,
        toAddress = "to",
        fromAddress = "from",
        expiresAt = 2L,
        memo = null,
    )

    private fun source(token: Token) = TransactionSource(token.blockchain, account, null)

    private fun token(blockchainType: BlockchainType) = Token(
        coin = Coin(uid = blockchainType.uid, name = blockchainType.uid, code = "COIN"),
        blockchain = Blockchain(blockchainType, blockchainType.uid, null),
        type = TokenType.Native,
        decimals = 9,
    )

    private companion object {
        val HASH = ByteArray(32) { 1 }
        const val TON_ADDRESS = "0:0000000000000000000000000000000000000000000000000000000000000001"
    }
}

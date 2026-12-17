package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ITransactionsAdapter
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.TransactionDeliveryInfo
import cash.p.terminal.core.adapters.BitcoinBaseAdapter
import cash.p.terminal.core.managers.TransactionAdapterManager
import cash.p.terminal.entities.EmergencyTransfer
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.EmergencyTransferWithDetails
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.ton.TonTransactionRecord
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.tonkit.Address
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class EmergencyTransferTrackerTest {

    private val dispatcher = StandardTestDispatcher()
    private val source = testAccount("source")
    private val destination = testAccount("destination")
    private val eth = testToken(BlockchainType.Ethereum, code = "ETH", decimals = 18)
    private val ton = testToken(BlockchainType.Ton, code = "TON", decimals = 9)
    private val beam = testToken(BlockchainType.Beam, code = "BEAM")
    private val btc = testToken(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84), "BTC")
    private val mweb = testToken(BlockchainType.Litecoin, TokenType.Mweb, "LTC")
    private val monero = testToken(BlockchainType.Monero, code = "XMR", decimals = 12)

    private var activeWallets = listOf(eth, ton, beam, btc, mweb, monero).map { testWallet(it, destination) }
    private val accountManager = mockk<IAccountManager>(relaxed = true) { every { activeAccount } returns destination }
    private val walletManager = mockk<IWalletManager> {
        every { activeWallets } answers { this@EmergencyTransferTrackerTest.activeWallets }
    }
    private val history = mockk<ITransactionsAdapter>(relaxed = true) { every { lastBlockInfo } returns null }
    private val adaptersReady = MutableStateFlow<Map<TransactionSource, ITransactionsAdapter>>(emptyMap())
    private val transactionAdapterManager = mockk<TransactionAdapterManager> {
        every { getAdapter(any()) } returns history
        every { adaptersReadyFlow } returns adaptersReady
    }
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private val storage = mockk<EmergencyTransferStorage>(relaxed = true) {
        coEvery { transfersForAccount(any()) } returns emptyList()
        coEvery { transfersFromSource(any()) } returns emptyList()
    }
    private val engine = mockk<EmergencyTransferEngine>(relaxed = true)
    private val appScope = CoroutineScope(dispatcher + SupervisorJob())
    private val tracker = EmergencyTransferTracker(
        accountManager = accountManager,
        walletManager = walletManager,
        transactionAdapterManager = transactionAdapterManager,
        adapterManager = adapterManager,
        storage = storage,
        engine = engine,
        dispatcherProvider = TestDispatcherProvider(dispatcher, appScope),
    )

    @Test
    fun track_hashRecordCompleted_confirmedAndCleanedUp() = runTest(dispatcher) {
        received(attempt(eth, hashes = listOf("0xABC")))
        history(record("abc"))

        tracker.track()

        assertEquals(listOf("a1" to "Confirmed"), updates())
        coVerify { engine.cleanup() }
    }

    @Test
    fun track_hashRecordPending_keepsWaitingAndStillCleansUp() = runTest(dispatcher) {
        received(attempt(eth, hashes = listOf("abc")))
        history(record("abc", status = TransactionStatus.Pending))

        tracker.track()

        assertEquals(emptyList<Pair<String, String>>(), updates())
        coVerify(exactly = 1) { engine.cleanup() }
    }

    @Test
    fun track_hashRecordFailed_notConfirmed() = runTest(dispatcher) {
        received(attempt(eth, hashes = listOf("abc")))
        history(record("abc", failed = true, status = TransactionStatus.Failed))

        tracker.track()

        assertEquals(listOf("a1" to "NotConfirmed"), updates())
    }

    @Test
    fun track_hashUnknownButSameAmountArrived_keepsWaiting() = runTest(dispatcher) {
        received(attempt(eth, hashes = listOf("abc")))
        history(record("other"))

        tracker.track()

        assertEquals(emptyList<Pair<String, String>>(), updates())
    }

    @Test
    fun track_moneroOneOfTwoHashesArrived_keepsWaiting() = runTest(dispatcher) {
        received(attempt(monero, hashes = listOf("tx1", "tx2")))
        history(record("tx1"))

        tracker.track()

        assertEquals(emptyList<Pair<String, String>>(), updates())
    }

    @Test
    fun track_moneroAllHashesArrived_confirmed() = runTest(dispatcher) {
        received(attempt(monero, hashes = listOf("tx1", "tx2")))
        history(record("tx1"), record("tx2"))

        tracker.track()

        assertEquals(listOf("a1" to "Confirmed"), updates())
    }

    @Test
    fun track_tonReceiptFromSourceWithinFee_confirmed() = runTest(dispatcher) {
        received(attempt(ton, amount = "9.99", fee = "0.01"), sourceAddress = SOURCE_TON)
        history(tonRecord(from = friendly(SOURCE_TON), amount = "9.995"))

        tracker.track()

        assertEquals(listOf("a1" to "Confirmed"), updates())
    }

    @Test
    fun track_tonReceiptFromOtherAddress_keepsWaiting() = runTest(dispatcher) {
        received(attempt(ton, amount = "9.99", fee = "0.01"), sourceAddress = SOURCE_TON)
        history(tonRecord(from = OTHER_TON, amount = "9.99"))

        tracker.track()

        assertEquals(emptyList<Pair<String, String>>(), updates())
    }

    @Test
    fun track_tonReceiptBeyondFee_keepsWaiting() = runTest(dispatcher) {
        received(attempt(ton, amount = "9.99", fee = "0.01"), sourceAddress = SOURCE_TON)
        history(tonRecord(from = SOURCE_TON, amount = "9.97"))

        tracker.track()

        assertEquals(emptyList<Pair<String, String>>(), updates())
    }

    @Test
    fun track_tonReceiptBlockSecondsBeforeStart_confirmed() = runTest(dispatcher) {
        received(attempt(ton, amount = "9.99", fee = "0.01"), sourceAddress = SOURCE_TON)
        history(tonRecord(from = SOURCE_TON, amount = "9.99", timestamp = START_S - 1))

        tracker.track()

        assertEquals(listOf("a1" to "Confirmed"), updates())
    }

    @Test
    fun track_tonReceiptMinutesBeforeStart_keepsWaiting() = runTest(dispatcher) {
        received(attempt(ton, amount = "9.99", fee = "0.01"), sourceAddress = SOURCE_TON)
        history(tonRecord(from = SOURCE_TON, amount = "9.99", timestamp = START_S - 10.minutes.inWholeSeconds))

        tracker.track()

        assertEquals(emptyList<Pair<String, String>>(), updates())
    }

    @Test
    fun track_tonReceiptActionFailed_notConfirmed() = runTest(dispatcher) {
        received(attempt(ton, amount = "9.99", fee = "0.01"), sourceAddress = SOURCE_TON)
        history(tonRecord(from = SOURCE_TON, amount = "9.99", status = TransactionStatus.Failed))

        tracker.track()

        assertEquals(listOf("a1" to "NotConfirmed"), updates())
    }

    @Test
    fun track_beamExactAmount_confirmed() = runTest(dispatcher) {
        received(attempt(beam, amount = "1.99", fee = "0.01"))
        history(record("receiver-own-id", amount = "1.99"))

        tracker.track()

        assertEquals(listOf("a1" to "Confirmed"), updates())
    }

    @Test
    fun track_beamAmountOffByLessThanFee_keepsWaiting() = runTest(dispatcher) {
        received(attempt(beam, amount = "1.99", fee = "0.01"))
        history(record("receiver-own-id", amount = "1.995"))

        tracker.track()

        assertEquals(emptyList<Pair<String, String>>(), updates())
    }

    @Test
    fun track_beamReceiptDatedMinutesBeforeStart_confirmed() = runTest(dispatcher) {
        received(attempt(beam, amount = "1.99", fee = "0.01"))
        history(record("receiver-own-id", amount = "1.99", timestamp = START_S - 2.minutes.inWholeSeconds))

        tracker.track()

        assertEquals(listOf("a1" to "Confirmed"), updates())
    }

    @Test
    fun track_beamReceiptDatedAnHourBeforeStart_keepsWaiting() = runTest(dispatcher) {
        received(attempt(beam, amount = "1.99", fee = "0.01"))
        history(record("receiver-own-id", amount = "1.99", timestamp = START_S - 1.hours.inWholeSeconds))

        tracker.track()

        assertEquals(emptyList<Pair<String, String>>(), updates())
    }

    @Test
    fun track_hashlessReceiptDatedMinutesBeforeStart_keepsWaiting() = runTest(dispatcher) {
        received(attempt(btc))
        history(record("receiver-own-id", timestamp = START_S - 10.minutes.inWholeSeconds))

        tracker.track()

        assertEquals(emptyList<Pair<String, String>>(), updates())
    }

    @Test
    fun track_twoIdlessAttemptsOneReceipt_onlyOneConfirmed() = runTest(dispatcher) {
        received(attempt(btc, id = "a1"), attempt(btc, id = "a2"))
        history(record("only-one", amount = "1"))

        tracker.track()

        assertEquals(listOf("a1" to "Confirmed"), updates())
    }

    @Test
    fun track_idlessAttemptReceiptClaimedByHashAttempt_keepsWaiting() = runTest(dispatcher) {
        received(
            attempt(btc, id = "hashless", startedAt = START_MS - 1),
            attempt(btc, hashes = listOf("abc"), id = "hashed"),
        )
        history(record("abc", amount = "1"))

        tracker.track()

        assertEquals(listOf("hashed" to "Confirmed"), updates())
    }

    @Test
    fun track_hashAttemptConfirmedByEarlierPass_hashlessAttemptKeepsWaiting() = runTest(dispatcher) {
        val stored = statefulAttempts(
            attempt(btc, id = "hashless", startedAt = START_MS - 1),
            attempt(btc, hashes = listOf("abc"), id = "hashed"),
        )
        history(record("abc", amount = "1"))

        tracker.track()
        tracker.track()

        assertEquals(listOf("Sent", "Confirmed"), stored.map { it.state })
    }

    @Test
    fun track_amountMatchedByEarlierPass_receiptKeptAndNotGivenToSecondAttempt() = runTest(dispatcher) {
        val stored = statefulAttempts(attempt(btc, id = "a1"), attempt(btc, id = "a2", startedAt = START_MS + 1))
        history(record("only-one", amount = "1"))

        tracker.track()
        tracker.track()

        assertEquals(listOf("Confirmed", "Sent"), stored.map { it.state })
        assertEquals(listOf("uid-only-one"), stored.first().txHashes)
    }

    @Test
    fun track_tonNftFromSourceWithQuotedAmount_keepsWaiting() = runTest(dispatcher) {
        received(attempt(ton, amount = "0.99", fee = "0.01"), sourceAddress = SOURCE_TON)
        history(tonRecord(from = SOURCE_TON, value = TransactionValue.NftValue("nft-item", BigDecimal.ONE, null, null)))

        tracker.track()

        assertEquals(emptyList<Pair<String, String>>(), updates())
    }

    @Test
    fun track_customJettonStoredNonBounceableHistorySpellsBounceable_confirmed() = runTest(dispatcher) {
        val stored = jetton(friendly(JETTON_MASTER))
        activeWallets = listOf(testWallet(stored, destination))
        received(attempt(stored, amount = "50", fee = "0.05"), sourceAddress = SOURCE_TON)
        val resolved = jetton(friendly(JETTON_MASTER, bounceable = true))
        history(tonRecord(from = SOURCE_TON, value = TransactionValue.CoinValue(resolved, BigDecimal("50"))))

        tracker.track()

        assertEquals(listOf("a1" to "Confirmed"), updates())
    }

    @Test
    fun track_customJettonUnresolvedInHistory_confirmedBySymbolAndDecimals() = runTest(dispatcher) {
        val stored = jetton(friendly(JETTON_MASTER))
        activeWallets = listOf(testWallet(stored, destination))
        received(attempt(stored, amount = "50", fee = "0.05"), sourceAddress = SOURCE_TON)
        val unresolved = TransactionValue.JettonValue("Tether", "USDT", 6, BigDecimal("50"), null)
        history(tonRecord(from = SOURCE_TON, value = unresolved))

        tracker.track()

        assertEquals(listOf("a1" to "Confirmed"), updates())
    }

    @Test
    fun track_otherJettonFromSourceWithQuotedAmount_keepsWaiting() = runTest(dispatcher) {
        val stored = jetton(friendly(JETTON_MASTER))
        activeWallets = listOf(testWallet(stored, destination))
        received(attempt(stored, amount = "50", fee = "0.05"), sourceAddress = SOURCE_TON)
        val other = jetton(friendly(OTHER_TON, bounceable = true))
        history(tonRecord(from = SOURCE_TON, value = TransactionValue.CoinValue(other, BigDecimal("50"))))

        tracker.track()

        assertEquals(emptyList<Pair<String, String>>(), updates())
    }

    @Test
    fun track_mwebOutputIdKnown_confirmed() = runTest(dispatcher) {
        received(attempt(mweb, hashes = listOf("output-id")))
        history(record("output-id", amount = "5"))

        tracker.track()

        assertEquals(listOf("a1" to "Confirmed"), updates())
    }

    @Test
    fun track_mwebOutputIdUnknown_matchedByAmount() = runTest(dispatcher) {
        received(attempt(mweb, hashes = listOf("change-output-id")))
        history(record("mweb-incoming:other", amount = "1"))

        tracker.track()

        assertEquals(listOf("a1" to "Confirmed"), updates())
    }

    @Test
    fun track_noTransactionAdapter_keepsWaitingWithoutTimeout() = runTest(dispatcher) {
        every { transactionAdapterManager.getAdapter(any()) } returns null
        received(attempt(eth, hashes = listOf("abc"), startedAt = START_MS - 365.days.inWholeMilliseconds))

        tracker.track()

        assertEquals(emptyList<Pair<String, String>>(), updates())
    }

    @Test
    fun track_destinationWalletNotEnabled_keepsWaiting() = runTest(dispatcher) {
        activeWallets = emptyList()
        received(attempt(eth, hashes = listOf("abc")))
        history(record("abc"))

        tracker.track()

        assertEquals(emptyList<Pair<String, String>>(), updates())
    }

    @Test
    fun track_sourceActiveBitcoinReplaced_notConfirmed() = runTest(dispatcher) {
        sourceActiveWithBitcoinDelivery(TransactionDeliveryInfo(TransactionDeliveryInfo.Stage.InNetwork, 1, 1, true))

        tracker.track()

        assertEquals(listOf("a1" to "NotConfirmed"), updates())
    }

    @Test
    fun track_sourceActiveBitcoinInvalid_notConfirmed() = runTest(dispatcher) {
        sourceActiveWithBitcoinDelivery(TransactionDeliveryInfo(TransactionDeliveryInfo.Stage.Invalid, 1, 1))

        tracker.track()

        assertEquals(listOf("a1" to "NotConfirmed"), updates())
    }

    @Test
    fun track_sourceActiveBitcoinPending_keepsWaiting() = runTest(dispatcher) {
        sourceActiveWithBitcoinDelivery(TransactionDeliveryInfo(TransactionDeliveryInfo.Stage.Pending, 1, 0))

        tracker.track()

        assertEquals(emptyList<Pair<String, String>>(), updates())
    }

    @Test
    fun track_newerSolanaAttemptBeforeReplacedBitcoin_bitcoinNotConfirmed() = runTest(dispatcher) {
        sourceActiveWithBitcoinDelivery(TransactionDeliveryInfo(TransactionDeliveryInfo.Stage.Invalid, 1, 1))
        val sol = testToken(BlockchainType.Solana, code = "SOL", decimals = 9)
        val sourceSol = testWallet(sol, source)
        activeWallets = activeWallets + sourceSol
        // The manager's generic cast is unchecked: a Solana adapter comes back for any requested type.
        every { adapterManager.getAdapterForWallet<Any>(sourceSol) } returns Any()
        coEvery { storage.transfersFromSource(source.id) } returns listOf(
            transfer(attempt(sol, hashes = listOf("sol-hash"), id = "sol")),
            transfer(attempt(btc, hashes = listOf("abc"))),
        )

        tracker.track()

        assertEquals(listOf("a1" to "NotConfirmed"), updates())
    }

    @Test
    fun start_adaptersReady_tracksAgainEveryPollInterval() = runTest(dispatcher) {
        tracker.start()
        runCurrent()
        advanceTimeBy(31.seconds)

        coVerify(exactly = 2) { storage.transfersForAccount(destination.id) }
        appScope.cancel()
    }

    private fun sourceActiveWithBitcoinDelivery(info: TransactionDeliveryInfo) {
        every { accountManager.activeAccount } returns source
        val sourceBtc = testWallet(btc, source)
        activeWallets = listOf(sourceBtc)
        val adapter = mockk<BitcoinBaseAdapter> { every { deliveryInfo("abc") } returns info }
        every { adapterManager.getAdapterForWallet<BitcoinBaseAdapter>(sourceBtc) } returns adapter
        coEvery { storage.transfersFromSource(source.id) } returns
            listOf(transfer(attempt(btc, hashes = listOf("abc"))))
    }

    /** Storage that keeps what the tracker writes, so a second pass sees the first one's result. */
    private fun statefulAttempts(vararg attempts: EmergencyTransferAttempt): MutableList<EmergencyTransferAttempt> {
        val stored = attempts.toMutableList()
        coEvery { storage.transfersForAccount(destination.id) } answers { listOf(transfer(*stored.toTypedArray())) }
        coEvery { storage.updateAttempt(destination.id, any()) } answers {
            val written = secondArg<EmergencyTransferAttempt>()
            stored.replaceAll { if (it.id == written.id) written else it }
        }
        return stored
    }

    @Test
    fun record_historyUidDiffersFromHash_foundByHash() = runTest(dispatcher) {
        history(record("abc"), record("def"))

        val found = tracker.record(source.id, asset(eth), listOf("def"))

        assertEquals("uid-def", found?.uid)
    }

    @Test
    fun record_activeAccountHasNoWalletOfAsset_null() = runTest(dispatcher) {
        activeWallets = emptyList()
        history(record("abc"))

        assertEquals(null, tracker.record(source.id, asset(eth), listOf("abc")))
    }

    @Test
    fun record_sourceActiveWithDestinationVariantFirst_searchesSourceVariant() = runTest(dispatcher) {
        val destinationVariant = testWallet(eth, source)
        val sentFrom = testWallet(btc, source)
        activeWallets = listOf(destinationVariant, sentFrom)
        every { transactionAdapterManager.getAdapter(destinationVariant.transactionSource) } returns null
        history(record("abc"))
        val asset = asset(btc).copy(destinationTokenQueryId = eth.tokenQuery.id)

        val found = tracker.record(source.id, asset, listOf("abc"))

        assertEquals("uid-abc", found?.uid)
    }

    private fun asset(token: Token) =
        EmergencyTransferAsset(TRANSFER_ID, token.tokenQuery.id, "to", null, null, plannedAt = 0L)

    private fun received(vararg attempts: EmergencyTransferAttempt, sourceAddress: String? = null) {
        coEvery { storage.transfersForAccount(destination.id) } returns
            listOf(transfer(*attempts, sourceAddress = sourceAddress))
    }

    private fun transfer(vararg attempts: EmergencyTransferAttempt, sourceAddress: String? = null) =
        EmergencyTransferWithDetails(
            EmergencyTransfer(TRANSFER_ID, destination.id, source.id, 0L, "Normal", true, null),
            attempts.map { it.tokenQueryId }.distinct().map {
                EmergencyTransferAsset(TRANSFER_ID, it, "to", sourceAddress, null, plannedAt = 0L)
            },
            attempts.toList(),
        )

    private fun attempt(
        token: Token,
        hashes: List<String> = emptyList(),
        amount: String = "1",
        fee: String = "0.001",
        id: String = "a1",
        startedAt: Long = START_MS,
    ) = EmergencyTransferAttempt(
        id = id, transferId = TRANSFER_ID, tokenQueryId = token.tokenQuery.id, attempt = 1, txHashes = hashes,
        amount = BigDecimal(amount), fee = BigDecimal(fee), feeTokenQueryId = token.tokenQuery.id, feeFiat = null,
        state = EmergencyTransferMapper.SENT, reason = null, startedAt = startedAt,
    )

    private fun history(vararg records: TransactionRecord) {
        coEvery { history.getTransactions(any(), any(), any(), any(), any(), any()) } returns records.toList()
    }

    private fun record(
        hash: String,
        amount: String = "1",
        failed: Boolean = false,
        status: TransactionStatus = TransactionStatus.Completed,
        timestamp: Long = START_S + 10,
    ) = mockk<TransactionRecord>(relaxed = true) {
        every { uid } returns "uid-$hash"
        every { transactionHash } returns hash
        every { this@mockk.timestamp } returns timestamp
        every { this@mockk.failed } returns failed
        every { status(any()) } returns status
        every { mainValue } returns TransactionValue.CoinValue(eth, BigDecimal(amount))
    }

    private fun tonRecord(
        from: String,
        amount: String = "1",
        timestamp: Long = START_S + 10,
        status: TransactionStatus = TransactionStatus.Completed,
        value: TransactionValue = TransactionValue.CoinValue(ton, BigDecimal(amount)),
    ) = mockk<TonTransactionRecord>(relaxed = true) {
        every { uid } returns "ton-event"
        every { this@mockk.timestamp } returns timestamp
        every { actions } returns listOf(
            TonTransactionRecord.Action(TonTransactionRecord.Action.Type.Receive(value, from, null, null), status),
        )
    }

    private fun friendly(raw: String, bounceable: Boolean = false) =
        Address.parse(raw).toUserFriendly(bounceable = bounceable)

    private fun jetton(master: String) = testToken(BlockchainType.Ton, TokenType.Jetton(master), "USDT", decimals = 6)

    private fun updates(): List<Pair<String, String>> {
        val written = mutableListOf<EmergencyTransferAttempt>()
        coVerify(atLeast = 0) { storage.updateAttempt(destination.id, capture(written)) }
        return written.map { it.id to it.state }
    }

    private companion object {
        const val TRANSFER_ID = "t"
        const val START_S = 1_700_000_000L
        const val START_MS = START_S * 1000
        const val SOURCE_TON = "0:1111111111111111111111111111111111111111111111111111111111111111"
        const val OTHER_TON = "0:2222222222222222222222222222222222222222222222222222222222222222"
        const val JETTON_MASTER = "0:3333333333333333333333333333333333333333333333333333333333333333"
    }
}

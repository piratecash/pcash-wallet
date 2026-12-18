package cash.p.terminal.modules.balance.token

import cash.p.terminal.entities.transactionrecords.PendingTransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.modules.transactions.HistoricalRateKey
import cash.p.terminal.modules.transactions.TransactionItem
import cash.p.terminal.modules.transactions.TransactionsRateRepository
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.entities.CurrencyValue
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import java.math.BigDecimal

/**
 * Shared helpers for [TokenTransactionsService] unit tests: a relaxed [TransactionRecord] mock
 * and a polling wait, reused by [TokenTransactionsServiceServiceVersionTest] and
 * [TokenTransactionsServiceSearchTest] to avoid duplicating the same setup in both files.
 */
internal fun mockRecord(uid: String, source: TransactionSource) =
    mockk<TransactionRecord>(relaxed = true) {
        every { this@mockk.uid } returns uid
        every { this@mockk.source } returns source
        every { mainValue } returns null
    }

/** Both list services keep a row's currency value only while its coin, amount and date are unchanged. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class RecordValueScenario(private val rateRepository: TransactionsRateRepository) {
    private val source = mockk<TransactionSource>(relaxed = true)
    private val rateFlow = MutableSharedFlow<Pair<HistoricalRateKey, CurrencyValue>>()
    private val btcRate = key("bitcoin")
    private val ethRate = key("ethereum")

    init {
        every { rateRepository.historicalRateFlow } returns rateFlow
        every { rateRepository.getHistoricalRate(any()) } returns null
        every { rateRepository.getHistoricalRate(btcRate) } returns usd("100")
    }

    suspend fun verify(
        scope: TestScope,
        items: StateFlow<List<TransactionItem>>,
        emit: suspend (TransactionRecord) -> Unit,
    ) {
        assertEquals(usd("100"), items.valueAfter(scope, emit, record("bitcoin", "1")))

        every { rateRepository.getHistoricalRate(btcRate) } returns null
        assertEquals(usd("100"), items.valueAfter(scope, emit, record("bitcoin", "1")))

        every { rateRepository.getHistoricalRate(btcRate) } returns usd("100")
        assertEquals(usd("200"), items.valueAfter(scope, emit, record("bitcoin", "2")))

        assertNull(items.valueAfter(scope, emit, record("ethereum", "2")))
        verify(exactly = 1) { rateRepository.fetchHistoricalRate(ethRate) }

        rateFlow.emit(ethRate to usd("10"))
        scope.advanceUntilIdle()
        assertEquals(usd("20"), items.value.single().currencyValue)
        verify(exactly = 0) { rateRepository.fetchHistoricalRate(btcRate) }

        val correctedRate = ethRate.copy(timestamp = TIMESTAMP + 1)
        assertNull(items.valueAfter(scope, emit, record("ethereum", "2", correctedRate.timestamp)))
        verify(exactly = 1) { rateRepository.fetchHistoricalRate(correctedRate) }
    }

    private suspend fun StateFlow<List<TransactionItem>>.valueAfter(
        scope: TestScope,
        emit: suspend (TransactionRecord) -> Unit,
        record: TransactionRecord,
    ): CurrencyValue? {
        emit(record)
        scope.advanceUntilIdle()
        return value.single().also { assertEquals(true, it.record === record) }.currencyValue
    }

    private fun key(coinUid: String) = HistoricalRateKey(coinUid, TIMESTAMP)

    private fun usd(amount: String) = CurrencyValue(Currency("USD", "$", 2), BigDecimal(amount))

    private fun record(coinUid: String, amount: String, timestamp: Long = TIMESTAMP): TransactionRecord {
        val token = Token(
            coin = Coin(coinUid, coinUid, coinUid),
            blockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null),
            type = TokenType.Native,
            decimals = 8,
        )
        // A mock is never equal to another mock, and the services match records by equality.
        return PendingTransactionRecord(
            uid = "rescanned",
            transactionHash = "hash",
            timestamp = timestamp,
            source = source,
            token = token,
            amount = BigDecimal(amount).negate(), // The record shows it as spent.
            toAddress = "to",
            fromAddress = "from",
            expiresAt = TIMESTAMP,
            memo = null,
        )
    }

    private companion object {
        const val TIMESTAMP = 1_700_000_000L
    }
}

internal fun waitUntil(timeoutMs: Long = 5_000, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!condition() && System.currentTimeMillis() < deadline) {
        Thread.sleep(10)
    }
}

package cash.p.terminal.modules.send.tron

import cash.p.terminal.core.ISendTronAdapter
import cash.p.terminal.wallet.Token
import io.horizontalsystems.tronkit.TronKit.TransactionError
import io.horizontalsystems.tronkit.models.Address
import io.horizontalsystems.tronkit.network.CreatedTransaction
import io.horizontalsystems.tronkit.network.RawData
import io.horizontalsystems.tronkit.transaction.Fee
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class SendTronFeeServiceTest {

    private val activated = Address.fromBase58("TLa2f6VPqDgRE67v1736s7bJ8Ray5wYjU7")
    private val unactivated = Address.fromHex("410a38028ed6146aa29c687c052b233131468b6635")
    private val pendingEstimate = CompletableDeferred<List<Fee>>()
    private val adapter = mockk<ISendTronAdapter> {
        coEvery { estimateFee(any<BigDecimal>(), activated) } returns
            listOf(Fee.Bandwidth(points = 269, price = 1_000, source = Fee.Bandwidth.Source.Free))
        coEvery { estimateFee(any<BigDecimal>(), unactivated) } coAnswers { pendingEstimate.await() }
    }
    private val createdTransaction = CreatedTransaction(
        visible = false,
        txID = "hash",
        raw_data = RawData(emptyList(), "0000", "00000000", 1, 1, fee_limit = SIGNED_FEE_LIMIT),
        raw_data_hex = "00",
        Error = null,
    )
    private val service = SendTronFeeService(adapter, mockk<Token> { every { decimals } returns 6 })

    @Test
    fun setTronAddress_newRecipientWhileEstimating_previousFeeIsNotPublished() = runBlocking {
        service.setAmount(BigDecimal.TEN)
        service.setTronAddress(activated)

        val estimating = async { service.setTronAddress(unactivated) }
        val published = withTimeout(TIMEOUT_MS) { service.stateFlow.first { it.fee == null } }
        pendingEstimate.complete(emptyList())
        estimating.await()

        assertNull(published.breakdown)
    }

    @Test
    fun setTronAddress_olderEstimateFinishesLast_keepsNewRecipientFee() = runBlocking {
        val olderEstimate = CompletableDeferred<List<Fee>>()
        coEvery { adapter.estimateFee(any<BigDecimal>(), unactivated) } coAnswers { olderEstimate.await() }
        service.setTronAddress(unactivated)

        val older = async(start = CoroutineStart.UNDISPATCHED) { service.setAmount(BigDecimal.ONE) }
        service.setTronAddress(activated)
        olderEstimate.complete(listOf(Fee.AccountActivation(1_000_000)))
        older.await()

        assertEquals(BigDecimal.ZERO, service.stateFlow.value.fee?.stripTrailingZeros())
        assertNull(service.stateFlow.value.breakdown?.activationFee)
    }

    @Test
    fun setCreatedTransaction_memoEstimated_totalMatchesKitFeesAndKeepsSignedFeeLimit() = runBlocking {
        val fees = listOf(
            Fee.Energy(required = 64_895, price = 100),
            Fee.Bandwidth(points = 345, price = 1_000),
            MEMO_FEE,
        )
        coEvery { adapter.estimateFee(createdTransaction) } returns fees

        service.setCreatedTransaction(createdTransaction)

        val state = service.stateFlow.value
        assertAmount(fees.sumOf { it.feeInSuns }.toBigDecimal().movePointLeft(6), state.fee)
        assertAmount(BigDecimal("1.5"), state.breakdown?.memoFee)
        assertEquals(SIGNED_FEE_LIMIT, state.feeLimit)
    }

    @Test
    fun setCreatedTransaction_memoWithoutSelector_addsMemoFeeToFeeLimit() = runBlocking {
        stubNoSelector(createdTransaction, memoFee = MEMO_FEE)

        service.setCreatedTransaction(createdTransaction)

        val state = service.stateFlow.value
        assertAmount(BigDecimal("4.5"), state.fee)
        assertAmount(BigDecimal("4.5"), state.breakdown?.totalFee)
        assertAmount(BigDecimal("1.5"), state.breakdown?.memoFee)
        assertEquals(SIGNED_FEE_LIMIT, state.feeLimit)
    }

    @Test
    fun setCreatedTransaction_noMemoWithoutSelector_showsFeeLimitWithoutBreakdown() = runBlocking {
        stubNoSelector(createdTransaction, memoFee = null)

        service.setCreatedTransaction(createdTransaction)

        val state = service.stateFlow.value
        assertAmount(BigDecimal("3"), state.fee)
        assertNull(state.breakdown)
        assertEquals(SIGNED_FEE_LIMIT, state.feeLimit)
    }

    @Test
    fun setCreatedTransaction_memoWithoutFeeLimit_feeStaysUnknown() = runBlocking {
        val transaction = createdTransaction.copy(raw_data = createdTransaction.raw_data.copy(fee_limit = null))
        stubNoSelector(transaction, memoFee = MEMO_FEE)

        service.setCreatedTransaction(transaction)

        assertNull(service.stateFlow.value.fee)
    }

    @Test
    fun setCreatedTransaction_olderEstimateFailsLate_newTransactionKeepsItsOwnFee() = runBlocking {
        val newer = createdTransaction.copy(txID = "newer")
        val olderEstimate = CompletableDeferred<List<Fee>>()
        val newerEstimate = CompletableDeferred<List<Fee>>()
        coEvery { adapter.estimateFee(createdTransaction) } coAnswers { olderEstimate.await() }
        coEvery { adapter.estimateFee(newer) } coAnswers { newerEstimate.await() }
        every { adapter.memoFee(createdTransaction) } returns MEMO_FEE
        every { adapter.memoFee(newer) } returns null

        val settingOlder = async(start = CoroutineStart.UNDISPATCHED) {
            service.setCreatedTransaction(createdTransaction)
        }
        val settingNewer = async(start = CoroutineStart.UNDISPATCHED) { service.setCreatedTransaction(newer) }
        olderEstimate.completeExceptionally(TransactionError.NoFunctionSelector(mockk(relaxed = true)))
        settingOlder.await()
        newerEstimate.completeExceptionally(TransactionError.NoFunctionSelector(mockk(relaxed = true)))
        settingNewer.await()

        assertAmount(BigDecimal("3"), service.stateFlow.value.fee)
        assertNull(service.stateFlow.value.breakdown)
    }

    private fun stubNoSelector(transaction: CreatedTransaction, memoFee: Fee.Memo?) {
        coEvery { adapter.estimateFee(transaction) } throws TransactionError.NoFunctionSelector(mockk(relaxed = true))
        every { adapter.memoFee(transaction) } returns memoFee
    }

    private fun assertAmount(expected: BigDecimal, actual: BigDecimal?) {
        assertEquals(0, expected.compareTo(actual))
    }

    private companion object {
        const val SIGNED_FEE_LIMIT = 3_000_000L
        val MEMO_FEE = Fee.Memo(1_500_000)
        const val TIMEOUT_MS = 10_000L
    }
}

package cash.p.terminal.core.adapters

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.data.repository.EvmTransactionRepository
import io.horizontalsystems.ethereumkit.api.models.AccountState
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.reactivex.processors.PublishProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger

@OptIn(ExperimentalCoroutinesApi::class)
class EvmAdapterFeeTest {

    private val defaultScheduler = TestCoroutineScheduler()
    private val ioScheduler = TestCoroutineScheduler()
    private val accountStates = PublishProcessor.create<AccountState>()
    private val repository = mockk<EvmTransactionRepository>(relaxed = true) {
        every { accountStateFlowable } returns accountStates
    }
    private val adapter = StandardTestDispatcher(defaultScheduler).let { default ->
        EvmAdapter(
            evmTransactionRepository = repository,
            coinManager = mockk(relaxed = true),
            dispatcherProvider = TestDispatcherProvider(
                dispatcher = default,
                applicationScope = CoroutineScope(default),
                io = StandardTestDispatcher(ioScheduler),
            ),
        )
    }

    @After
    fun tearDown() {
        adapter.stop()
    }

    @Test
    fun resumeNetwork_feeEstimates_runOnIoDispatcherOnly() {
        givenEstimatedFee(coins = 1)
        adapter.resumeNetwork()

        defaultScheduler.advanceUntilIdle()
        assertEquals(BigDecimal.ZERO, adapter.fee.value)
        ioScheduler.advanceUntilIdle()
        assertEquals(BigDecimal.ONE, adapter.fee.value)

        givenEstimatedFee(coins = 2)
        accountStates.onNext(AccountState(balance = BigInteger.TEN, nonce = 1))

        defaultScheduler.advanceUntilIdle()
        assertEquals(BigDecimal.ONE, adapter.fee.value)
        ioScheduler.advanceUntilIdle()
        assertEquals(BigDecimal(2), adapter.fee.value)
    }

    private fun givenEstimatedFee(coins: Long) {
        coEvery { repository.estimateNativeTransferFee() } returns
            BigInteger.valueOf(coins) * BigInteger.TEN.pow(EvmAdapter.decimal)
    }
}

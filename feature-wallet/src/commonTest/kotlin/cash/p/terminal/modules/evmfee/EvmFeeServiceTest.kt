package cash.p.terminal.modules.evmfee

import cash.p.terminal.ui_compose.entities.DataState
import io.horizontalsystems.ethereumkit.api.models.AccountState
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.GasPrice
import io.horizontalsystems.ethereumkit.models.TransactionData
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.reactivex.Single
import io.reactivex.SingleEmitter
import io.reactivex.subjects.SingleSubject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.math.BigInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class EvmFeeServiceTest {

    private val evmKit = mockk<EthereumKit>()
    private val gasDataService = mockk<EvmCommonGasDataService>()
    private val gasPrice = GasPrice.Legacy(1)
    private val gasPriceService = TestGasPriceService(gasPriceState(gasPrice))
    private val dataA = TransactionData(Address(ADDRESS_A), BigInteger.ONE, byteArrayOf())
    private val dataB = TransactionData(Address(ADDRESS_B), BigInteger.ONE, byteArrayOf())
    private val estimateA = PendingEstimate()
    private val estimateB = SingleSubject.create<GasData>()
    private val service = EvmFeeService(evmKit, gasPriceService, gasDataService, dataA)

    @Before
    fun setUp() {
        every { evmKit.accountState } returns AccountState(BALANCE, 0)
        every { gasDataService.estimatedGasDataAsync(any(), dataA, any(), any()) } returns estimateA.single
        every { gasDataService.estimatedGasDataAsync(any(), dataB, any(), any()) } returns estimateB
    }

    @After
    fun tearDown() {
        service.clear()
    }

    @Test
    fun setTransactionData_newEstimatePending_invalidatesPreviousTransaction() = runBlocking {
        startWithSendableA()

        service.setTransactionData(dataB)

        assertEquals(DataState.Loading, service.transactionStatusFlow.replayCache.last())
    }

    @Test
    fun setTransactionData_newEstimateCompletes_emitsTransactionForNewData() = runBlocking {
        startWithSendableA()

        service.setTransactionData(dataB)
        estimateB.onSuccess(gasData())

        awaitSendableTransactionFor(dataB)
    }

    @Test
    fun setTransactionData_staleEstimateCompletesAfterReplacement_keepsNewState() = runBlocking {
        service.start()
        estimateA.awaitSubscribed()
        service.setTransactionData(dataB)

        estimateA.complete(gasData())

        assertEquals(DataState.Loading, service.transactionStatusFlow.replayCache.lastOrNull())

        estimateB.onSuccess(gasData())

        awaitSendableTransactionFor(dataB)
    }

    @Test
    fun gasPriceChanged_newEstimatePending_invalidatesPreviousTransaction() = runBlocking {
        startWithSendableA()
        every { gasDataService.estimatedGasDataAsync(any(), dataA, any(), any()) } returns SingleSubject.create()

        gasPriceService.update(gasPriceState(GasPrice.Legacy(2)))

        val status = withTimeoutOrNull(TIMEOUT_MS) {
            service.transactionStatusFlow.first { it == DataState.Loading }
        }
        assertEquals(DataState.Loading, status)
    }

    @Test
    fun gasPriceLoading_estimatePending_cancelsEstimate() = runBlocking {
        service.start()
        estimateA.awaitSubscribed()

        gasPriceService.update(DataState.Loading)

        assertTrue(estimateA.disposed.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))
    }

    @Test
    fun setTransactionData_maxSend_estimatedForKeepsRequestedInstance() = runBlocking {
        val maxData = TransactionData(Address(ADDRESS_B), BALANCE, byteArrayOf())
        every { gasDataService.estimatedGasDataAsync(any(), maxData, any(), any()) } returns Single.just(gasData())
        service.start()

        service.setTransactionData(maxData)

        val transaction = withTimeout(TIMEOUT_MS) {
            service.transactionStatusFlow.first { it.dataOrNull?.estimatedFor === maxData }
        }.dataOrNull
        assertEquals(BALANCE - BigInteger.valueOf(GAS_LIMIT), transaction?.transactionData?.value)
        assertEquals(emptyList<Throwable>(), transaction?.errors)
    }

    @Test
    fun setTransactionData_previousEstimateBlocksItsThread_invalidatesWithoutWaiting() = runBlocking {
        val subscribed = CountDownLatch(1)
        val release = CountDownLatch(1)
        every { gasDataService.estimatedGasDataAsync(any(), dataA, any(), any()) } returns Single.fromCallable {
            subscribed.countDown()
            release.await()
            gasData()
        }
        service.start()
        assertTrue(subscribed.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))

        val statusAfterReturn = withTimeoutOrNull(TIMEOUT_MS) {
            service.setTransactionData(dataB)
            service.transactionStatusFlow.replayCache.last()
        }
        release.countDown()

        assertEquals(DataState.Loading, statusAfterReturn)
    }

    @Test
    fun retry_estimateFailed_emitsLoadingThenSuccess() = runBlocking {
        val retriedEstimate = PendingEstimate()
        every { gasDataService.estimatedGasDataAsync(any(), dataA, any(), any()) } returnsMany listOf(
            Single.error(IOException("timeout")),
            retriedEstimate.single
        )
        service.start()
        withTimeout(TIMEOUT_MS) { service.transactionStatusFlow.first { it is DataState.Error } }

        service.retry()

        assertEquals(DataState.Loading, service.transactionStatusFlow.replayCache.last())
        retriedEstimate.complete(gasData())
        awaitSendableTransactionFor(dataA)
    }

    @Test
    fun retry_gasPriceFailed_retriesGasPriceOnly() = runBlocking {
        gasPriceService.update(DataState.Error(IOException("timeout")))
        service.start()
        withTimeout(TIMEOUT_MS) { service.transactionStatusFlow.first { it is DataState.Error } }

        service.retry()

        assertEquals(1, gasPriceService.retryCount)
        verify(exactly = 0) { gasDataService.estimatedGasDataAsync(any(), any(), any(), any()) }
    }

    private suspend fun startWithSendableA() {
        service.start()
        estimateA.complete(gasData())
        awaitSendableTransactionFor(dataA)
    }

    private suspend fun awaitSendableTransactionFor(data: TransactionData) {
        withTimeout(TIMEOUT_MS) {
            service.transactionStatusFlow.first {
                val transaction = it.dataOrNull
                transaction?.estimatedFor === data &&
                    transaction.transactionData == data &&
                    transaction.errors.isEmpty()
            }
        }
    }

    private fun gasPriceState(gasPrice: GasPrice) = DataState.Success(
        GasPriceInfo(gasPrice, gasPrice, default = true, warnings = emptyList(), errors = emptyList())
    )

    private fun gasData() = GasData(gasLimit = GAS_LIMIT, gasPrice = gasPrice)

    private class TestGasPriceService(private var state: DataState<GasPriceInfo>) : IEvmGasPriceService() {
        override fun createState() = state
        override fun setRecommended() = Unit
        override fun start() = Unit

        var retryCount = 0
            private set

        override fun retry() {
            retryCount++
        }

        fun update(state: DataState<GasPriceInfo>) {
            this.state = state
            emitState()
        }
    }

    // Unlike a subject, reports both its subscription and its disposal.
    private class PendingEstimate {
        private val subscribed = CountDownLatch(1)
        val disposed = CountDownLatch(1)

        @Volatile
        private var emitter: SingleEmitter<GasData>? = null
        val single: Single<GasData> = Single.create { newEmitter ->
            newEmitter.setCancellable { disposed.countDown() }
            emitter = newEmitter
            subscribed.countDown()
        }

        fun awaitSubscribed() = assertTrue(subscribed.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))

        fun complete(gasData: GasData) {
            awaitSubscribed()
            checkNotNull(emitter).onSuccess(gasData)
        }
    }

    private companion object {
        const val ADDRESS_A = "0x1111111111111111111111111111111111111111"
        const val ADDRESS_B = "0x2222222222222222222222222222222222222222"
        const val GAS_LIMIT = 21_000L
        const val TIMEOUT_MS = 5_000L
        val BALANCE: BigInteger = BigInteger.TEN.pow(18)
    }
}

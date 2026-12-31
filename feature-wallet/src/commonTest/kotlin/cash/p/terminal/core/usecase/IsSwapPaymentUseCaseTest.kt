package cash.p.terminal.core.usecase

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.adapters.BitcoinReplacementRegistry
import cash.p.terminal.core.storage.PendingMultiSwapStorage
import cash.p.terminal.entities.PendingMultiSwap
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.modules.transactions.SwapProviderRecordResolver
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IsSwapPaymentUseCaseTest {

    private val record = mockk<BitcoinTransactionRecord> {
        every { uid } returns UID
        every { transactionHash } returns HASH
        every { blockchainType } returns BlockchainType.Bitcoin
        every { source } returns mockk { every { account.id } returns ACCOUNT_ID }
    }
    private val resolver = mockk<SwapProviderRecordResolver> { every { find(record) } returns null }
    private val multiSwapStorage = mockk<PendingMultiSwapStorage> {
        coEvery { getAllOnceByAccountId(ACCOUNT_ID) } returns listOf(multiSwap(leg1TransactionId = "another"))
    }
    private val registry = mockk<BitcoinReplacementRegistry> {
        every { chainOf(ACCOUNT_ID, BlockchainType.Bitcoin.uid, HASH) } returns null
    }
    private val isSwapPayment = IsSwapPaymentUseCase(
        resolver,
        multiSwapStorage,
        registry,
        UnconfinedTestDispatcher().let { TestDispatcherProvider(it, TestScope(it)) },
    )

    @Test
    fun invoke_ordinaryTransfer_returnsFalse() = runTest {
        assertFalse(isSwapPayment(record))
    }

    @Test
    fun invoke_providerSwapFound_returnsTrue() = runTest {
        every { resolver.find(record) } returns mockk()

        assertTrue(isSwapPayment(record))
    }

    @Test
    fun invoke_anyLegOfMultiSwap_returnsTrue() = runTest {
        listOf(
            multiSwap(leg1TransactionId = UID),
            multiSwap(leg1InfoRecordUid = UID),
            multiSwap(leg2TransactionId = UID),
        ).forEach { swap ->
            coEvery { multiSwapStorage.getAllOnceByAccountId(ACCOUNT_ID) } returns listOf(swap)

            assertTrue(isSwapPayment(record))
        }
    }

    @Test
    fun invoke_multiSwapOnReplacedTransaction_returnsTrue() = runTest {
        every { registry.chainOf(ACCOUNT_ID, BlockchainType.Bitcoin.uid, HASH) } returns mockk {
            every { uids } returns setOf("replaced", UID)
        }
        coEvery { multiSwapStorage.getAllOnceByAccountId(ACCOUNT_ID) } returns
            listOf(multiSwap(leg1TransactionId = "replaced"))

        assertTrue(isSwapPayment(record))
    }

    @Test
    fun invoke_lookupFails_returnsTrue() = runTest {
        coEvery { multiSwapStorage.getAllOnceByAccountId(ACCOUNT_ID) } throws IllegalStateException()

        assertTrue(isSwapPayment(record))
    }

    private fun multiSwap(
        leg1TransactionId: String? = null,
        leg1InfoRecordUid: String? = null,
        leg2TransactionId: String? = null,
    ) = mockk<PendingMultiSwap> {
        every { this@mockk.leg1TransactionId } returns leg1TransactionId
        every { this@mockk.leg1InfoRecordUid } returns leg1InfoRecordUid
        every { this@mockk.leg2TransactionId } returns leg2TransactionId
    }

    private companion object {
        const val UID = "uid"
        const val HASH = "hash"
        const val ACCOUNT_ID = "account"
    }
}

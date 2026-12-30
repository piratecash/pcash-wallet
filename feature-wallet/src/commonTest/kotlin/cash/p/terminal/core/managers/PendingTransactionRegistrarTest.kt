package cash.p.terminal.core.managers

import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.entities.PendingTransactionDraft
import cash.p.terminal.entities.PendingTransactionEntity
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PendingTransactionRegistrarTest {

    private val repository = mockk<PendingTransactionRepository>(relaxed = true)
    private val registrar = PendingTransactionRegistrarImpl(
        repository = repository,
        pendingBalanceCalculator = mockk(relaxed = true),
        locallyCreatedTransactionRepository = mockk(relaxed = true),
    )
    private val draft = mockk<PendingTransactionDraft> { every { id } returns "draft-id" }
    private val maybeSent = TransactionMaybeSentException("tx-hash", nodeAnswer = null, cause = null)

    @Test
    fun updateTxId_parentCancelled_updatesPendingAndMarksCreated() = runTest {
        val entity = pendingTransactionEntity()
        val repository = mockk<PendingTransactionRepository> {
            coEvery { updateTxId("draft-id", "tx-hash") } returns entity
        }
        val locallyCreatedTransactionRepository = mockk<LocallyCreatedTransactionRepository>(relaxed = true)
        val registrar = PendingTransactionRegistrarImpl(
            repository = repository,
            pendingBalanceCalculator = mockk(relaxed = true),
            locallyCreatedTransactionRepository = locallyCreatedTransactionRepository,
        )

        launch {
            coroutineContext[Job]?.cancel()
            registrar.updateTxId("draft-id", "tx-hash")
        }
        advanceUntilIdle()

        coVerify { repository.updateTxId("draft-id", "tx-hash") }
        coVerify { locallyCreatedTransactionRepository.markCreated(entity, "tx-hash") }
    }

    @Test
    fun settleFailed_unknownOutcome_keepsTheRowWithItsHash() = runTest {
        registrar.settleFailed("draft-id", maybeSent)

        coVerify { repository.updateTxId("draft-id", "tx-hash") }
        coVerify(exactly = 0) { repository.deleteById(any()) }
    }

    @Test
    fun settleFailed_refused_deletesTheRow() = runTest {
        registrar.settleFailed("draft-id", IllegalStateException("refused"))

        coVerify { repository.deleteById("draft-id") }
    }

    @Test
    fun settleFailed_cancelled_leavesTheRowAsItIs() = runTest {
        registrar.settleFailed("draft-id", CancellationException("left the screen"))

        coVerify(exactly = 0) { repository.deleteById(any()) }
        coVerify(exactly = 0) { repository.updateTxId(any(), any()) }
    }

    @Test
    fun settleFailed_storageFails_doesNotThrow() = runTest {
        coEvery { repository.updateTxId(any(), any()) } throws IOException("disk full")
        coEvery { repository.deleteById(any()) } throws IOException("disk full")

        registrar.settleFailed("draft-id", maybeSent)
        registrar.settleFailed("draft-id", IllegalStateException("refused"))

        coVerify { repository.updateTxId("draft-id", "tx-hash") }
        coVerify { repository.deleteById("draft-id") }
    }

    @Test
    fun broadcasting_storageFailsAfterBroadcast_returnsTheHash() = runTest {
        coEvery { repository.updateTxId(any(), any()) } throws IOException("disk full")

        assertEquals("tx-hash", registrar.broadcasting(draft) { "tx-hash" })
    }

    @Test
    fun broadcasting_unknownOutcome_keepsTheRowWithItsHashAndRethrows() = runTest {
        val thrown = assertFailsWith<TransactionMaybeSentException> {
            registrar.broadcasting(draft) { throw maybeSent }
        }

        assertSame(maybeSent, thrown)
        coVerify { repository.updateTxId("draft-id", "tx-hash") }
        coVerify(exactly = 0) { repository.deleteById(any()) }
    }

    private fun pendingTransactionEntity() = PendingTransactionEntity(
        id = "draft-id",
        walletId = "account-id",
        coinUid = "bitcoin",
        blockchainTypeUid = "bitcoin",
        tokenTypeId = "native",
        meta = null,
        amountAtomic = "1",
        feeAtomic = null,
        sdkBalanceAtCreationAtomic = "10",
        fromAddress = "from",
        toAddress = "to",
        txHash = "tx-hash",
        nonce = null,
        memo = null,
        createdAt = 1_000,
        expiresAt = 2_000,
    )
}

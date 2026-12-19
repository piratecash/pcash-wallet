package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.storage.AccountDaos
import cash.p.terminal.core.storage.EmergencyTransferDao
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.entities.EmergencyTransfer
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.EmergencyTransferWithDetails
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Desktop keeps one store per account: each destination's transfers sit in a different store. */
class EmergencyTransferStorageTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val daoA = mockk<EmergencyTransferDao>(relaxed = true) {
        every { observeByAccountId(any()) } returns flowOf(emptyList())
    }
    private val daoB = mockk<EmergencyTransferDao>(relaxed = true) {
        every { observeByAccountId(any()) } returns flowOf(emptyList())
    }
    private val storeA = mockk<AccountDaos> { every { emergencyTransferDao() } returns daoA }
    private val storeB = mockk<AccountDaos> { every { emergencyTransferDao() } returns daoB }
    private val router = mockk<StorageRouter> {
        every { account(DEST_A) } returns storeA
        every { account(DEST_B) } returns storeB
        every { account(HIDDEN) } returns null
        every { accounts } returns listOf(storeA, storeB)
        every { accountStores } returns flowOf(listOf(storeA, storeB))
    }
    private val storage =
        EmergencyTransferStorage(router, TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)))

    @Test
    fun transfersFromSource_transfersInTwoStores_returnsBoth() = runTest(dispatcher) {
        val first = details("t1", DEST_A)
        val second = details("t2", DEST_B)
        coEvery { daoA.getBySourceAccountId(SOURCE) } returns listOf(first)
        coEvery { daoB.getBySourceAccountId(SOURCE) } returns listOf(second)

        assertEquals(listOf(first, second), storage.transfersFromSource(SOURCE))
    }

    @Test
    fun unfinishedTransfers_transfersInTwoStores_returnsBoth() = runTest(dispatcher) {
        val first = details("t1", DEST_A)
        val second = details("t2", DEST_B)
        coEvery { daoA.getUnfinished() } returns listOf(first)
        coEvery { daoB.getUnfinished() } returns listOf(second)

        assertEquals(listOf(first, second), storage.unfinishedTransfers())
    }

    @Test
    fun insert_destinationB_writesOnlyToStoreOfB() = runTest(dispatcher) {
        val transfer = transfer("t1", DEST_B)

        storage.insert(transfer, emptyList())

        coVerify(exactly = 1) { daoB.insert(transfer, emptyList()) }
        coVerify(exactly = 0) { daoA.insert(any(), any()) }
    }

    @Test
    fun insertAttempt_destinationA_writesOnlyToStoreOfA() = runTest(dispatcher) {
        val attempt = attempt("t1")

        storage.insertAttempt(DEST_A, attempt)

        coVerify(exactly = 1) { daoA.insertAttempt(attempt) }
        coVerify(exactly = 0) { daoB.insertAttempt(any()) }
    }

    @Test
    fun observeForAccount_accountNotVisible_emitsEmpty() = runTest(dispatcher) {
        assertEquals(emptyList<EmergencyTransferWithDetails>(), storage.observeForAccount(HIDDEN).first())
    }

    @Test
    fun observeUnconfirmedDestination_waitingTransferInSecondStore_thatDestination() = runTest(dispatcher) {
        sentFrom(daoB, details("t2", DEST_B, "Unacknowledged"))

        assertEquals(DEST_B, storage.observeUnconfirmedDestination(SOURCE, setOf(DEST_A, DEST_B)).first())
    }

    @Test
    fun observeUnconfirmedDestination_waitingTransferToHiddenDestination_none() = runTest(dispatcher) {
        sentFrom(daoB, details("t2", DEST_B, "Sent"))

        assertNull(storage.observeUnconfirmedDestination(SOURCE, setOf(DEST_A)).first())
    }

    @Test
    fun observeUnconfirmedDestination_onlyConfirmedAndNotSent_none() = runTest(dispatcher) {
        sentFrom(daoA, details("t1", DEST_A, "Confirmed"), details("t3", DEST_A, "NotConfirmed"))

        assertNull(storage.observeUnconfirmedDestination(SOURCE, setOf(DEST_A)).first())
    }

    @Test
    fun observeUnconfirmedDestination_engineNotFinishedBeforeFirstSend_thatDestination() = runTest(dispatcher) {
        sentFrom(daoA, details("t1", DEST_A).let { it.copy(transfer = it.transfer.copy(engineFinished = false)) })

        assertEquals(DEST_A, storage.observeUnconfirmedDestination(SOURCE, setOf(DEST_A)).first())
    }

    @Test
    fun observeUnconfirmedDestination_sendStartsWhileObserved_emitsDestination() = runTest(dispatcher) {
        val sent = MutableStateFlow(listOf(details("t1", DEST_A, "Confirmed")))
        every { daoA.observeBySourceAccountId(SOURCE) } returns sent
        every { daoB.observeBySourceAccountId(SOURCE) } returns flowOf(emptyList())
        val emitted = mutableListOf<String?>()
        backgroundScope.launch {
            storage.observeUnconfirmedDestination(SOURCE, setOf(DEST_A)).collect { emitted += it }
        }

        sent.value = listOf(details("t1", DEST_A, "Confirmed", "Sending"))

        assertEquals(listOf(null, DEST_A), emitted)
    }

    @Test
    fun observeInvolving_receivedAndSentInOtherStore_emitsBoth() = runTest(dispatcher) {
        val received = details("t1", DEST_A)
        val sent = details("t2", DEST_B)
        every { daoA.observeByAccountId(DEST_A) } returns flowOf(listOf(received))
        every { daoA.observeBySourceAccountId(DEST_A) } returns flowOf(emptyList())
        every { daoB.observeBySourceAccountId(DEST_A) } returns flowOf(listOf(sent))

        assertEquals(listOf(received, sent), storage.observeInvolving(DEST_A).first())
    }

    @Test
    fun deleteByAccountIds_transfersInTwoStores_deletesThemInTheirStores() = runTest(dispatcher) {
        every { daoA.observeByAccountId(DEST_A) } returns flowOf(listOf(details("t1", DEST_A)))
        every { daoB.observeByAccountId(DEST_B) } returns flowOf(listOf(details("t2", DEST_B)))

        storage.deleteByAccountIds(listOf(DEST_A, DEST_B))

        coVerify(exactly = 1) { daoA.delete(listOf("t1")) }
        coVerify(exactly = 1) { daoB.delete(listOf("t2")) }
    }

    private fun transfer(id: String, destination: String) = EmergencyTransfer(
        id = id,
        accountId = destination,
        sourceAccountId = SOURCE,
        createdAt = 1L,
        feeLevel = "Normal",
        engineFinished = true,
        dismissedAt = null,
    )

    private fun sentFrom(dao: EmergencyTransferDao, vararg transfers: EmergencyTransferWithDetails) {
        every { daoA.observeBySourceAccountId(SOURCE) } returns flowOf(emptyList())
        every { daoB.observeBySourceAccountId(SOURCE) } returns flowOf(emptyList())
        every { dao.observeBySourceAccountId(SOURCE) } returns flowOf(transfers.toList())
    }

    private fun details(id: String, destination: String, vararg attemptStates: String) = EmergencyTransferWithDetails(
        transfer(id, destination),
        emptyList(),
        attemptStates.map { attempt(id).copy(state = it) },
    )

    private fun attempt(transferId: String) = EmergencyTransferAttempt(
        id = "$transferId-attempt",
        transferId = transferId,
        tokenQueryId = "bitcoin|native",
        attempt = 1,
        txHashes = listOf("hash"),
        amount = null,
        fee = null,
        feeTokenQueryId = null,
        feeFiat = null,
        state = "Sending",
        reason = null,
        startedAt = 1L,
    )

    private companion object {
        const val SOURCE = "source"
        const val DEST_A = "dest-a"
        const val DEST_B = "dest-b"
        const val HIDDEN = "hidden"
    }
}

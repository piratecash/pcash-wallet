package cash.p.terminal.core.adapters.zcash

import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.modules.transactions.FilterTransactionType
import cash.p.zcash.MissingDetails
import cash.p.zcash.Transaction
import cash.p.zcash.ZcashException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.test.assertFailsWith

private const val TXID = "b7c4a1f0d3e2b5a698877665544332211ffeeddccbbaa99887766554433221100"

@OptIn(ExperimentalCoroutinesApi::class)
class ZcashAdapterPrivateDetailsTest : ZcashAdapterTestFixture() {

    @Test
    fun getTransactions_detailsLeftOut_recordSaysWhy() = runTest(dispatcher) {
        startAdapter()
        emitSessionTransactions(listOf(transaction(MissingDetails.PUBLIC_ONLY)))
        advanceUntilIdle()

        val record = adapter.getTransactions(
            from = null,
            token = null,
            limit = 10,
            transactionType = FilterTransactionType.All,
            address = null,
        ).single() as BitcoinTransactionRecord

        assertEquals(MissingDetails.PUBLIC_ONLY, record.missingDetails)
    }

    @Test
    fun fetchDetailsPublicly_answered_republishesTheHistory() = runTest(dispatcher) {
        startAdapter()

        adapter.fetchDetailsPublicly(TXID, adapter.detailsServer)

        coVerifyOrder {
            zcashWallet.fetchDetailsPublicly(DB_ACCOUNT_ID, TXID)
            session.refresh()
        }
    }

    @Test
    fun fetchDetailsPublicly_refused_reachesTheCaller() = runTest(dispatcher) {
        coEvery { zcashWallet.fetchDetailsPublicly(any(), any()) } throws ZcashException("not scanned yet")
        startAdapter()

        assertFailsWith<ZcashException> { adapter.fetchDetailsPublicly(TXID, adapter.detailsServer) }
    }

    @Test
    fun fetchDetailsPublicly_walletMovedToAnotherServer_asksNobody() = runTest(dispatcher) {
        every { session.serverUrl } returns "https://eu.zec.rocks:443"
        startAdapter()
        val agreed = adapter.detailsServer
        every { session.serverUrl } returns "https://na.zec.rocks:443"

        assertFailsWith<IllegalStateException> { adapter.fetchDetailsPublicly(TXID, agreed) }

        coVerify(exactly = 0) { zcashWallet.fetchDetailsPublicly(any(), any()) }
    }

    @Test
    fun fetchDetailsPublicly_pageClosedMeanwhile_stillRepublishesTheHistory() = runTest(dispatcher) {
        val answer = CompletableDeferred<Unit>()
        coEvery { zcashWallet.fetchDetailsPublicly(any(), any()) } coAnswers { answer.await() }
        startAdapter()
        val page = launch { adapter.fetchDetailsPublicly(TXID, adapter.detailsServer) }
        runCurrent()

        page.cancel()
        answer.complete(Unit)
        advanceUntilIdle()

        coVerifyOrder {
            zcashWallet.fetchDetailsPublicly(DB_ACCOUNT_ID, TXID)
            session.refresh()
        }
    }

    @Test
    fun detailsServer_openSession_isTheHostTheRequestGoesTo() = runTest(dispatcher) {
        startAdapter()

        val hosts = listOf("https://eu.zec.rocks:443", "https://[2001:db8::1]:443").map {
            every { session.serverUrl } returns it
            adapter.detailsServer
        }

        assertEquals(listOf("eu.zec.rocks", "[2001:db8::1]"), hosts)
    }

    private fun transaction(missingDetails: MissingDetails) = Transaction(
        id = 1,
        txid = TXID,
        height = 2_100_000,
        time = 1_700_000_000L,
        value = -10_000L,
        memo = null,
        fee = 0L,
        totalReceived = 0L,
        isChange = false,
        recipient = null,
        missingDetails = missingDetails,
    )

    private fun TestScope.startAdapter() {
        adapter = createAdapter()
        adapter.start()
        advanceUntilIdle()
    }
}

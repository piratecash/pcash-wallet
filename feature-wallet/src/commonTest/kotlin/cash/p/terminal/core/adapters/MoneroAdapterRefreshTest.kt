package cash.p.terminal.core.adapters

import cash.p.terminal.core.BroadcastRawTransactionStatus
import cash.p.terminal.core.MoneroSpendReadiness
import cash.p.terminal.core.OfflineBroadcastMetadata
import cash.p.terminal.core.OfflineMoneroSignRequest
import cash.p.terminal.core.OfflineSignRequest
import cash.p.terminal.core.managers.MoneroBalances
import cash.p.terminal.core.managers.MoneroKitWrapper
import cash.p.terminal.entities.LastBlockInfo
import cash.p.terminal.wallet.AdapterState
import com.m2049r.xmrwallet.model.TransactionInfo
import com.m2049r.xmrwallet.offline.RawMoneroBroadcastResult
import com.m2049r.xmrwallet.offline.SignedRawMoneroTransaction
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigDecimal

class MoneroAdapterRefreshTest {

    @Test
    fun refresh_requested_delegatesToMoneroKitWrapper() = runTest {
        val moneroKitWrapper = mockk<MoneroKitWrapper>(relaxed = true)
        val adapter = MoneroAdapter(moneroKitWrapper)

        adapter.refresh()

        coVerify(exactly = 1) { moneroKitWrapper.refresh() }
    }

    @Test
    fun refreshHardwareKeyImages_requested_delegatesToLiveRefresh() = runTest {
        val moneroKitWrapper = mockk<MoneroKitWrapper>(relaxed = true)
        val adapter = MoneroAdapter(moneroKitWrapper)

        adapter.refreshHardwareKeyImages()

        coVerify(exactly = 1) { moneroKitWrapper.refreshHardwareKeyImages() }
        coVerify(exactly = 0) { moneroKitWrapper.syncKeyImages() }
    }

    @Test
    fun fullWalletRecovery_requested_delegatesOnlyToLegacySync() = runTest {
        val moneroKitWrapper = mockk<MoneroKitWrapper>(relaxed = true)
        val adapter = MoneroAdapter(moneroKitWrapper)

        adapter.fullWalletRecovery()

        coVerify(exactly = 1) { moneroKitWrapper.syncKeyImages() }
        coVerify(exactly = 0) { moneroKitWrapper.refreshHardwareKeyImages() }
    }

    @Test
    fun maxSpendableBalance_lockedFunds_usesUnlockedBalance() {
        val moneroKitWrapper = mockk<MoneroKitWrapper>(relaxed = true)
        every { moneroKitWrapper.getBalances() } returns MoneroBalances(total = 10 * XMR, unlocked = 4 * XMR)
        val adapter = MoneroAdapter(moneroKitWrapper)

        assertEquals(0, BigDecimal("4").compareTo(adapter.maxSpendableBalance))
    }

    @Test
    fun lastKnownBalanceData_lockedFunds_splitsAvailableAndAwaiting() {
        val moneroKitWrapper = mockk<MoneroKitWrapper>(relaxed = true) {
            every { getBalances() } returns MoneroBalances(total = 100 * XMR, unlocked = 70 * XMR)
        }

        val adapter = MoneroAdapter(moneroKitWrapper)

        listOf(requireNotNull(adapter.lastKnownBalanceData), adapter.balanceData).forEach { balance ->
            assertEquals(0, BigDecimal("70").compareTo(balance.available))
            assertEquals(0, BigDecimal("30").compareTo(balance.timeLocked))
            assertEquals(0, BigDecimal("100").compareTo(balance.total))
        }
    }

    @Test
    fun lastKnownBalanceData_unlockedAboveTotal_clampsToTotal() {
        val moneroKitWrapper = mockk<MoneroKitWrapper>(relaxed = true) {
            every { getBalances() } returns MoneroBalances(total = 10 * XMR, unlocked = 12 * XMR)
        }

        val balance = requireNotNull(MoneroAdapter(moneroKitWrapper).lastKnownBalanceData)

        assertEquals(0, BigDecimal("10").compareTo(balance.available))
        assertEquals(0, BigDecimal.ZERO.compareTo(balance.timeLocked))
    }

    @Test
    fun unlockProgress_receiptAndNewerSend_reportsTheLaterOne() {
        val moneroKitWrapper = awaitingWallet(
            chainHeight = 1_006,
            transactions = listOf(
                transaction(blockHeight = 1_000),
                transaction(blockHeight = 1_004, direction = TransactionInfo.Direction.Direction_Out),
            ),
        )

        val progress = requireNotNull(MoneroAdapter(moneroKitWrapper).unlockProgress())

        assertEquals(2, progress.confirmations)
        assertEquals(8, progress.remainingBlocks)
        assertEquals(16, progress.minutesLeft)
    }

    @Test
    fun unlockProgress_mempoolTransaction_reportsZero() {
        val moneroKitWrapper = awaitingWallet(chainHeight = 1_006, transactions = listOf(transaction(blockHeight = 0)))

        assertEquals(0, MoneroAdapter(moneroKitWrapper).unlockProgress()?.confirmations)
    }

    @Test
    fun unlockProgress_failedTransaction_ignored() {
        val moneroKitWrapper = awaitingWallet(
            chainHeight = 1_006,
            transactions = listOf(transaction(blockHeight = 0, failed = true), transaction(blockHeight = 1_001)),
        )

        assertEquals(5, MoneroAdapter(moneroKitWrapper).unlockProgress()?.confirmations)
    }

    @Test
    fun unlockProgress_everythingConfirmed_isNull() {
        val moneroKitWrapper = awaitingWallet(chainHeight = 1_020, listOf(transaction(blockHeight = 1_000)))

        assertNull(MoneroAdapter(moneroKitWrapper).unlockProgress())
    }

    @Test
    fun unlockProgress_nothingAwaiting_isNull() {
        val moneroKitWrapper = awaitingWallet(chainHeight = 1_006, listOf(transaction(blockHeight = 1_004)))
        every { moneroKitWrapper.getBalances() } returns MoneroBalances(total = 100 * XMR, unlocked = 100 * XMR)

        assertNull(MoneroAdapter(moneroKitWrapper).unlockProgress())
    }

    private fun awaitingWallet(chainHeight: Int, transactions: List<TransactionInfo>) =
        mockk<MoneroKitWrapper>(relaxed = true) {
            every { getBalances() } returns MoneroBalances(total = 100 * XMR, unlocked = 70 * XMR)
            every { lastBlockInfoFlow } returns MutableStateFlow(LastBlockInfo(chainHeight))
            every { getTransactions() } returns transactions
        }

    private fun transaction(
        blockHeight: Long,
        failed: Boolean = false,
        direction: TransactionInfo.Direction = TransactionInfo.Direction.Direction_In,
    ) = TransactionInfo(direction.value, false, failed, 1, 1, blockHeight, "hash", 0, "", 0, 0, 0, 0, "", emptyList())

    @Test
    fun maxSpendableBalance_keyImageSyncRequired_preservesFinancialBalance() {
        val readiness = MutableStateFlow(MoneroSpendReadiness.Ready)
        val moneroKitWrapper = mockk<MoneroKitWrapper>(relaxed = true) {
            every { getBalances() } returns MoneroBalances(total = 4 * XMR, unlocked = 4 * XMR)
            every { spendReadiness } returns readiness
            every { syncState } returns MutableStateFlow(AdapterState.Synced)
        }
        val adapter = MoneroAdapter(moneroKitWrapper)
        assertEquals(0, BigDecimal("4").compareTo(adapter.maxSpendableBalance))

        readiness.value = MoneroSpendReadiness.NeedsKeyImageSync

        assertEquals(0, BigDecimal("4").compareTo(adapter.maxSpendableBalance))
        assertEquals(false, adapter.sendAllowed())
    }

    @Test
    fun lastKnownBalanceData_walletNotOpen_isNullAndBalanceDataZero() {
        val moneroKitWrapper = mockk<MoneroKitWrapper>(relaxed = true) {
            every { getBalances() } returns null
        }
        val adapter = MoneroAdapter(moneroKitWrapper)

        assertNull(adapter.lastKnownBalanceData)
        assertEquals(0, BigDecimal.ZERO.compareTo(adapter.balanceData.available))
    }

    @Test
    fun lastKnownBalanceData_walletOpen_reportsWalletBalance() {
        val moneroKitWrapper = mockk<MoneroKitWrapper>(relaxed = true) {
            every { getBalances() } returns MoneroBalances(total = 10 * XMR, unlocked = 10 * XMR)
        }
        val adapter = MoneroAdapter(moneroKitWrapper)

        assertEquals(0, BigDecimal("10").compareTo(requireNotNull(adapter.lastKnownBalanceData).available))
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun balanceUpdatedFlow_transactionRefresh_emitsAvailableBalanceUpdate() = runTest {
        val syncState = MutableStateFlow<AdapterState>(AdapterState.Synced)
        val spendReadiness = MutableStateFlow(MoneroSpendReadiness.Ready)
        val transactionUpdates = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val moneroKitWrapper = mockk<MoneroKitWrapper>(relaxed = true) {
            every { this@mockk.syncState } returns syncState
            every { this@mockk.spendReadiness } returns spendReadiness
            every { transactionsStateUpdatedFlow } returns transactionUpdates
        }
        val adapter = MoneroAdapter(moneroKitWrapper)
        val emissions = mutableListOf<Unit>()
        val collection = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            adapter.balanceUpdatedFlow.collect { emissions += Unit }
        }
        runCurrent()
        val emissionsBeforeTransactionRefresh = emissions.size

        assertTrue(transactionUpdates.tryEmit(Unit))
        runCurrent()

        assertEquals(emissionsBeforeTransactionRefresh + 1, emissions.size)
        collection.cancel()
    }

    @Test
    fun signOffline_multipleTransactionIds_usesFirstIdForDraftHash() = runTest {
        val moneroKitWrapper = mockk<MoneroKitWrapper>(relaxed = true)
        val adapter = MoneroAdapter(moneroKitWrapper)
        coEvery {
            moneroKitWrapper.createSignedRawTransaction(any(), any(), any())
        } returns SignedRawMoneroTransaction(
            raw = byteArrayOf(0, 1, 2, 3, 4, 5),
            txIds = listOf(TX_HASH.uppercase(), SECOND_TX_HASH.uppercase()),
            fee = 12_345_678_901L,
        )

        val signed = adapter.signOffline(
            OfflineMoneroSignRequest(
                amount = BigDecimal("1.2"),
                address = "xmr-address",
                memo = "memo",
            )
        )

        assertEquals("000102030405", signed.rawHex)
        assertEquals(TX_HASH, signed.txHash)
        assertEquals(BigDecimal("0.012345678901"), signed.fee)
        coVerify {
            moneroKitWrapper.createSignedRawTransaction(
                amount = BigDecimal("1.2"),
                address = "xmr-address",
                memo = "memo",
            )
        }
    }

    @Test
    fun signOffline_wrongRequest_throws() = runTest {
        val adapter = MoneroAdapter(mockk(relaxed = true))

        try {
            adapter.signOffline(object : OfflineSignRequest {})
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun broadcastRawTransaction_validEnvelope_returnsSubmitted() = runTest {
        val raw = byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9)
        val moneroKitWrapper = mockk<MoneroKitWrapper>(relaxed = true)
        val adapter = MoneroAdapter(moneroKitWrapper)
        coEvery { moneroKitWrapper.submitSignedRawTransaction(any()) } returns RawMoneroBroadcastResult.Submitted(
            TX_HASH
        )

        val result = adapter.broadcastRawTransaction("00010203040506070809")

        assertEquals(TX_HASH, result.txHash)
        assertEquals(BroadcastRawTransactionStatus.Submitted, result.status)
        coVerify {
            moneroKitWrapper.submitSignedRawTransaction(match {
                assertArrayEquals(raw, it)
                true
            })
        }
    }

    @Test
    fun broadcastRawTransaction_invalidHex_throws() = runTest {
        val moneroKitWrapper = mockk<MoneroKitWrapper>(relaxed = true)
        val adapter = MoneroAdapter(moneroKitWrapper)

        try {
            adapter.broadcastRawTransaction("deadbeef")
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
        coVerify(exactly = 0) { moneroKitWrapper.submitSignedRawTransaction(any()) }
    }

    @Test
    fun broadcastRawTransaction_metadataPresent_throws() = runTest {
        val moneroKitWrapper = mockk<MoneroKitWrapper>(relaxed = true)
        val adapter = MoneroAdapter(moneroKitWrapper)

        try {
            adapter.broadcastRawTransaction(
                rawTransactionHex = "00010203040506070809",
                metadata = OfflineBroadcastMetadata.Tron(expiration = 1L),
            )
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
        coVerify(exactly = 0) { moneroKitWrapper.submitSignedRawTransaction(any()) }
    }

    private companion object {
        const val XMR = 1_000_000_000_000L
        const val TX_HASH = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        const val SECOND_TX_HASH = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789"
    }
}

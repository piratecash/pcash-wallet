package cash.p.terminal.core.adapters.zcash

import cash.p.terminal.core.BroadcastRawTransactionStatus
import cash.p.terminal.core.OfflineBroadcastMetadata
import cash.p.terminal.core.adapters.zcash.session.ZcashOutgoing
import cash.p.terminal.core.adapters.zcash.session.ZcashSessionResult
import cash.p.terminal.core.managers.NotBroadcastException
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.broadcasting
import cash.p.terminal.entities.PendingTransactionDraft
import cash.p.zcash.BroadcastResult
import cash.p.zcash.BroadcastStatus
import cash.p.zcash.PreparedTransaction
import cash.p.zcash.TransactionPlan
import cash.p.zcash.ZcashAddressKind
import cash.p.zcash.ZcashException
import cash.p.zcash.ZcashSdk
import cash.p.zcash.addressKind
import cash.p.zcash.transactionId
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class ZcashAdapterBroadcastReservationTest : ZcashAdapterTestFixture() {

    @Test
    fun broadcastRawTransaction_validPayload_broadcastsThroughOneReservedSessionOperation() =
        runTest(dispatcher) {
            coEvery { zcashWallet.broadcast(DB_ACCOUNT_ID, any<ByteArray>(), HEIGHT, any()) } returns
                BroadcastResult(errorCode = 0, message = TX_ID)
            startAdapter()

            adapter.broadcastRawTransaction(
                RAW_HEX,
                OfflineBroadcastMetadata.Zcash(txHash = TX_ID),
            )

            coVerify(exactly = 1) {
                session.broadcastReserved(
                    match { it is ZcashOutgoing.Raw && it.transaction.contentEquals(RAW) && it.height == HEIGHT },
                )
            }
        }

    @Test
    fun broadcastRawTransaction_noMetadata_broadcastsWithTxHashDerivedFromRawBytes() =
        runTest(dispatcher) {
            stubDerivedTransactionId()
            coEvery { zcashWallet.broadcast(DB_ACCOUNT_ID, any<ByteArray>(), HEIGHT, any()) } returns
                BroadcastResult(errorCode = 0, message = TX_ID)
            startAdapter()

            adapter.broadcastRawTransaction(RAW_HEX, metadata = null)

            coVerify(exactly = 1) {
                session.broadcastReserved(
                    match { it is ZcashOutgoing.Raw && it.transaction.contentEquals(RAW) && it.height == HEIGHT },
                )
            }
        }

    /** A transaction of unknown origin spends no note of ours, so ownership must not be required. */
    @Test
    fun broadcastRawTransaction_foreignTransaction_doesNotRequireOwnInputs() =
        runTest(dispatcher) {
            coEvery { zcashWallet.broadcast(DB_ACCOUNT_ID, any<ByteArray>(), HEIGHT, any()) } returns
                BroadcastResult(errorCode = 0, message = TX_ID)
            startAdapter()

            adapter.broadcastRawTransaction(
                RAW_HEX,
                OfflineBroadcastMetadata.Zcash(txHash = TX_ID),
            )

            coVerify(exactly = 1) {
                session.broadcastReserved(match { it is ZcashOutgoing.Raw && !it.requireOwnInputs })
            }
        }

    /** The only branch where the requested hash reaches the result: on acceptance the node names it. */
    @Test
    fun broadcastRawTransaction_noMetadataAndNodeReportsAlreadyCommitted_returnsDerivedTxHash() =
        runTest(dispatcher) {
            stubDerivedTransactionId()
            coEvery { zcashWallet.broadcast(DB_ACCOUNT_ID, any<ByteArray>(), HEIGHT, any()) } returns
                BroadcastResult(errorCode = -1, message = ALREADY_COMMITTED)
            startAdapter()

            val result = adapter.broadcastRawTransaction(RAW_HEX, metadata = null)

            assertEquals(BroadcastRawTransactionStatus.AlreadyKnown, result.status)
            assertEquals(DERIVED_TX_ID, result.txHash)
        }

    @Test
    fun send_queuedAfterTheReservation_storesTheTxidOnTheDraft() = runTest(dispatcher) {
        startSendingAdapter()
        coEvery { session.broadcastReserved(any()) } returns
            ZcashSessionResult.Success(BroadcastResult(errorCode = 0, message = TX_ID, status = BroadcastStatus.QUEUED))

        val result = registrar.broadcasting(draft, BroadcastResult::message) {
            adapter.send(AMOUNT, RECIPIENT, memo = "")
        }

        assertEquals(BroadcastStatus.QUEUED, result.status)
        coVerify(exactly = 1) { registrar.updateTxId(DRAFT_ID, TX_ID) }
    }

    /** Preparing again picks the next ephemeral address, so the user is told to retry, not shown the code. */
    @Test
    fun send_texAddressTakenAtTheReservation_dropsTheDraftAsNotReady() = runTest(dispatcher) {
        startSendingAdapter()
        coEvery { session.broadcastReserved(any()) } throws
            NotBroadcastException(ZcashException("[tex:address-taken] index 3"))

        assertFailsWith<ZcashAdapter.ZcashError.TexNotReady> {
            registrar.broadcasting(draft, BroadcastResult::message) { adapter.send(AMOUNT, RECIPIENT, memo = "") }
        }
        coVerify(exactly = 1) { registrar.deleteFailed(DRAFT_ID) }
    }

    @Test
    fun send_tooLargeAtTheReservation_failsWithTransactionTooLarge() = runTest(dispatcher) {
        startSendingAdapter()
        coEvery { session.broadcastReserved(any()) } throws
            NotBroadcastException(ZcashException("[tx-too-large] 400000"))

        val failure = assertFailsWith<NotBroadcastException> { adapter.send(AMOUNT, RECIPIENT, memo = "") }

        assertEquals(ZcashAdapter.ZcashError.TransactionTooLarge, failure.cause)
    }

    @Test
    fun broadcastRawTransaction_tooLargeAtTheReservation_failsWithRawTransactionTooLarge() = runTest(dispatcher) {
        stubDerivedTransactionId()
        startAdapter()
        coEvery { session.broadcastReserved(any()) } throws
            NotBroadcastException(ZcashException("[tx-too-large] 400000"))

        val failure = assertFailsWith<NotBroadcastException> {
            adapter.broadcastRawTransaction(RAW_HEX, metadata = null)
        }

        assertEquals(ZcashAdapter.ZcashError.RawTransactionTooLarge, failure.cause)
    }

    private val registrar = mockk<PendingTransactionRegistrar>(relaxed = true) {
        coEvery { register(any()) } returns DRAFT_ID
    }
    private val draft = mockk<PendingTransactionDraft>(relaxed = true)

    private fun TestScope.startSendingAdapter() {
        every { ZcashSdk.addressKind(any(), any()) } returns ZcashAddressKind.SAPLING
        coEvery { zcashWallet.prepare(any(), any(), any()) } returns PREPARED
        coEvery { zcashWallet.plan(any()) } returns TransactionPlan(
            height = HEIGHT,
            inputs = emptyList(),
            outputs = emptyList(),
            fee = 10_000L,
            canSign = true,
            canBroadcast = true,
        )
        adapter = createAdapter(signer = ZcashTransactionSigner { _, _, transaction -> transaction })
        adapter.start()
        advanceUntilIdle()
    }

    /** Uppercase proves the derived id is canonicalized the same way the signer's is. */
    private fun stubDerivedTransactionId() {
        coEvery {
            ZcashSdk.transactionId(match { it.contentEquals(RAW) })
        } returns DERIVED_TX_ID.uppercase()
    }

    private fun TestScope.startAdapter() {
        coEvery { zcashWallet.latestHeight() } returns HEIGHT
        adapter = createAdapter()
        adapter.start()
        advanceUntilIdle()
    }

    private companion object {
        const val HEIGHT = 3_428_200
        const val RAW_HEX = "deadbeef000102030405"
        val RAW = byteArrayOf(
            0xde.toByte(),
            0xad.toByte(),
            0xbe.toByte(),
            0xef.toByte(),
            0,
            1,
            2,
            3,
            4,
            5,
        )
        const val TX_ID =
            "b7c4a1f0d3e2b5a698877665544332211ffeeddccbbaa99887766554433221100"
        const val DRAFT_ID = "draft"
        const val RECIPIENT = "zs1recipient"
        val AMOUNT = BigDecimal("0.001")
        val PREPARED = PreparedTransaction(byteArrayOf(7))
        const val DERIVED_TX_ID =
            "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff"
        const val ALREADY_COMMITTED =
            "any transaction with the same effects will be rejected from the mempool " +
                "until a chain reset: transaction was committed to the best chain"
    }
}

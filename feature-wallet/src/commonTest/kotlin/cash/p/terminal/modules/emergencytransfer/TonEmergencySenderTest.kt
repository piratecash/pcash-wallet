package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.ISendTonAdapter
import cash.p.terminal.core.TonFeeEstimate
import cash.p.terminal.core.adapters.JettonAdapter
import cash.p.terminal.core.adapters.TonAdapter
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.entities.EmergencyTransfer
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.EmergencyTransferWithDetails
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.tokenQueryId
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.tonkit.core.TonKit
import io.horizontalsystems.tonkit.models.SignedTonMessage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.math.BigDecimal
import kotlin.time.Clock

class TonEmergencySenderTest {

    private val account = testAccount("source")
    private val ton = testToken(BlockchainType.Ton, code = "TON", decimals = 9)
    private val jetton = testToken(BlockchainType.Ton, TokenType.Jetton(DESTINATION), "USDT", decimals = 6)
    private val tonWallet = testWallet(ton, account)
    private val jettonWallet = testWallet(jetton, account)
    private val tonKit = mockk<TonKit>(relaxed = true) { coEvery { getAccountSeqno() } returnsMany listOf(7, 8) }
    private val tonAdapter = mockk<TonAdapter>(relaxed = true) {
        every { balanceState } returns AdapterState.Synced
        every { balanceData } returns BalanceData(BigDecimal("10"))
        every { maxSpendableBalance } returns BigDecimal("9.99")
        coEvery { estimateFee(any(), any(), any(), any()) } returns
            TonFeeEstimate(fee = BigDecimal("0.01"), requiredTon = BigDecimal("0.01"))
        every { tonKit } returns this@TonEmergencySenderTest.tonKit
        coEvery { sign(any(), any(), any(), any(), any()) } returns SIGNED
    }
    private val jettonAdapter = mockk<JettonAdapter>(relaxed = true) {
        every { balanceState } returns AdapterState.Synced
        every { balanceData } returns BalanceData(BigDecimal("50"))
        every { nativeBalanceData } returns BalanceData(BigDecimal("0.1"))
        coEvery { estimateFee(any(), any(), any(), any()) } returns
            TonFeeEstimate(fee = BigDecimal("0.01"), requiredTon = BigDecimal("0.06"))
    }
    private val adapterManager = mockk<IAdapterManager>(relaxed = true) {
        every { getAdapterForWallet<ISendTonAdapter>(tonWallet) } returns tonAdapter
        every { getAdapterForWallet<ISendTonAdapter>(jettonWallet) } returns jettonAdapter
        every { getBalanceAdapterForWallet(any()) } returns null
    }
    private val pendingRegistrar = mockk<PendingTransactionRegistrar>(relaxed = true) {
        coEvery { register(any()) } returns "draft"
    }
    private val storage = mockk<EmergencyTransferStorage> {
        coEvery { transfersFromSource(any()) } returns emptyList()
    }
    private val sender = TonEmergencySender(
        adapterManager = adapterManager,
        pendingRegistrar = pendingRegistrar,
        coinManager = mockk<ICoinManager> { every { getToken(any()) } returns ton },
        storage = storage,
    )

    @Test
    fun quote_ton_maxSpendableWithEstimatedFee() = runTest {
        val quote = sender.quote(tonWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(BigDecimal("9.99"), quote.amount)
        assertEquals(BigDecimal("0.01"), quote.fee)
    }

    @Test
    fun quote_cachedMaxFeeNeverEstimated_feeEstimatedToDestination() = runTest {
        // The adapter's own estimate failed once: its max is the whole balance, its cached fee zero.
        every { tonAdapter.maxSpendableBalance } returns BigDecimal("10")

        val quote = sender.quote(tonWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(BigDecimal("9.99"), quote.amount)
        assertEquals(BigDecimal("0.01"), quote.fee)
        coVerify {
            tonAdapter.estimateFee(
                BigDecimal("10"),
                match { it.addrStd.toString(userFriendly = false) == DESTINATION },
                null,
                any(),
            )
        }
    }

    @Test
    fun send_quotedMaxUnchanged_sentAsAdapterMaxForMaxMode() = runTest {
        every { tonAdapter.maxSpendableBalance } returns BigDecimal("10")
        val quote = sender.quote(tonWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        sender.send(quote, mockk(relaxed = true))

        coVerify { tonAdapter.sign(BigDecimal("10"), any(), null, any(), any()) }
    }

    @Test
    fun send_amountLoweredByEngine_sentAsIs() = runTest {
        val quote = sender.quote(tonWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        sender.send(quote.copy(amount = BigDecimal("5")), mockk(relaxed = true))

        coVerify { tonAdapter.sign(BigDecimal("5"), any(), null, any(), any()) }
    }

    @Test
    fun quote_jetton_kitFeeAsFeeForwardAmountAsNativeCost() = runTest {
        val quote = sender.quote(jettonWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(BigDecimal("50"), quote.amount)
        assertEquals(BigDecimal("0.01"), quote.fee)
        assertEquals(BigDecimal("0.06"), quote.nativeCost)
        assertEquals(ton, quote.feeToken)
    }

    @Test
    fun quote_jettonTonCoversFeeButNotForwardAmount_notEnoughForFee() = runTest {
        every { jettonAdapter.nativeBalanceData } returns BalanceData(BigDecimal("0.03"))

        assertEquals(
            AssetState.Skipped(SkipReason.NotEnoughForFee, "TON"),
            sender.quote(jettonWallet, DESTINATION, FeeLevel.High),
        )
    }

    @Test
    fun quote_unacknowledgedAttemptOfWalletWithinTtl_busyWithSecondsLeft() = runTest {
        coEvery { storage.transfersFromSource(account.id) } returns listOf(transferWith(attempt(secondsAgo = 100)))

        assertEquals(AssetState.Skipped(SkipReason.Busy, "200"), sender.quote(tonWallet, DESTINATION, FeeLevel.High))
    }

    @Test
    fun quote_unacknowledgedAttemptOlderThanTtl_quoted() = runTest {
        coEvery { storage.transfersFromSource(account.id) } returns listOf(transferWith(attempt(secondsAgo = 301)))

        assertTrue(sender.quote(tonWallet, DESTINATION, FeeLevel.High) is Quote.Ready)
    }

    @Test
    fun send_seqnoAdvances_sent() = runTest {
        val quote = sender.quote(tonWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(AssetState.Sent(emptyList()), sender.send(quote, mockk(relaxed = true)))
        coVerifyOrder {
            tonAdapter.sign(any(), any(), null, null, seqno = 7)
            pendingRegistrar.register(match { it.txHash == SIGNED.messageHash })
            tonAdapter.send(SIGNED)
        }
    }

    @Test
    fun send_signingFails_notSentWithoutPendingRow() = runTest {
        val quote = sender.quote(tonWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { tonAdapter.sign(any(), any(), any(), any(), any()) } throws IOException("offline")

        assertEquals(AssetState.NotSent(SkipReason.Error), sender.send(quote, mockk(relaxed = true)))
        coVerify(exactly = 0) { pendingRegistrar.register(any()) }
        coVerify(exactly = 0) { tonAdapter.send(any()) }
    }

    @Test
    fun send_seqnoNeverAdvances_unacknowledged() = runTest {
        val quote = sender.quote(tonWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { tonKit.getAccountSeqno() } returns 7

        assertEquals(AssetState.Unacknowledged(emptyList()), sender.send(quote, mockk(relaxed = true)))
    }

    @Test
    fun send_kitThrows_unacknowledgedAndPendingRowKept() = runTest {
        val quote = sender.quote(tonWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { tonAdapter.send(any()) } throws IOException("timeout")

        assertEquals(AssetState.Unacknowledged(emptyList()), sender.send(quote, mockk(relaxed = true)))
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
    }

    @Test
    fun send_seqnoUnreadable_notSentWithoutPendingRow() = runTest {
        val quote = sender.quote(tonWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { tonKit.getAccountSeqno() } throws IOException("offline")

        assertEquals(AssetState.NotSent(SkipReason.Error), sender.send(quote, mockk(relaxed = true)))
        coVerify(exactly = 0) { pendingRegistrar.register(any()) }
    }

    @Test
    fun send_seqnoZero_earlierUnacknowledgedAttemptsOfSameWalletReplaced() = runTest {
        val w5 = testWallet(testToken(BlockchainType.Ton, TokenType.TonW5Native, "TON"), account)
        val native = attempt(secondsAgo = 400, id = "native")
        val token = attempt(secondsAgo = 400, id = "jetton", tokenQueryId = jettonWallet.tokenQueryId)
        val otherVersion = attempt(secondsAgo = 400, id = "w5", tokenQueryId = w5.tokenQueryId)
        val sent = attempt(secondsAgo = 400, id = "sent").copy(state = EmergencyTransferMapper.SENT)
        val transfer = EmergencyTransfer("t", DESTINATION_ACCOUNT, account.id, 0L, "Normal", true, null)
        coEvery { storage.transfersFromSource(account.id) } returns
            listOf(EmergencyTransferWithDetails(transfer, emptyList(), listOf(native, token, otherVersion, sent)))
        coEvery { storage.updateAttempt(any(), any()) } just Runs
        coEvery { tonKit.getAccountSeqno() } returnsMany listOf(0, 1)
        val quote = sender.quote(tonWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(AssetState.Sent(emptyList()), sender.send(quote, mockk(relaxed = true)))

        val replaced = mutableListOf<EmergencyTransferAttempt>()
        coVerify { storage.updateAttempt(DESTINATION_ACCOUNT, capture(replaced)) }
        assertEquals(setOf("native", "jetton"), replaced.map { it.id }.toSet())
        assertTrue(replaced.all { it.state == EmergencyTransferMapper.REPLACED })
    }

    @Test
    fun send_seqnoZeroAndSendFails_earlierAttemptNotReplaced() = runTest {
        coEvery { storage.transfersFromSource(account.id) } returns listOf(transferWith(attempt(secondsAgo = 400)))
        coEvery { storage.updateAttempt(any(), any()) } just Runs
        coEvery { tonKit.getAccountSeqno() } returns 0
        coEvery { tonAdapter.send(any()) } throws IOException("timeout")
        val quote = sender.quote(tonWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(AssetState.Unacknowledged(emptyList()), sender.send(quote, mockk(relaxed = true)))
        coVerify(exactly = 0) { storage.updateAttempt(any(), any()) }
    }

    @Test
    fun send_seqnoZeroNeverAdvances_earlierAttemptNotReplaced() = runTest {
        coEvery { storage.transfersFromSource(account.id) } returns listOf(transferWith(attempt(secondsAgo = 400)))
        coEvery { storage.updateAttempt(any(), any()) } just Runs
        coEvery { tonKit.getAccountSeqno() } returns 0
        val quote = sender.quote(tonWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(AssetState.Unacknowledged(emptyList()), sender.send(quote, mockk(relaxed = true)))
        coVerify(exactly = 0) { storage.updateAttempt(any(), any()) }
    }

    @Test
    fun send_seqnoAboveZero_noAttemptReplaced() = runTest {
        coEvery { storage.transfersFromSource(account.id) } returns listOf(transferWith(attempt(secondsAgo = 400)))
        val quote = sender.quote(tonWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        sender.send(quote, mockk(relaxed = true))

        coVerify(exactly = 0) { storage.updateAttempt(any(), any()) }
    }

    private fun attempt(
        secondsAgo: Long,
        id: String = "a",
        tokenQueryId: String = tonWallet.tokenQueryId,
    ) = EmergencyTransferAttempt(
        id = id, transferId = "t", tokenQueryId = tokenQueryId, attempt = 1, txHashes = emptyList(),
        amount = null, fee = null, feeTokenQueryId = null, feeFiat = null,
        state = EmergencyTransferMapper.UNACKNOWLEDGED, reason = null,
        startedAt = Clock.System.now().toEpochMilliseconds() - secondsAgo * 1000,
    )

    private fun transferWith(attempt: EmergencyTransferAttempt) = EmergencyTransferWithDetails(
        EmergencyTransfer("t", DESTINATION_ACCOUNT, account.id, 0L, "Normal", true, null),
        emptyList(),
        listOf(attempt),
    )

    private companion object {
        val SIGNED = SignedTonMessage(boc = "boc", messageHash = "message-hash")
        const val DESTINATION = "0:1111111111111111111111111111111111111111111111111111111111111111"
        const val DESTINATION_ACCOUNT = "destination"
    }
}

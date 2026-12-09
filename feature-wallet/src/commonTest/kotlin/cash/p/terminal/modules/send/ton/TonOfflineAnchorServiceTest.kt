package cash.p.terminal.modules.send.ton

import cash.p.terminal.core.ISendTonAdapter
import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.TonOfflineAnchor
import cash.p.terminal.modules.pin.core.UptimeProvider
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.offline_sign_error_wallet_not_deployed
import cash.p.terminal.resources.offline_transaction_anchor_required
import cash.p.terminal.resources.send_error_fee_rate_unavailable
import io.horizontalsystems.tonkit.FriendlyAddress
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.io.bytestring.ByteString
import org.jetbrains.compose.resources.StringResource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.ton.block.AddrStd
import org.ton.kotlin.crypto.PublicKeyEd25519
import java.io.IOException
import java.math.BigDecimal

class TonOfflineAnchorServiceTest {

    private val adapter = mockk<ISendTonAdapter>()
    private val uptimeProvider = mockk<UptimeProvider>()
    private val service = TonOfflineAnchorService(adapter, uptimeProvider)

    private var uptime = FETCH_UPTIME

    private val amount = BigDecimal("1.5")
    private val address = FriendlyAddress.parse(TON_ADDRESS)
    private val quote = TonFeeQuote(fee = BigDecimal("0.01"), amount = amount, address = address, memo = null)

    init {
        every { uptimeProvider.uptime } answers { uptime }
    }

    private suspend fun anchor(seqno: Int, unixTimeSeconds: Long = ANCHOR_TIME) {
        coEvery { adapter.fetchOfflineAnchor() } returns TonOfflineAnchor(seqno, unixTimeSeconds)
        service.refreshAnchor { true }
    }

    private fun buildRequest() = service.buildSignRequest(amount, address, null, null, quote)

    private fun consume(seqno: Int) = service.consumeAnchor(seqno, service.ownershipGeneration)

    private fun assertFailsWithText(expectedRes: StringResource, block: () -> Unit) {
        try {
            block()
            fail("Expected LocalizedException")
        } catch (e: LocalizedException) {
            assertEquals(expectedRes, e.errorTextRes)
        }
    }

    // --- buildSignRequest ---

    @Test
    fun buildSignRequest_noAnchor_throwsAnchorRequired() {
        assertFailsWithText(Res.string.offline_transaction_anchor_required) { buildRequest() }
    }

    @Test
    fun buildSignRequest_anchoredSeqnoZero_throwsWalletNotDeployed() = runTest {
        anchor(seqno = 0)

        assertFailsWithText(Res.string.offline_sign_error_wallet_not_deployed) { buildRequest() }
    }

    @Test
    fun buildSignRequest_freshAnchor_projectsValidUntilFromElapsedUptime() = runTest {
        anchor(seqno = 7)
        uptime = FETCH_UPTIME + 60_000L

        val request = buildRequest()

        assertEquals(7, request.seqno)
        assertEquals(ANCHOR_TIME + 60 + TTL_SECONDS, request.validUntil)
        assertEquals(quote.fee, request.fee)
    }

    @Test
    fun buildSignRequest_nullQuote_throwsFeeUnavailable() = runTest {
        anchor(seqno = 7)

        assertFailsWithText(Res.string.send_error_fee_rate_unavailable) {
            service.buildSignRequest(amount, address, null, null, quote = null)
        }
    }

    @Test
    fun buildSignRequest_staleQuote_throwsFeeUnavailable() = runTest {
        anchor(seqno = 7)

        assertFailsWithText(Res.string.send_error_fee_rate_unavailable) {
            service.buildSignRequest(amount + BigDecimal.ONE, address, null, null, quote)
        }
    }

    @Test
    fun buildSignRequest_encryptedQuote_carriesRecipientKey() = runTest {
        anchor(seqno = 7)
        val encryptedQuote = quote.copy(memo = "hi", encryptFor = RECIPIENT_KEY)

        val request = service.buildSignRequest(amount, address, "hi", RECIPIENT_KEY, encryptedQuote)

        assertEquals("hi", request.memo)
        assertEquals(RECIPIENT_KEY, request.encryptFor)
    }

    @Test
    fun buildSignRequest_plainQuoteForEncryptedComment_throwsFeeUnavailable() = runTest {
        anchor(seqno = 7)
        val plainQuote = quote.copy(memo = "hi")

        assertFailsWithText(Res.string.send_error_fee_rate_unavailable) {
            service.buildSignRequest(amount, address, "hi", RECIPIENT_KEY, plainQuote)
        }
    }

    // --- consumeAnchor ---

    @Test
    fun consumeAnchor_signedSeqno_burnsAnchor() = runTest {
        anchor(seqno = 7)

        consume(7)

        assertFailsWithText(Res.string.offline_transaction_anchor_required) { buildRequest() }
    }

    @Test
    fun consumeAnchor_differentSeqno_keepsAnchor() = runTest {
        anchor(seqno = 7)

        consume(5)

        assertEquals(7, buildRequest().seqno)
    }

    @Test
    fun consumeAnchor_staleOwnership_keepsAnchorForReplacementAttempt() = runTest {
        anchor(seqno = 7)
        val abandonedOwnership = service.ownershipGeneration

        service.invalidateOwnership()
        service.consumeAnchor(7, abandonedOwnership)

        // The abandoned attempt must not burn the anchor; the current owner still can.
        assertEquals(7, buildRequest().seqno)
        consume(7)
        assertFailsWithText(Res.string.offline_transaction_anchor_required) { buildRequest() }
    }

    @Test
    fun refreshAnchor_consumedSeqnoRefetched_neverResurrects() = runTest {
        anchor(seqno = 7)
        consume(7)

        anchor(seqno = 7)

        assertFailsWithText(Res.string.offline_transaction_anchor_required) { buildRequest() }
    }

    @Test
    fun refreshAnchor_newSeqnoAfterConsume_installsIt() = runTest {
        anchor(seqno = 7)
        consume(7)

        anchor(seqno = 8)

        assertEquals(8, buildRequest().seqno)
    }

    // --- refreshAnchor / install ---

    @Test
    fun refreshAnchor_strictlyNewerSeqno_replacesAnchorAndTimeBase() = runTest {
        anchor(seqno = 7)
        uptime = FETCH_UPTIME + 60_000L
        anchor(seqno = 8, unixTimeSeconds = ANCHOR_TIME + 300)

        val request = buildRequest()

        assertEquals(8, request.seqno)
        assertEquals(ANCHOR_TIME + 300 + TTL_SECONDS, request.validUntil)
    }

    @Test
    fun refreshAnchor_sameOrOlderSeqno_keepsExistingAnchor() = runTest {
        anchor(seqno = 7)
        uptime = FETCH_UPTIME + 60_000L

        anchor(seqno = 7, unixTimeSeconds = ANCHOR_TIME + 300)
        anchor(seqno = 6, unixTimeSeconds = ANCHOR_TIME + 600)

        // validUntil is still projected from the ORIGINAL fetch's time base.
        assertEquals(ANCHOR_TIME + 60 + TTL_SECONDS, buildRequest().validUntil)
    }

    @Test
    fun refreshAnchor_fetchFails_keepsExistingAnchor() = runTest {
        anchor(seqno = 7)

        coEvery { adapter.fetchOfflineAnchor() } throws IOException("offline")
        service.refreshAnchor { true }

        assertEquals(7, buildRequest().seqno)
    }

    @Test
    fun refreshAnchor_transportFailureThenSuccess_retriesUntilAnchored() = runTest {
        coEvery { adapter.fetchOfflineAnchor() }
            .throws(IOException("connection reset"))
            .andThen(TonOfflineAnchor(seqno = 7, unixTimeSeconds = ANCHOR_TIME))

        service.refreshAnchor { true }

        assertEquals(7, buildRequest().seqno)
        coVerify(exactly = 2) { adapter.fetchOfflineAnchor() }
    }

    @Test
    fun refreshAnchor_permanentFailure_stopsWithoutRetry() = runTest {
        coEvery { adapter.fetchOfflineAnchor() } throws RuntimeException("bad response")

        service.refreshAnchor { true }

        coVerify(exactly = 1) { adapter.fetchOfflineAnchor() }
        assertFailsWithText(Res.string.offline_transaction_anchor_required) { buildRequest() }
    }

    @Test
    fun refreshAnchor_undeployedAnchor_doesNotSuppressRetry() = runTest {
        anchor(seqno = 0)

        coEvery { adapter.fetchOfflineAnchor() }
            .throws(IOException("connection reset"))
            .andThen(TonOfflineAnchor(seqno = 1, unixTimeSeconds = ANCHOR_TIME))
        service.refreshAnchor { true }

        assertEquals(1, buildRequest().seqno)
    }

    @Test
    fun refreshAnchor_disconnected_neverFetches() = runTest {
        service.refreshAnchor { false }

        coVerify(exactly = 0) { adapter.fetchOfflineAnchor() }
    }

    @Test
    fun refreshAnchor_fetchCancelled_rethrows() = runTest {
        coEvery { adapter.fetchOfflineAnchor() } throws CancellationException("cancelled")

        try {
            service.refreshAnchor { true }
            fail("Expected CancellationException")
        } catch (expected: CancellationException) {
        }
    }

    // --- TonFeeQuote.matches ---

    @Test
    fun tonFeeQuoteMatches_equivalentAddressInstance_returnsTrue() {
        assertTrue(quote.matches(amount, FriendlyAddress.parse(TON_ADDRESS), null, null))
    }

    @Test
    fun tonFeeQuoteMatches_sameAmountDifferentScale_returnsTrue() {
        assertTrue(quote.matches(BigDecimal("1.50"), address, null, null))
    }

    @Test
    fun tonFeeQuoteMatches_bounceabilityDiffers_returnsFalse() {
        assertFalse(quote.matches(amount, FriendlyAddress.parse(TON_ADDRESS, bounceable = true), null, null))
    }

    @Test
    fun tonFeeQuoteMatches_differentAddress_returnsFalse() {
        val other = FriendlyAddress(AddrStd(0, ByteArray(32)), isBounceable = false)

        assertFalse(quote.matches(amount, other, null, null))
    }

    @Test
    fun tonFeeQuoteMatches_differentMemo_returnsFalse() {
        assertFalse(quote.matches(amount, address, "memo", null))
    }

    @Test
    fun tonFeeQuoteMatches_encryptForDiffers_returnsFalse() {
        assertFalse(quote.matches(amount, address, null, RECIPIENT_KEY))
        assertFalse(quote.copy(encryptFor = RECIPIENT_KEY).matches(amount, address, null, null))
    }

    companion object {
        private const val TON_ADDRESS = "UQCYTBH7n8OnQ6BgOfdkNRWF7socLJb9U-JMRcoz3UpL_0V6"
        private val RECIPIENT_KEY = PublicKeyEd25519(ByteString(ByteArray(32) { 7 }))
        private const val ANCHOR_TIME = 1_700_000_000L
        private const val FETCH_UPTIME = 100_000L
        private const val TTL_SECONDS = 6 * 60 * 60L
    }
}

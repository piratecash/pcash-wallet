package cash.p.terminal.modules.send.ton

import cash.p.terminal.core.ISendTonAdapter
import cash.p.terminal.core.TonFeeEstimate
import io.horizontalsystems.tonkit.FriendlyAddress
import io.horizontalsystems.tonkit.core.TonKit
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.ton.kotlin.crypto.PublicKeyEd25519
import java.math.BigDecimal
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SendTonFeeServiceTest {

    private val adapter = mockk<ISendTonAdapter>()
    private val address = mockk<FriendlyAddress>(relaxed = true)
    private val estimate = TonFeeEstimate(fee = BigDecimal("0.01"), requiredTon = BigDecimal("0.075"))
    private val failing = AtomicBoolean(false)

    @Test
    fun estimateFee_failsAfterInputsChange_clearsPreviousSuccessUntilRetrySucceeds() = runTest {
        coEvery { adapter.estimateFee(any(), any(), any()) } answers {
            if (failing.get()) throw IllegalStateException("emulation failed")
            estimate
        }
        val service = SendTonFeeService(adapter, backgroundScope)
        service.setTonAddress(address)
        service.setAmount(BigDecimal.ONE)
        passDebounce()
        assertEquals(FeeStatus.Success(estimate.fee, estimate.requiredTon), service.stateFlow.value.feeStatus)

        failing.set(true)
        service.setAmount(BigDecimal.TEN)
        // The failure is published when the retry starts, RETRY_MS after the failed estimate.
        passDebounce(RETRY_MS)
        assertNull(service.stateFlow.value.feeStatus)
        assertNull(service.stateFlow.value.quote)

        failing.set(false)
        passDebounce()
        assertEquals(BigDecimal.TEN, service.stateFlow.value.quote?.amount)
    }

    @Test
    fun setMemo_overByteLimit_noEstimateAndNoFee() = runTest {
        coEvery { adapter.estimateFee(any(), any(), any()) } returns estimate
        // A blank memo counts too: swap providers pass theirs through unchanged.
        for (memo in listOf("я".repeat(TonKit.MAX_COMMENT_BYTES / 2) + "a", " ".repeat(TonKit.MAX_COMMENT_BYTES + 1))) {
            val service = SendTonFeeService(adapter, backgroundScope)
            service.setTonAddress(address)
            service.setMemo(memo)
            service.setAmount(BigDecimal.ONE)
            passDebounce(RETRY_MS * 4)

            assertNull(service.stateFlow.value.feeStatus)
        }
        coVerify(exactly = 0) { adapter.estimateFee(any(), any(), any()) }
    }

    @Test
    fun setMemo_plainAtByteLimit_estimatesSameSizeFillerAndQuotesRealMemo() = runTest {
        val memo = "я".repeat(TonKit.MAX_COMMENT_BYTES / 2)
        coEvery { adapter.estimateFee(any(), any(), "x".repeat(TonKit.MAX_COMMENT_BYTES)) } returns estimate
        val service = SendTonFeeService(adapter, backgroundScope)
        service.setTonAddress(address)
        service.setMemo(memo)
        service.setAmount(BigDecimal.ONE)
        passDebounce()

        assertEquals(memo, service.stateFlow.value.quote?.memo)
    }

    @Test
    fun setMemo_encrypted_estimatesRealMemo() = runTest {
        val key = mockk<PublicKeyEd25519>()
        coEvery { adapter.estimateFee(any(), any(), "hi", key) } returns estimate
        val service = SendTonFeeService(adapter, backgroundScope)
        service.setTonAddress(address)
        service.setMemo("hi")
        service.setEncryptFor(key)
        service.setAmount(BigDecimal.ONE)
        passDebounce()

        assertEquals(key, service.stateFlow.value.quote?.encryptFor)
    }

    @Test
    fun setTonAddress_sameAddressAgain_keepsQuoteWithoutNewEstimate() = runTest {
        coEvery { adapter.estimateFee(any(), any(), any()) } returns estimate
        val service = SendTonFeeService(adapter, backgroundScope)
        service.setTonAddress(address)
        service.setAmount(BigDecimal.ONE)
        passDebounce()
        val quoted = service.stateFlow.value

        service.setTonAddress(address)
        passDebounce()

        assertEquals(quoted, service.stateFlow.value)
        coVerify(exactly = 1) { adapter.estimateFee(any(), any(), any()) }
    }

    @Test
    fun setMemo_sameMemoAgain_keepsQuoteWithoutNewEstimate() = runTest {
        coEvery { adapter.estimateNftTransferFee(NFT, address, "xx") } returns estimate
        val nftService = SendTonFeeService(NftTransferFeeEstimator(adapter, NFT), backgroundScope)
        nftService.setTonAddress(address)
        nftService.setMemo("hi")
        nftService.setAmount(ATTACHED)
        passDebounce()
        val quoted = nftService.stateFlow.value

        nftService.setMemo("hi")
        passDebounce()

        assertEquals(quoted, nftService.stateFlow.value)
        coVerify(exactly = 1) { adapter.estimateNftTransferFee(NFT, address, "xx") }
    }

    @Test
    fun estimateFee_nftEstimator_quotesNftTransferInsteadOfCoinSend() = runTest {
        coEvery { adapter.estimateNftTransferFee(NFT, address, "xx") } returns estimate
        val nftService = SendTonFeeService(NftTransferFeeEstimator(adapter, NFT), backgroundScope)

        nftService.setTonAddress(address)
        nftService.setMemo("hi")
        nftService.setAmount(ATTACHED)
        passDebounce()

        assertEquals(FeeStatus.Success(estimate.fee, estimate.requiredTon), nftService.stateFlow.value.feeStatus)
        assertEquals(TonFeeQuote(estimate.fee, ATTACHED, address, "hi"), nftService.stateFlow.value.quote)
        coVerify(exactly = 0) { adapter.estimateFee(any(), any(), any()) }
    }

    @Test
    fun estimateFee_nftNotTransferred_quoteCarriesFlag() = runTest {
        coEvery { adapter.estimateNftTransferFee(NFT, address, null) } returns estimate.copy(nftNotTransferred = true)
        val nftService = SendTonFeeService(NftTransferFeeEstimator(adapter, NFT), backgroundScope)

        nftService.setTonAddress(address)
        nftService.setAmount(ATTACHED)
        passDebounce()

        assertEquals(true, nftService.stateFlow.value.quote?.nftNotTransferred)
    }

    // A failing estimate retries forever, so advance by a bounded step instead of advanceUntilIdle.
    private fun TestScope.passDebounce(extraMs: Long = 0) {
        advanceTimeBy(DEBOUNCE_MS + extraMs + 1)
        runCurrent()
    }

    private companion object {
        const val DEBOUNCE_MS = 1_000L
        const val RETRY_MS = 500L
        const val NFT = "nft-address"
        val ATTACHED = BigDecimal("0.05")
    }
}

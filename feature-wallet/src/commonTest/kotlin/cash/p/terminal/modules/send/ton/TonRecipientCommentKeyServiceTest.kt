package cash.p.terminal.modules.send.ton

import cash.p.terminal.core.ISendTonAdapter
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.modules.send.ton.TonRecipientCommentKeyService.KeyResult
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.send_encrypt_comment_check_failed
import cash.p.terminal.resources.send_encrypt_comment_not_activated
import cash.p.terminal.resources.send_encrypt_comment_unavailable
import io.horizontalsystems.tonkit.FriendlyAddress
import io.horizontalsystems.tonkit.models.RecipientCommentKey
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.bytestring.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ton.block.AddrStd
import org.ton.kotlin.crypto.PublicKeyEd25519
import java.io.IOException
import java.math.BigDecimal
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

class TonRecipientCommentKeyServiceTest {

    private val adapter = mockk<ISendTonAdapter> {
        every { canEncryptComments } returns true
    }

    // suspendCoroutine ignores cancellation, so a late response really reaches the state write.
    @Test
    fun setAddress_aThenBThenA_firstAResponseArrivingLastIsIgnored() = runTest {
        var firstA: Continuation<RecipientCommentKey>? = null
        coEvery { adapter.recipientCommentKey(match { it.sameAccount(ADDRESS_A) }) } coAnswers {
            if (firstA == null) suspendCoroutine { firstA = it } else RecipientCommentKey.Available(KEY_A)
        }
        coEvery { adapter.recipientCommentKey(match { it.sameAccount(ADDRESS_B) }) } returns
            RecipientCommentKey.Available(KEY_B)
        val service = service()

        service.setAddress(ADDRESS_A)
        runCurrent()
        service.setAddress(ADDRESS_B)
        runCurrent()
        service.setAddress(ADDRESS_A)
        advanceUntilIdle()
        checkNotNull(firstA).resume(RecipientCommentKey.Available(STALE_KEY))
        advanceUntilIdle()

        assertEquals(KeyResult.Available(KEY_A), service.state.key)
    }

    @Test
    fun setAddress_lateResponseForPreviousAddress_keepsCurrentKey() = runTest {
        var slowA: Continuation<RecipientCommentKey>? = null
        coEvery { adapter.recipientCommentKey(match { it.sameAccount(ADDRESS_A) }) } coAnswers {
            suspendCoroutine { slowA = it }
        }
        coEvery { adapter.recipientCommentKey(match { it.sameAccount(ADDRESS_B) }) } returns
            RecipientCommentKey.Available(KEY_B)
        val service = service()
        service.setEncrypt(true)

        service.setAddress(ADDRESS_A)
        runCurrent()
        service.setAddress(ADDRESS_B)
        advanceUntilIdle()
        checkNotNull(slowA).resume(RecipientCommentKey.Available(KEY_A))
        advanceUntilIdle()

        assertEquals(CommentEncryption.Encrypted(KEY_B), service.encryption(ADDRESS_B, MEMO))
        assertEquals(CommentEncryption.Pending, service.encryption(ADDRESS_A, MEMO))
    }

    @Test
    fun setAddress_sameAccountAgain_doesNotRestartLookup() = runTest {
        coEvery { adapter.recipientCommentKey(any()) } returns RecipientCommentKey.Available(KEY_A)
        val service = service()

        service.setAddress(ADDRESS_A)
        advanceUntilIdle()
        service.setAddress(FriendlyAddress(ADDRESS_A.addrStd, ADDRESS_A.isBounceable))
        advanceUntilIdle()

        coVerify(exactly = 1) { adapter.recipientCommentKey(any()) }
        assertEquals(KeyResult.Available(KEY_A), service.state.key)
    }

    @Test
    fun setAddress_newAddress_resetsToLoadingAndPendsEncryption() = runTest {
        val slowB = CompletableDeferred<RecipientCommentKey>()
        coEvery { adapter.recipientCommentKey(match { it.sameAccount(ADDRESS_A) }) } returns
            RecipientCommentKey.Available(KEY_A)
        coEvery { adapter.recipientCommentKey(match { it.sameAccount(ADDRESS_B) }) } coAnswers { slowB.await() }
        val service = service()
        service.setEncrypt(true)
        service.setAddress(ADDRESS_A)
        advanceUntilIdle()

        service.setAddress(ADDRESS_B)

        assertEquals(KeyResult.Loading, service.state.key)
        assertEquals(CommentEncryption.Pending, service.encryption(ADDRESS_B, MEMO))
        assertTrue(service.state.encrypt)
        slowB.complete(RecipientCommentKey.NotActivated)
    }

    @Test
    fun setAddress_transportErrorSwitchOn_keepsSwitchOnAndPendsEncryption() = runTest {
        coEvery { adapter.recipientCommentKey(any()) } throws IOException("offline")
        val service = service()
        service.setEncrypt(true)

        service.setAddress(ADDRESS_A)
        advanceUntilIdle()

        assertEquals(KeyResult.Failed, service.state.key)
        assertEquals(CommentEncryption.Pending, service.encryption(ADDRESS_A, MEMO))
        assertEquals(FAILED_ON_UI, service.uiState)
    }

    @Test
    fun setAddress_transportErrorSwitchOff_staysPlainWithNotice() = runTest {
        val service = failedLookup()

        assertEquals(CommentEncryption.Plain, service.encryption(ADDRESS_A, MEMO))
        assertEquals(FAILED_UI, service.uiState)
    }

    @Test
    fun encryption_switchOnLookupFailedNoComment_plain() = runTest {
        val service = failedLookup()
        service.setEncrypt(true)
        advanceUntilIdle()

        assertEquals(CommentEncryption.Pending, service.encryption(ADDRESS_A, MEMO))
        assertEquals(CommentEncryption.Plain, service.encryption(ADDRESS_A, null))
    }

    @Test
    fun retry_switchOnLookupFailed_looksUpAgainAndEncrypts() = runTest {
        var retries = 0
        val service = failedLookup {
            if (++retries == 1) throw IOException("offline") else RecipientCommentKey.Available(KEY_A)
        }
        service.setEncrypt(true)
        advanceUntilIdle()
        assertEquals(FAILED_ON_UI, service.uiState)

        service.retry()
        advanceUntilIdle()

        assertEquals(CommentEncryption.Encrypted(KEY_A), service.encryption(ADDRESS_A, MEMO))
        assertEquals(EncryptCommentUiState(checked = true, unavailableReason = null), service.uiState)
    }

    @Test
    fun retry_keyAvailable_doesNotLookUpAgain() = runTest {
        coEvery { adapter.recipientCommentKey(any()) } returns RecipientCommentKey.Available(KEY_A)
        val service = service()
        service.setAddress(ADDRESS_A)
        advanceUntilIdle()

        service.retry()
        advanceUntilIdle()

        coVerify(exactly = 1) { adapter.recipientCommentKey(any()) }
    }

    @Test
    fun setEncrypt_offAfterSwitchOnFailure_plainWithNotice() = runTest {
        val service = failedLookup()
        service.setEncrypt(true)
        advanceUntilIdle()

        service.setEncrypt(false)

        assertEquals(CommentEncryption.Plain, service.encryption(ADDRESS_A, MEMO))
        assertEquals(FAILED_UI, service.uiState)
    }

    @Test
    fun setEncrypt_afterLookupFailed_retriesAndEncryptsWhenKeyArrives() = runTest {
        val retry = CompletableDeferred<RecipientCommentKey>()
        val service = failedLookup { retry.await() }

        service.setEncrypt(true)
        runCurrent()

        assertEquals(KeyResult.Loading, service.state.key)
        assertEquals(CommentEncryption.Pending, service.encryption(ADDRESS_A, MEMO))
        retry.complete(RecipientCommentKey.Available(KEY_A))
        advanceUntilIdle()
        assertEquals(CommentEncryption.Encrypted(KEY_A), service.encryption(ADDRESS_A, MEMO))
        assertEquals(EncryptCommentUiState(checked = true, unavailableReason = null), service.uiState)
        coVerify(exactly = 2) { adapter.recipientCommentKey(any()) }
    }

    @Test
    fun setEncrypt_retryReturnsNotActivated_switchOffWithReason() = runTest {
        assertRetryOutcome(
            RecipientCommentKey.NotActivated,
            EncryptCommentUiState(checked = false, unavailableReason = Res.string.send_encrypt_comment_not_activated),
        )
    }

    @Test
    fun setEncrypt_retryReturnsUnsupported_switchOffDisabledWithReason() = runTest {
        assertRetryOutcome(
            RecipientCommentKey.Unsupported,
            EncryptCommentUiState(checked = false, unavailableReason = Res.string.send_encrypt_comment_unavailable),
        )
    }

    @Test
    fun setEncrypt_retryFailsAgain_switchStaysOnAndPending() = runTest {
        val service = failedLookup()

        service.setEncrypt(true)
        advanceUntilIdle()

        assertEquals(KeyResult.Failed, service.state.key)
        assertEquals(CommentEncryption.Pending, service.encryption(ADDRESS_A, MEMO))
        assertEquals(FAILED_ON_UI, service.uiState)
        coVerify(exactly = 2) { adapter.recipientCommentKey(any()) }
    }

    @Test
    fun setEncrypt_offAfterFailed_doesNotRetry() = runTest {
        val service = failedLookup()

        service.setEncrypt(false)
        advanceUntilIdle()

        coVerify(exactly = 1) { adapter.recipientCommentKey(any()) }
        assertEquals(FAILED_UI, service.uiState)
    }

    @Test
    fun setAddress_clearedDuringRetry_lateFailureIgnored() = runTest {
        // suspendCoroutine ignores cancellation, so the cleared lookup really delivers its failure late.
        var retry: Continuation<RecipientCommentKey>? = null
        val service = failedLookup { suspendCoroutine { retry = it } }
        service.setEncrypt(true)
        runCurrent()

        service.setAddress(null)
        checkNotNull(retry).resumeWithException(IOException("offline"))
        advanceUntilIdle()

        assertNull(service.state.key)
        assertTrue(service.state.encrypt)
        assertEquals(EncryptCommentUiState(checked = true, unavailableReason = null), service.uiState)
    }

    @Test
    fun setEncrypt_recipientNotActivated_staysOffWithReason() = runTest {
        coEvery { adapter.recipientCommentKey(any()) } returns RecipientCommentKey.NotActivated
        val service = service()
        service.setAddress(ADDRESS_A)
        advanceUntilIdle()

        service.setEncrypt(true)

        assertFalse(service.state.encrypt)
        assertEquals(Res.string.send_encrypt_comment_not_activated, service.uiState?.unavailableReason)
    }

    @Test
    fun setAddress_walletCannotEncrypt_noLookupAndNoSection() = runTest {
        every { adapter.canEncryptComments } returns false
        val service = service()

        service.setAddress(ADDRESS_A)
        service.setEncrypt(true)
        advanceUntilIdle()

        coVerify(exactly = 0) { adapter.recipientCommentKey(any()) }
        assertNull(service.uiState)
        assertEquals(CommentEncryption.Plain, service.encryption(ADDRESS_A, MEMO))
    }

    @Test
    fun matchingQuote_switchOnKeyLoading_rejectsPlainQuote() = runTest {
        coEvery { adapter.recipientCommentKey(any()) } coAnswers { CompletableDeferred<RecipientCommentKey>().await() }
        val service = service()
        service.setEncrypt(true)
        service.setAddress(ADDRESS_A)
        val plainQuote = TonFeeQuote(FEE, AMOUNT, ADDRESS_A, MEMO)

        assertNull(service.matchingQuote(plainQuote, AMOUNT, ADDRESS_A, MEMO))
    }

    @Test
    fun matchingQuote_switchOnKeyAvailable_acceptsOnlyQuoteForThatKey() = runTest {
        coEvery { adapter.recipientCommentKey(any()) } returns RecipientCommentKey.Available(KEY_A)
        val service = service()
        service.setEncrypt(true)
        service.setAddress(ADDRESS_A)
        advanceUntilIdle()
        val encryptedQuote = TonFeeQuote(FEE, AMOUNT, ADDRESS_A, MEMO, encryptFor = KEY_A)

        assertNull(service.matchingQuote(encryptedQuote.copy(encryptFor = null), AMOUNT, ADDRESS_A, MEMO))
        assertEquals(encryptedQuote, service.matchingQuote(encryptedQuote, AMOUNT, ADDRESS_A, MEMO))
    }

    private fun TestScope.assertRetryOutcome(result: RecipientCommentKey, expected: EncryptCommentUiState) {
        val service = failedLookup { result }

        service.setEncrypt(true)
        advanceUntilIdle()

        assertEquals(expected, service.uiState)
        assertEquals(CommentEncryption.Plain, service.encryption(ADDRESS_A, MEMO))
    }

    /** The first lookup fails with a transport error; later ones (the retries) answer with [retry]. */
    private fun TestScope.failedLookup(
        retry: suspend () -> RecipientCommentKey = { throw IOException("offline") },
    ): TonRecipientCommentKeyService {
        var calls = 0
        coEvery { adapter.recipientCommentKey(any()) } coAnswers {
            if (++calls == 1) throw IOException("offline") else retry()
        }
        val service = service()
        service.setAddress(ADDRESS_A)
        advanceUntilIdle()
        check(service.state.key == KeyResult.Failed)
        return service
    }

    // Not backgroundScope: advanceUntilIdle skips background work.
    private fun TestScope.service(): TonRecipientCommentKeyService {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
        val dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler), scope)
        return TonRecipientCommentKeyService(adapter, scope, dispatcherProvider)
    }

    private fun FriendlyAddress.sameAccount(other: FriendlyAddress) =
        addrStd.toString(userFriendly = false) == other.addrStd.toString(userFriendly = false)

    private companion object {
        val ADDRESS_A = FriendlyAddress(AddrStd(0, ByteArray(32) { 1 }), isBounceable = false)
        val ADDRESS_B = FriendlyAddress(AddrStd(0, ByteArray(32) { 2 }), isBounceable = false)
        val KEY_A = key(1)
        val KEY_B = key(2)
        val STALE_KEY = key(3)
        val FEE = BigDecimal("0.01")
        val AMOUNT = BigDecimal.ONE
        const val MEMO = "hello"
        val FAILED_UI = EncryptCommentUiState(
            checked = false,
            unavailableReason = null,
            notice = Res.string.send_encrypt_comment_check_failed,
        )
        val FAILED_ON_UI = EncryptCommentUiState(checked = true, unavailableReason = null, checkFailed = true)

        fun key(seed: Byte) = PublicKeyEd25519(ByteString(ByteArray(32) { seed }))
    }
}

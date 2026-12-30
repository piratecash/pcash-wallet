package cash.p.terminal.core.adapters.zcash.session

import cash.p.terminal.core.tryOrNull
import cash.p.zcash.PrivateLookupConfig
import cash.p.zcash.PrivateLookupMode
import cash.p.zcash.PublicLookupConsent
import cash.p.zcash.SyncState
import cash.p.zcash.ZcashException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private val PRIVATE = PrivateLookupConfig(PrivateLookupMode.ON)
private val FAILED_WALK = ZcashDiscoveryMark(epoch = 0, lastAttemptUptime = 0, succeeded = false)

class ZcashSessionPrivateLookupTest {

    private val consent = mockk<PublicLookupConsent>()
    private val wallet = zcashWalletMock().apply {
        every { sync(any()) } returns flow {
            emit(SyncState.Connecting)
            awaitCancellation()
        }
    }

    @Test
    fun setPrivateLookup_syncRunning_changesTheSettingAndEndsThePass() = runTest {
        val session = zcashSession(wallet, networkPaused = true)
        session.discovery.mark = FAILED_WALK
        val pass = async { session.sync() }
        runCurrent()

        session.setPrivateLookup(PRIVATE)

        coVerifyOrder {
            wallet.setPrivateLookup(PRIVATE)
            wallet.cancelSync()
        }
        assertEquals(ZcashSessionResult.Success(ZcashPassOutcome.Cancelled), pass.await())
        assertNull(session.discovery.mark)
    }

    @Test
    fun setPrivateLookup_refused_leavesThePassRunning() = runTest {
        coEvery { wallet.setPrivateLookup(any()) } throws ZcashException("invalid private lookup url")
        val session = zcashSession(wallet, networkPaused = true)
        val pass = async { session.sync() }
        runCurrent()

        session.setPrivateLookup(PRIVATE)
        runCurrent()

        assertFalse(pass.isCompleted)
        coVerify(exactly = 0) { wallet.cancelSync() }
        session.cancelSync()
    }

    @Test
    fun takeConsent_allowedOnce_isGivenOnce() = runTest {
        coEvery { wallet.publicLookupConsent() } returns consent
        val session = zcashSession(wallet, networkPaused = true)

        session.privateLookup.allowPublicOnce()

        assertSame(consent, session.privateLookup.takeConsent())
        assertNull(session.privateLookup.takeConsent())
    }

    @Test
    fun sync_withConsent_handsItToThePass() = runTest {
        every { wallet.sync(any(), publicLookup = consent) } returns flowOf(SyncState.Synced)
        val session = zcashSession(wallet, networkPaused = true)

        val outcome = session.sync(publicLookup = consent)

        assertEquals(ZcashSessionResult.Success(ZcashPassOutcome.Synced), outcome)
        verify(exactly = 1) { wallet.sync(any(), publicLookup = consent) }
    }

    @Test
    fun discoverForEpoch_withConsent_handsItToTheWalk() = runTest {
        val session = zcashSession(wallet, networkPaused = true)

        session.discoverForEpoch(epoch = 1, publicLookup = consent)

        coVerify(exactly = 1) { wallet.discoverTransparentAddresses(any(), any(), any(), consent) }
    }

    @Test
    fun discoverForEpoch_consentWhileAPrivateWalkRuns_walksAgainWithIt() = runTest {
        val privateWalk = CompletableDeferred<Int>()
        coEvery { wallet.discoverTransparentAddresses(any(), any(), any(), null) } coAnswers { privateWalk.await() }
        val session = zcashSession(wallet, networkPaused = true)
        val joined = async { tryOrNull { session.discoverForEpoch(epoch = 1) } }
        runCurrent()
        val authorized = async { session.discoverForEpoch(epoch = 1, publicLookup = consent) }
        runCurrent()

        privateWalk.completeExceptionally(ZcashException("search server unreachable"))
        authorized.await()

        assertNull(joined.await())
        coVerify(exactly = 1) { wallet.discoverTransparentAddresses(any(), any(), any(), consent) }
    }

    @Test
    fun drain_addressWalkRunning_endsIt() = runTest {
        val walk = CompletableDeferred<Int>()
        coEvery { wallet.discoverTransparentAddresses(any(), any(), any(), any()) } coAnswers { walk.await() }
        coEvery { wallet.cancelSync() } answers { walk.completeExceptionally(ZcashException("discovery cancelled")) }
        val session = zcashSession(wallet, networkPaused = true)
        val walking = async { tryOrNull { session.discoverForEpoch(epoch = 1) } }
        runCurrent()

        val drained = session.drain(timeoutMs = 1_000)

        assertTrue(drained)
        assertNull(walking.await())
    }

    @Test
    fun drain_nothingRunning_leavesOtherWalletsAlone() = runTest {
        val session = zcashSession(wallet, networkPaused = true)

        session.drain(timeoutMs = 1_000)

        coVerify(exactly = 0) { wallet.cancelSync() }
    }
}

package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.wallet.IBalanceAdapter
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.tokenQueryId
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.net.UnknownHostException

internal class EmergencyTransferEngineTest : EmergencyTransferEngineTestBase() {

    @Test
    fun start_sourceSwitchedAfterFirstSend_remainingInterrupted() = runTest(dispatcher) {
        nativeBalance(ethWallet, "1.01")
        quote(usdtWallet, amount = "100", fee = "0.05")
        quote(ethWallet, amount = "1.0", fee = "0.01")
        // Checked before and after each quote: the switch lands after the first send.
        every { accountManager.activeAccount } returnsMany listOf(source, source, destination)
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))

        val engine = engine()
        engine.start(plan(planned(ethWallet), planned(usdtWallet))).join()

        assertEquals(AssetState.NotSent(SkipReason.Interrupted), engine.stateOf(ethWallet))
        coVerify(exactly = 1) { sender.send(any(), any()) }
    }

    @Test
    fun start_destinationDeleted_nothingSent() = runTest(dispatcher) {
        quote(btcWallet, amount = "0.5", fee = "0.001")
        every { accountManager.account(destination.id) } returns null
        every { accountManager.accounts } returns listOf(source)

        val engine = engine()
        engine.start(plan(planned(btcWallet))).join()

        assertEquals(AssetState.NotSent(SkipReason.Interrupted), engine.stateOf(btcWallet))
        coVerify(exactly = 0) { sender.send(any(), any()) }
    }

    @Test
    fun start_singleAsset_persistsEveryStateChange() = runTest(dispatcher) {
        quote(btcWallet, amount = "0.5", fee = "0.001")
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))

        val job = engine().start(plan(planned(btcWallet)))
        job.join()

        coVerifyOrder {
            preparer.prepare(any())
            storage.insert(match { it.accountId == destination.id && !it.engineFinished }, match { it.size == 1 })
            storage.insertAttempt(destination.id, match { it.state == "Sending" && it.attempt == 1 })
            storage.updateAttempt(destination.id, match { it.state == "Sent" && it.txHashes == listOf("hash") })
            storage.setEngineFinished(destination.id, any(), true)
        }
    }

    @Test
    fun start_hashRecordedThenSendThrows_unacknowledgedKeepsHash() = runTest(dispatcher) {
        quote(btcWallet, amount = "0.5", fee = "0.001")
        coEvery { sender.send(any(), any()) } coAnswers {
            secondArg<SignedTransactionRecorder>().recordSigned("signed")
            error("connection lost")
        }

        val engine = engine()
        engine.start(plan(planned(btcWallet))).join()

        coVerifyOrder {
            storage.updateAttempt(destination.id, match { it.state == "Sending" && it.txHashes == listOf("signed") })
            storage.updateAttempt(
                destination.id,
                match { it.state == "Unacknowledged" && it.txHashes == listOf("signed") },
            )
        }
        assertEquals(AssetState.Unacknowledged(emptyList()), engine.stateOf(btcWallet))
    }

    @Test
    fun start_retry_requotesAndContinuesAttemptNumbers() = runTest(dispatcher) {
        quote(btcWallet, amount = "0.7", fee = "0.001")
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))
        coEvery { storage.transfersForAccount(destination.id) } returns listOf(stored("Unacknowledged"))

        engine().start(plan(planned(btcWallet, amount = "0.5"), transferId = TRANSFER_ID)).join()

        coVerify(exactly = 0) { storage.insert(any(), any()) }
        coVerify { storage.setEngineFinished(destination.id, TRANSFER_ID, false) }
        coVerify {
            storage.insertAttempt(
                destination.id,
                match { it.attempt == 2 && BigDecimal("0.7").compareTo(it.amount) == 0 },
            )
        }
    }

    @Test
    fun start_plannedWithLockedPart_storesLockedAndRunMarkBeforeSending() = runTest(dispatcher) {
        quote(btcWallet, amount = "0.5", fee = "0.001")
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))

        engine().start(plan(planned(btcWallet).copy(lockedAmount = BigDecimal("0.2")))).join()

        coVerifyOrder {
            storage.insert(any(), match { it.single().skipReason == "Locked" && it.single().plannedAt != null })
            sender.send(any(), any())
        }
    }

    @Test
    fun start_plannedHeldBySizeWithoutAmount_storesTooManyCoins() = runTest(dispatcher) {
        coEvery { sender.quote(btcWallet, any(), any(), any()) } returns
            ready(btcWallet, amount = "0.5", fee = "0.001").copy(heldReason = SkipReason.TooManyCoins)
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))

        engine().start(plan(planned(btcWallet).copy(heldReason = SkipReason.TooManyCoins))).join()

        coVerify { storage.insert(any(), match { it.single().skipReason == "TooManyCoins" }) }
    }

    @Test
    fun start_stellarPlannedWithReserve_storesNetworkReserve() = runTest(dispatcher) {
        val xlmWallet = testWallet(testToken(BlockchainType.Stellar, code = "XLM", decimals = 7), source)
        quote(xlmWallet, amount = "10", fee = "0.00001")
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))

        engine().start(plan(planned(xlmWallet).copy(lockedAmount = BigDecimal("1.5")))).join()

        coVerify { storage.insert(any(), match { it.single().skipReason == "NetworkReserve" }) }
    }

    @Test
    fun start_destinationDeletedWhileQuoting_notSent() = runTest(dispatcher) {
        coEvery { sender.quote(btcWallet, any(), any(), any()) } coAnswers {
            every { accountManager.accounts } returns listOf(source)
            ready(btcWallet, amount = "0.5", fee = "0.001")
        }

        val engine = engine()
        engine.start(plan(planned(btcWallet))).join()

        assertEquals(AssetState.NotSent(SkipReason.Interrupted), engine.stateOf(btcWallet))
        coVerify(exactly = 0) { sender.send(any(), any()) }
    }

    @Test
    fun start_destinationMovedToAnotherLevel_nothingSent() = runTest(dispatcher) {
        quote(btcWallet, amount = "0.5", fee = "0.001")
        every { accountManager.accounts } returns listOf(source, destination.copy(level = 1))
        every { storageRouter.levelOf(destination.id) } returns 1

        val engine = engine()
        engine.start(plan(planned(btcWallet))).join()

        assertEquals(AssetState.NotSent(SkipReason.Interrupted), engine.stateOf(btcWallet))
        coVerify(exactly = 0) { sender.send(any(), any()) }
    }

    @Test
    fun start_prepareThrowsNonException_assetsNotSentWithError() = runTest(dispatcher) {
        coEvery { preparer.prepare(any()) } throws KitThrowable("estimate rejected")

        val engine = engine()
        engine.start(plan(planned(btcWallet))).join()

        assertEquals(AssetState.NotSent(SkipReason.Error), engine.stateOf(btcWallet))
    }

    @Test
    fun start_sendThrowsNonException_unacknowledgedAndOtherGroupSent() = runTest(dispatcher) {
        quote(btcWallet, amount = "0.5", fee = "0.001")
        quote(ethWallet, amount = "1.0", fee = "0.01")
        coEvery { sender.send(match { it.wallet == btcWallet }, any()) } throws KitThrowable("rate limited")
        coEvery { sender.send(match { it.wallet == ethWallet }, any()) } returns AssetState.Sent(listOf("hash"))

        val engine = engine()
        engine.start(plan(planned(btcWallet), planned(ethWallet))).join()

        assertEquals(AssetState.Unacknowledged(emptyList()), engine.stateOf(btcWallet))
        assertEquals(AssetState.Sent(listOf("hash")), engine.stateOf(ethWallet))
    }

    @Test
    fun start_prepareFailsWithHostInMessage_keepsNoText() = runTest(dispatcher) {
        coEvery { preparer.prepare(any()) } throws UnknownHostException("user:secret@rpc.example")

        val engine = engine()
        engine.start(plan(planned(btcWallet))).join()

        assertEquals(AssetState.NotSent(SkipReason.Error), engine.stateOf(btcWallet))
    }

    @Test
    fun start_nativeRefusedForFunds_requotesAfterBalanceUpdateAndSendsOnceMore() = runTest(dispatcher) {
        val balance = mockk<IBalanceAdapter> {
            every { balanceData } returnsMany listOf(BalanceData(BigDecimal("0.5")), BalanceData(BigDecimal("0.4")))
            every { balanceUpdatedFlow } returns emptyFlow()
        }
        every { adapterManager.getBalanceAdapterForWallet(btcWallet) } returns balance
        quote(btcWallet, amount = "0.5", fee = "0.001")
        coEvery { sender.send(any(), any()) } returnsMany
            listOf(AssetState.NotSent(SkipReason.InsufficientFunds), AssetState.Sent(listOf("hash")))

        val engine = engine()
        engine.start(plan(planned(btcWallet))).join()

        assertEquals(AssetState.Sent(listOf("hash")), engine.stateOf(btcWallet))
        coVerify(exactly = 2) { sender.quote(btcWallet, any(), any(), any()) }
        coVerify { storage.insertAttempt(destination.id, match { it.attempt == 2 && it.state == "Sending" }) }
    }

    @Test
    fun start_tokenRefusedForFunds_notRetried() = runTest(dispatcher) {
        nativeBalance(ethWallet, "1.01")
        quote(usdtWallet, amount = "100", fee = "0.05")
        quote(ethWallet, amount = "1.0", fee = "0.01")
        coEvery { sender.send(match { it.wallet == usdtWallet }, any()) } returns
            AssetState.NotSent(SkipReason.InsufficientFunds)
        coEvery { sender.send(match { it.wallet == ethWallet }, any()) } returns AssetState.Sent(listOf("hash"))

        val engine = engine()
        engine.start(plan(planned(ethWallet), planned(usdtWallet))).join()

        assertEquals(AssetState.NotSent(SkipReason.InsufficientFunds), engine.stateOf(usdtWallet))
        coVerify(exactly = 1) { sender.send(match { it.wallet == usdtWallet }, any()) }
    }

    @Test
    fun start_confirmedParams_requoteKeepsThem() = runTest(dispatcher) {
        val confirmed = object : SendParams {}
        quote(btcWallet, amount = "0.5", fee = "0.001")
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))

        engine().start(plan(planned(btcWallet).copy(confirmedParams = confirmed))).join()

        coVerify { sender.quote(btcWallet, any(), FeeLevel.Normal, confirmed) }
    }

    @Test
    fun start_whileRunning_returnsTheRunningJob() = runTest(dispatcher) {
        quote(btcWallet, amount = "0.5", fee = "0.001")
        coEvery { sender.send(any(), any()) } coAnswers { awaitCancellation() }
        val engine = engine()

        val running = engine.start(plan(planned(btcWallet)))
        advanceUntilIdle()
        val second = engine.start(plan(planned(ethWallet)))

        assertSame(running, second)
        assertEquals(setOf(btcWallet.tokenQueryId), engine.state.value.assets.keys)
        running.cancel()
    }

    @Test
    fun init_unfinishedTransfer_normalizesAndFinishes() = runTest(dispatcher) {
        coEvery { storage.unfinishedTransfers() } returns listOf(stored("Sending", finished = false))

        engine()
        advanceUntilIdle()

        coVerify { storage.updateAttempt(destination.id, match { it.state == "Unacknowledged" }) }
        coVerify { storage.setEngineFinished(destination.id, TRANSFER_ID, true) }
    }

    @Test
    fun init_storeOpenedLaterWithUnfinishedTransfer_normalizesIt() = runTest(dispatcher) {
        engine()
        advanceUntilIdle()
        coEvery { storage.unfinishedTransfers() } returns listOf(stored("Sending", finished = false))

        openedStores.value = 2
        advanceUntilIdle()

        coVerify { storage.updateAttempt(destination.id, match { it.state == "Unacknowledged" }) }
        coVerify { storage.setEngineFinished(destination.id, TRANSFER_ID, true) }
    }

    @Test
    fun start_newDestinationBeam_sendsToAddressPeekedAfterSavingNeverToOwn() = runTest(dispatcher) {
        val beamWallet = testWallet(testToken(BlockchainType.Beam, code = "BEAM"), source)
        coEvery { resolver.destination(destination, beamWallet.token) } returns
            DestinationAddress(PEEKED_BEAM, beamWallet.token)
        coEvery { sender.quote(beamWallet, any(), any(), any()) } answers {
            ready(beamWallet, "1", "0.01", secondArg())
        }
        val sent = mutableListOf<Quote.Ready>()
        coEvery { sender.send(capture(sent), any()) } returns AssetState.Sent(listOf("hash"))
        val estimate = planned(beamWallet).copy(destinationAddress = null, sourceAddress = OWN_BEAM)

        engine().start(plan(estimate).copy(isNewDestination = true)).join()

        assertEquals(listOf(PEEKED_BEAM), sent.map { it.address })
        coVerify(exactly = 0) { sender.send(match { it.address == OWN_BEAM }, any()) }
        coVerifyOrder {
            preparer.prepare(any())
            resolver.destination(destination, beamWallet.token)
            storage.upsertAsset(destination.id, match { it.destinationAddress == PEEKED_BEAM })
            sender.send(any(), any())
        }
    }

    @Test
    fun start_newDestinationBeamPeekUnavailable_notSentRetriably() = runTest(dispatcher) {
        val beamWallet = testWallet(testToken(BlockchainType.Beam, code = "BEAM"), source)
        coEvery { resolver.destination(destination, beamWallet.token) } returns DestinationUnavailable
        val estimate = planned(beamWallet).copy(destinationAddress = null, sourceAddress = OWN_BEAM)

        val engine = engine()
        engine.start(plan(estimate).copy(isNewDestination = true)).join()

        assertEquals(AssetState.NotSent(SkipReason.AddressUnavailable), engine.stateOf(beamWallet))
        coVerify(exactly = 0) { sender.quote(any(), any(), any(), any()) }
        coVerify(exactly = 0) { sender.send(any(), any()) }
    }

    @Test
    fun start_peekedAddressEqualsSourceAddress_notSent() = runTest(dispatcher) {
        val beamWallet = testWallet(testToken(BlockchainType.Beam, code = "BEAM"), source)
        coEvery { resolver.destination(destination, beamWallet.token) } returns
            DestinationAddress(OWN_BEAM, beamWallet.token)
        val estimate = planned(beamWallet).copy(destinationAddress = null, sourceAddress = OWN_BEAM)

        val engine = engine()
        engine.start(plan(estimate).copy(isNewDestination = true)).join()

        assertEquals(AssetState.NotSent(SkipReason.AddressUnavailable), engine.stateOf(beamWallet))
        coVerify(exactly = 0) { sender.send(any(), any()) }
    }

    @Test
    fun start_retryWithoutStoredUnsentAsset_marksItNothingLeft() = runTest(dispatcher) {
        quote(ethWallet, amount = "1.0", fee = "0.01")
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))
        coEvery { storage.transfersForAccount(destination.id) } returns listOf(stored("NotSent", reason = "Offline"))

        engine().start(plan(planned(ethWallet), transferId = TRANSFER_ID)).join()

        val btcRows = mutableListOf<EmergencyTransferAsset>()
        coVerify { storage.upsertAsset(destination.id, capture(btcRows)) }
        val marked = btcRows.single { it.tokenQueryId == btcWallet.tokenQueryId }
        assertEquals("NothingLeft" to null, marked.skipReason to marked.plannedAt)
    }

    @Test
    fun start_retryWithUnsentAssetWalletDisabled_keepsItsStoredState() = runTest(dispatcher) {
        quote(ethWallet, amount = "1.0", fee = "0.01")
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))
        coEvery { walletManager.getWallets(source) } returns listOf(ethWallet)
        coEvery { storage.transfersForAccount(destination.id) } returns listOf(stored("NotSent", reason = "Offline"))

        engine().start(plan(planned(ethWallet), transferId = TRANSFER_ID)).join()

        coVerify(exactly = 0) {
            storage.upsertAsset(destination.id, match { it.tokenQueryId == btcWallet.tokenQueryId })
        }
    }

    @Test
    fun start_retryWithoutStoredSentAsset_leavesItTracked() = runTest(dispatcher) {
        quote(ethWallet, amount = "1.0", fee = "0.01")
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))
        coEvery { storage.transfersForAccount(destination.id) } returns listOf(stored("Sent"))

        engine().start(plan(planned(ethWallet), transferId = TRANSFER_ID)).join()

        coVerify(exactly = 0) {
            storage.upsertAsset(destination.id, match { it.tokenQueryId == btcWallet.tokenQueryId })
        }
    }

    @Test
    fun start_retryWhileTokenSendStillPending_tokenNotSentAgain() = runTest(dispatcher) {
        nativeBalance(ethWallet, "1.01")
        quote(usdtWallet, amount = "100", fee = "0.05")
        quote(ethWallet, amount = "1.0", fee = "0.01")
        // The first run's token send is registered pending; the kit shows the token balance until a block has it.
        every { adapterManager.getAdjustedBalanceData(usdtWallet) } returns BalanceData(BigDecimal.ZERO)
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))

        val engine = engine()
        engine.start(plan(planned(ethWallet), planned(usdtWallet), transferId = TRANSFER_ID)).join()

        coVerify(exactly = 0) { sender.send(match { it.wallet == usdtWallet }, any()) }
        assertEquals(AssetState.NotSent(SkipReason.Locked), engine.stateOf(usdtWallet))
        coVerify(exactly = 1) { sender.send(match { it.wallet == ethWallet }, any()) }
    }

    @Test
    fun start_storageFailsBeforeSending_endsInterruptedWithoutCrashing() = runTest(dispatcher) {
        quote(btcWallet, amount = "0.5", fee = "0.001")
        coEvery { storage.insert(any(), any()) } throws IllegalStateException("disk full")

        val engine = engine()
        val job = engine.start(plan(planned(btcWallet)))
        job.join()

        assertFalse(job.isCancelled)
        assertFalse(engine.state.value.running)
        assertEquals(AssetState.NotSent(SkipReason.Interrupted), engine.stateOf(btcWallet))
        coVerify(exactly = 0) { sender.send(any(), any()) }
    }

    @Test
    fun start_storageFailsAfterBroadcast_endsUnacknowledgedWithoutCrashing() = runTest(dispatcher) {
        quote(btcWallet, amount = "0.5", fee = "0.001")
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))
        coEvery { storage.updateAttempt(any(), any()) } throws IllegalStateException("store closed")

        val engine = engine()
        val job = engine.start(plan(planned(btcWallet)))
        job.join()

        assertFalse(job.isCancelled)
        assertEquals(AssetState.Unacknowledged(emptyList()), engine.stateOf(btcWallet))
    }

    @Test
    fun start_destinationLevelChangedOnlyInStorage_nothingSent() = runTest(dispatcher) {
        quote(btcWallet, amount = "0.5", fee = "0.001")
        // The cached accounts still say level 0: only storage knows the destination moved to a duress level.
        every { storageRouter.levelOf(destination.id) } returns 1

        val engine = engine()
        engine.start(plan(planned(btcWallet))).join()

        assertEquals(AssetState.NotSent(SkipReason.Interrupted), engine.stateOf(btcWallet))
        coVerify(exactly = 0) { sender.send(any(), any()) }
    }

    @Test
    fun start_tokenRefusedForStaleSequence_resentAsNextAttempt() = runTest(dispatcher) {
        nativeBalance(ethWallet, "1.01")
        nativeProvider(usdtWallet, "1.01")
        quote(usdtWallet, amount = "100", fee = "0.05")
        quote(ethWallet, amount = "1.0", fee = "0.01")
        coEvery { sender.send(match { it.wallet == usdtWallet }, any()) } returnsMany
            listOf(AssetState.NotSent(SkipReason.StaleSequence), AssetState.Sent(listOf("token-hash")))
        coEvery { sender.send(match { it.wallet == ethWallet }, any()) } returns AssetState.Sent(listOf("hash"))

        val engine = engine()
        engine.start(plan(planned(ethWallet), planned(usdtWallet))).join()

        assertEquals(AssetState.Sent(listOf("token-hash")), engine.stateOf(usdtWallet))
        coVerify {
            storage.insertAttempt(
                destination.id,
                match { it.tokenQueryId == usdtWallet.tokenQueryId && it.attempt == 2 && it.state == "Sending" },
            )
        }
    }

    @Test
    fun start_destinationDeletedAfterStaleSequenceRefusal_notResent() = runTest(dispatcher) {
        nativeBalance(btcWallet, "0.5")
        quote(btcWallet, amount = "0.5", fee = "0.001")
        coEvery { sender.send(any(), any()) } coAnswers {
            every { accountManager.accounts } returns listOf(source)
            AssetState.NotSent(SkipReason.StaleSequence)
        }

        val engine = engine()
        engine.start(plan(planned(btcWallet))).join()

        assertEquals(AssetState.NotSent(SkipReason.Interrupted), engine.stateOf(btcWallet))
        coVerify(exactly = 1) { sender.send(any(), any()) }
    }

    @Test
    fun start_retryRecordDeletedMeanwhile_recordsTransferAgainBeforeSending() = runTest(dispatcher) {
        quote(btcWallet, amount = "0.7", fee = "0.001")
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))

        engine().start(plan(planned(btcWallet), transferId = TRANSFER_ID)).join()

        coVerifyOrder {
            storage.insert(
                match { it.id == TRANSFER_ID && it.sourceAccountId == source.id && !it.engineFinished },
                match { it.single().tokenQueryId == btcWallet.tokenQueryId },
            )
            sender.send(any(), any())
        }
    }

    @Test
    fun start_prepareFails_statesPreparationFailureWithoutRecord() = runTest(dispatcher) {
        coEvery { preparer.prepare(any()) } throws KitThrowable("disk full")

        val engine = engine()
        engine.start(plan(planned(btcWallet))).join()

        assertTrue(engine.state.value.preparationFailed)
        coVerify(exactly = 0) { storage.insert(any(), any()) }
    }

    @Test
    fun reconcile_retryWithNothingPlanned_marksUnsentEnabledAssetNothingLeftWithoutSending() = runTest(dispatcher) {
        coEvery { storage.transfersForAccount(destination.id) } returns listOf(stored("NotSent", reason = "Offline"))

        engine().reconcile(plan(transferId = TRANSFER_ID)).join()

        val rows = mutableListOf<EmergencyTransferAsset>()
        coVerify { storage.upsertAsset(destination.id, capture(rows)) }
        assertEquals("NothingLeft" to null, rows.single().let { it.skipReason to it.plannedAt })
        coVerify(exactly = 0) { sender.send(any(), any()) }
    }

    @Test
    fun reconcile_storageFails_endsWithoutCrashing() = runTest(dispatcher) {
        coEvery { storage.transfersForAccount(destination.id) } throws IllegalStateException("store closed")

        val job = engine().reconcile(plan(transferId = TRANSFER_ID))
        job.join()

        assertFalse(job.isCancelled)
    }

    @Test
    fun cleanup_finishedRecordClaimedReceiptOtherWaitsByAmount_keepsIt() = runTest(dispatcher) {
        val claiming = stored("Confirmed").let { it.copy(transfer = it.transfer.copy(id = "claiming")) }
        val waiting = stored("Unacknowledged").let { record ->
            record.copy(attempts = record.attempts.map { it.copy(txHashes = emptyList()) })
        }
        coEvery { storage.transfersForAccount(any()) } returns listOf(claiming, waiting)

        engine().cleanup()

        coVerify(exactly = 0) { storage.delete(any(), any()) }
    }

    @Test
    fun activateSource_otherAccountActive_writesActiveAccountOnIo() = runTest(dispatcher) {
        val io = MarkingDispatcher(dispatcher)
        var onIo = false
        every { accountManager.activeAccount } returns destination
        every { accountManager.setActiveAccountId(source.id) } answers { onIo = io.isCurrent }
        every { walletManager.activeWalletsAccountIdFlow } returns MutableStateFlow(source.id)

        engine(withIo(io)).activateSource(source)

        assertTrue(onIo)
    }

    @Test
    fun handOffToDestination_writesActiveAccountOnIo() = runTest(dispatcher) {
        val io = MarkingDispatcher(dispatcher)
        var onIo = false
        every { accountManager.setActiveAccountId(destination.id) } answers { onIo = io.isCurrent }

        engine(withIo(io)).handOffToDestination(destination.id, promptBackup = false)

        assertTrue(onIo)
    }

    @Test
    fun start_lockedPartGoneBySendTime_lockMarkerClearedBeforeSending() = runTest(dispatcher) {
        quote(btcWallet, amount = "3", fee = "0.001")
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))

        engine().start(plan(planned(btcWallet).copy(lockedAmount = BigDecimal("2")))).join()

        coVerifyOrder {
            storage.insert(any(), match { it.single().skipReason == "Locked" })
            storage.upsertAsset(destination.id, match { it.skipReason == null && it.plannedAt != null })
            storage.insertAttempt(destination.id, match { it.state == "Sending" })
        }
    }

    @Test
    fun start_lockedPartAppearsBySendTime_lockMarkerStoredBeforeSending() = runTest(dispatcher) {
        coEvery { sender.quote(btcWallet, any(), any(), any()) } returns
            ready(btcWallet, amount = "1", fee = "0.001").copy(lockedAmount = BigDecimal("2"))
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))

        engine().start(plan(planned(btcWallet))).join()

        coVerifyOrder {
            storage.insert(any(), match { it.single().skipReason == null })
            storage.upsertAsset(destination.id, match { it.skipReason == "Locked" && it.plannedAt != null })
            storage.insertAttempt(destination.id, match { it.state == "Sending" })
        }
    }

    @Test
    fun start_lockedPartHeldBySizeBySendTime_reasonRewrittenBeforeSending() = runTest(dispatcher) {
        coEvery { sender.quote(btcWallet, any(), any(), any()) } returns ready(btcWallet, amount = "1", fee = "0.001")
            .copy(lockedAmount = BigDecimal("2"), heldReason = SkipReason.TooManyCoins)
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))

        engine().start(plan(planned(btcWallet).copy(lockedAmount = BigDecimal("2")))).join()

        coVerifyOrder {
            storage.insert(any(), match { it.single().skipReason == "Locked" })
            storage.upsertAsset(destination.id, match { it.skipReason == "TooManyCoins" && it.plannedAt != null })
            storage.insertAttempt(destination.id, match { it.state == "Sending" })
        }
    }

    @Test
    fun start_sendReportsBuiltTotals_attemptKeepsThemOverQuote() = runTest(dispatcher) {
        quote(btcWallet, amount = "3", fee = "0.001")
        coEvery { sender.send(any(), any()) } returns
            AssetState.Sent(listOf("tx1", "tx2"), SendTotals(BigDecimal("2.95"), BigDecimal("0.0002")))

        engine().start(plan(planned(btcWallet))).join()

        coVerify {
            storage.updateAttempt(
                destination.id,
                match {
                    it.state == "Sent" && it.txHashes == listOf("tx1", "tx2") &&
                        BigDecimal("2.95").compareTo(it.amount) == 0 && BigDecimal("0.0002").compareTo(it.fee) == 0
                },
            )
        }
    }

    @Test
    fun handOffToDestination_duringRun_remainingSendsGoOnThenHandsOff() = runTest(dispatcher) {
        nativeBalance(ethWallet, "1.01")
        quote(usdtWallet, amount = "100", fee = "0.05")
        quote(ethWallet, amount = "1.0", fee = "0.01")
        var active = source
        every { accountManager.activeAccount } answers { active }
        every { accountManager.setActiveAccountId(destination.id) } answers { active = destination }
        val tokenSent = CompletableDeferred<SendOutcome>()
        coEvery { sender.send(match { it.wallet == usdtWallet }, any()) } coAnswers { tokenSent.await() }
        coEvery { sender.send(match { it.wallet == ethWallet }, any()) } returns AssetState.Sent(listOf("eth"))
        val engine = engine()
        val run = engine.start(plan(planned(ethWallet), planned(usdtWallet)))
        advanceUntilIdle()

        engine.handOffToDestination(destination.id, promptBackup = true)
        tokenSent.complete(AssetState.Sent(listOf("usdt")))
        run.join()
        advanceUntilIdle()

        assertEquals(AssetState.Sent(listOf("eth")), engine.stateOf(ethWallet))
        verify { accountManager.requestBackupPrompt(destination) }
        assertSame(destination, active)
    }

    @Test
    fun cancelHandOff_queuedDuringRun_activeAccountUnchangedAfterRun() = runTest(dispatcher) {
        quote(btcWallet, amount = "3", fee = "0.001")
        val sent = CompletableDeferred<SendOutcome>()
        coEvery { sender.send(any(), any()) } coAnswers { sent.await() }
        val engine = engine()
        val run = engine.start(plan(planned(btcWallet)))
        advanceUntilIdle()

        engine.handOffToDestination(destination.id, promptBackup = true)
        engine.cancelHandOff()
        sent.complete(AssetState.Sent(listOf("hash")))
        run.join()
        advanceUntilIdle()

        verify(exactly = 0) { accountManager.setActiveAccountId(any()) }
        verify(exactly = 0) { accountManager.requestBackupPrompt(any()) }
    }

    @Test
    fun handOffToDestination_withoutBackup_activatesAndPromptsBackup() = runTest(dispatcher) {
        engine().handOffToDestination(destination.id, promptBackup = true)

        verify { accountManager.setActiveAccountId(destination.id) }
        verify { accountManager.requestBackupPrompt(destination) }
    }

    @Test
    fun handOffToDestination_backupScreenOpened_activatesWithoutPrompt() = runTest(dispatcher) {
        engine().handOffToDestination(destination.id, promptBackup = false)

        verify { accountManager.setActiveAccountId(destination.id) }
        verify(exactly = 0) { accountManager.requestBackupPrompt(any()) }
    }

    @Test
    fun handOffToDestination_backedUp_activatesWithoutPrompt() = runTest(dispatcher) {
        val backedUp = destination.copy(isBackedUp = true)
        every { accountManager.account(destination.id) } returns backedUp

        engine().handOffToDestination(destination.id, promptBackup = true)

        verify { accountManager.setActiveAccountId(destination.id) }
        verify(exactly = 0) { accountManager.requestBackupPrompt(any()) }
    }

    @Test
    fun handOffToDestination_destinationDeleted_activeAccountUnchanged() = runTest(dispatcher) {
        every { accountManager.account(destination.id) } returns null

        engine().handOffToDestination(destination.id, promptBackup = true)

        verify(exactly = 0) { accountManager.setActiveAccountId(any()) }
        verify(exactly = 0) { accountManager.requestBackupPrompt(any()) }
    }
}

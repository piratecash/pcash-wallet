package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.entities.EmergencyTransfer
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.EmergencyTransferWithDetails
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.days

class EmergencyTransferRetentionTest {

    @Test
    fun shouldDelete_allConfirmed_deletes() {
        assertTrue(record(attempts = listOf(attempt(state = "Confirmed"))).shouldDelete(NOW))
    }

    @Test
    fun shouldDelete_engineNotFinished_keeps() {
        assertFalse(record(finished = false, attempts = listOf(attempt(state = "Confirmed"))).shouldDelete(NOW))
    }

    @Test
    fun shouldDelete_sentNotDismissed_keeps() {
        assertFalse(record(attempts = listOf(attempt(state = "Sent"))).shouldDelete(NOW))
    }

    @Test
    fun shouldDelete_retriableNotSentNotDismissed_keeps() {
        assertFalse(record(attempts = listOf(attempt(state = "NotSent", reason = "Offline"))).shouldDelete(NOW))
    }

    @Test
    fun shouldDelete_finalNotSentNotDismissed_keeps() {
        assertFalse(record(attempts = listOf(attempt(state = "NotSent", reason = "BelowFee"))).shouldDelete(NOW))
    }

    @Test
    fun shouldDelete_lockedSkipAfterConfirmedSend_keeps() {
        val record = record(skipReason = "Locked", attempts = listOf(attempt(state = "Confirmed")))

        assertFalse(record.shouldDelete(NOW))
    }

    @Test
    fun shouldDelete_notConfirmedLatestAttempt_keeps() {
        assertFalse(record(attempts = listOf(attempt(state = "NotConfirmed"))).shouldDelete(NOW))
    }

    @Test
    fun shouldDelete_retryConfirmedAfterNotSent_deletes() {
        val attempts = listOf(attempt(1, "NotSent", "Offline"), attempt(2, "Confirmed"))

        assertTrue(record(attempts = attempts).shouldDelete(NOW))
    }

    @Test
    fun shouldDelete_dismissedNothingWaiting_deletes() {
        val record = record(dismissedAt = NOW, attempts = listOf(attempt(state = "NotSent", reason = "Offline")))

        assertTrue(record.shouldDelete(NOW))
    }

    @Test
    fun shouldDelete_dismissedWaitingUnder30Days_keeps() {
        val dismissedAt = NOW - 29.days.inWholeMilliseconds

        assertFalse(record(dismissedAt = dismissedAt, attempts = listOf(attempt(state = "Sent"))).shouldDelete(NOW))
    }

    @Test
    fun shouldDelete_dismissedWaiting30Days_deletes() {
        val dismissedAt = NOW - 30.days.inWholeMilliseconds

        assertTrue(record(dismissedAt = dismissedAt, attempts = listOf(attempt(state = "Sent"))).shouldDelete(NOW))
    }

    @Test
    fun shouldDelete_replacedLatestAttempt_keeps() {
        assertFalse(record(attempts = listOf(attempt(state = "Replaced"))).shouldDelete(NOW))
    }

    @Test
    fun shouldDelete_nothingLeftAfterNotSent_deletes() {
        val record = record(
            skipReason = "NothingLeft",
            plannedAt = null,
            attempts = listOf(attempt(state = "NotSent", reason = "Offline")),
        )

        assertTrue(record.shouldDelete(NOW))
    }

    @Test
    fun shouldDelete_claimedReceiptWhileOtherRecordWaitsByAmount_keeps() {
        val claiming = record(id = "claiming", attempts = listOf(attempt(state = "Confirmed", hashes = listOf("h"))))
        val waiting = record(attempts = listOf(attempt(state = "Unacknowledged")))

        assertFalse(claiming.shouldDelete(NOW, listOf(claiming, waiting)))
    }

    @Test
    fun shouldDelete_claimedReceiptOtherRecordWaitsByHash_deletes() {
        val claiming = record(id = "claiming", attempts = listOf(attempt(state = "Confirmed", hashes = listOf("h"))))
        val waiting = record(attempts = listOf(attempt(state = "Sent", hashes = listOf("other"))))

        assertTrue(claiming.shouldDelete(NOW, listOf(claiming, waiting)))
    }

    @Test
    fun canTransferRest_waitingAttemptSourceVisible_true() {
        assertTrue(record(attempts = listOf(attempt(state = "Sent"))).canTransferRest(setOf("source", "dest")))
    }

    @Test
    fun canTransferRest_retriableNotSentSourceHidden_false() {
        val record = record(attempts = listOf(attempt(state = "NotSent", reason = "Offline")))

        assertFalse(record.canTransferRest(setOf("dest")))
    }

    @Test
    fun canTransferRest_allConfirmed_false() {
        assertFalse(record(attempts = listOf(attempt(state = "Confirmed"))).canTransferRest(setOf("source", "dest")))
    }

    @Test
    fun canTransferRest_reserveLeftAfterConfirmedSend_false() {
        val record = record(skipReason = "NetworkReserve", attempts = listOf(attempt(state = "Confirmed")))

        assertFalse(record.canTransferRest(setOf("source", "dest")))
    }

    @Test
    fun canTransferRest_tooManyCoinsLeftAfterConfirmedSend_trueAndKept() {
        val record = record(skipReason = SkipReason.TooManyCoins.name, attempts = listOf(attempt(state = "Confirmed")))

        assertTrue(record.canTransferRest(setOf("source", "dest")))
        assertFalse(record.shouldDelete(NOW))
    }

    @Test
    fun canTransferRest_finalSkipInLastRun_false() {
        val record = record(skipReason = "BelowFee", plannedAt = null, attempts = emptyList())

        assertFalse(record.canTransferRest(setOf("source", "dest")))
    }

    @Test
    fun isShownFor_destinationOrSourceActiveBothVisible_true() {
        val record = record(attempts = emptyList())

        assertTrue(record.isShownFor("dest", setOf("source", "dest")))
        assertTrue(record.isShownFor("source", setOf("source", "dest")))
    }

    @Test
    fun isShownFor_oneEndHidden_false() {
        val record = record(attempts = emptyList())

        assertFalse(record.isShownFor("dest", setOf("dest")))
        assertFalse(record.isShownFor("source", setOf("source")))
    }

    @Test
    fun isShownFor_otherActiveAccount_false() {
        assertFalse(record(attempts = emptyList()).isShownFor("other", setOf("source", "dest", "other")))
    }

    @Test
    fun isShownFor_dismissed_false() {
        assertFalse(record(dismissedAt = NOW, attempts = emptyList()).isShownFor("dest", setOf("source", "dest")))
    }

    @Test
    fun mapper_replaced_roundTrips() {
        val (column, reason) = EmergencyTransferMapper.attemptColumns(AssetState.Replaced)

        assertEquals(AssetState.Replaced, EmergencyTransferMapper.state(attempt(state = column, reason = reason)))
    }

    @Test
    fun normalization_sendingAttempt_becomesUnacknowledged() {
        val sending = attempt(state = "Sending").copy(txHashes = listOf("hash"))

        val result = record(finished = false, attempts = listOf(sending)).normalization(NOW)

        assertEquals(listOf(sending.copy(state = "Unacknowledged")), result.updated)
        assertEquals(emptyList<EmergencyTransferAttempt>(), result.inserted)
    }

    @Test
    fun normalization_assetWithoutAttempt_insertsInterrupted() {
        val result = record(finished = false, attempts = emptyList()).normalization(NOW)

        assertEquals(listOf("NotSent" to "Interrupted"), result.inserted.map { it.state to it.reason })
        assertEquals(listOf(TOKEN), result.inserted.map { it.tokenQueryId })
    }

    @Test
    fun normalization_skippedAsset_insertsNothing() {
        val record = record(finished = false, skipReason = "BelowFee", plannedAt = null, attempts = emptyList())

        assertEquals(emptyList<EmergencyTransferAttempt>(), record.normalization(NOW).inserted)
    }

    @Test
    fun normalization_retryKilledBeforeItsAttempt_insertsInterruptedAfterOldOne() {
        val earlier = attempt(1, "NotSent", "Offline", startedAt = RUN_START - 1)

        val result = record(finished = false, attempts = listOf(earlier)).normalization(NOW)

        assertEquals(listOf(2 to "Interrupted"), result.inserted.map { it.attempt to it.reason })
    }

    @Test
    fun normalization_attemptOfThisRun_insertsNothing() {
        val result = record(finished = false, attempts = listOf(attempt(state = "Sending"))).normalization(NOW)

        assertEquals(emptyList<EmergencyTransferAttempt>(), result.inserted)
    }

    @Test
    fun mapper_notSentWithDetail_roundTrips() {
        val state = AssetState.NotSent(SkipReason.NotEnoughForFee, "ETH")
        val (column, reason) = EmergencyTransferMapper.attemptColumns(state)

        assertEquals(state, EmergencyTransferMapper.state(attempt(state = column, reason = reason)))
    }

    @Test
    fun mapper_errorTextOrBusyWait_storesOnlyTheReason() {
        val error = AssetState.NotSent(SkipReason.Error, "https://user:secret@rpc.example/v1")

        assertEquals("Error", EmergencyTransferMapper.attemptColumns(error).second)
        assertEquals("Busy", EmergencyTransferMapper.skipColumn(AssetState.Skipped(SkipReason.Busy, "120")))
    }

    @Test
    fun mapper_unknownReason_decodesAsError() {
        assertEquals(SkipReason.Error, EmergencyTransferMapper.reason("Removed:x").reason)
    }

    private fun record(
        id: String = ID,
        finished: Boolean = true,
        dismissedAt: Long? = null,
        skipReason: String? = null,
        plannedAt: Long? = RUN_START,
        attempts: List<EmergencyTransferAttempt>,
    ) = EmergencyTransferWithDetails(
        transfer = EmergencyTransfer(id, "dest", "source", 0L, "Normal", finished, dismissedAt),
        assets = listOf(EmergencyTransferAsset(ID, TOKEN, "to", "from", skipReason, plannedAt = plannedAt)),
        attempts = attempts,
    )

    private fun attempt(
        number: Int = 1,
        state: String,
        reason: String? = null,
        startedAt: Long = RUN_START,
        hashes: List<String> = emptyList(),
    ) = EmergencyTransferAttempt(
        id = "a$number",
        transferId = ID,
        tokenQueryId = TOKEN,
        attempt = number,
        txHashes = hashes,
        amount = null,
        fee = null,
        feeTokenQueryId = null,
        feeFiat = null,
        state = state,
        reason = reason,
        startedAt = startedAt,
    )

    private companion object {
        const val ID = "t1"
        const val TOKEN = "bitcoin|native"
        val NOW = 100.days.inWholeMilliseconds
        val RUN_START = 99.days.inWholeMilliseconds
    }
}

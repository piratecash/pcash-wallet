package cash.p.terminal.modules.emergencytransfer

import org.junit.Test
import kotlin.test.assertEquals

class EmergencyTransferModelsTest {

    @Test
    fun manualAction_destinationIsTheProblem_neverSendManuallyWhateverRetry() {
        val destinationReasons = listOf(
            SkipReason.DestinationNotControlled,
            SkipReason.Unsupported,
            SkipReason.AddressCheckFailed,
            SkipReason.SameAddress,
            SkipReason.AddressUnavailable,
        )

        val actions = destinationReasons.flatMap { reason -> listOf(true, false).map(reason::manualAction) }.toSet()

        assertEquals(setOf(ManualAction.AvoidDestination), actions)
    }

    @Test
    fun manualAction_retriableReasonWithoutRetry_sendManually() {
        assertEquals(ManualAction.RetryLater, SkipReason.Offline.manualAction(canRetry = true))
        assertEquals(ManualAction.SendManually, SkipReason.Offline.manualAction(canRetry = false))
    }

    @Test
    fun manualAction_tooManyCoins_transferRestOrSendManually() {
        assertEquals(ManualAction.TransferRest, SkipReason.TooManyCoins.manualAction(canRetry = true))
        assertEquals(ManualAction.SendManually, SkipReason.TooManyCoins.manualAction(canRetry = false))
    }

    @Test
    fun manualAction_networkReserve_noAction() {
        assertEquals(listOf(null, null), listOf(true, false).map(SkipReason.NetworkReserve::manualAction))
    }
}

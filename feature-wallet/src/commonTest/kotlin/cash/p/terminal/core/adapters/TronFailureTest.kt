package cash.p.terminal.core.adapters

import cash.p.terminal.core.LocalizedException
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.emergency_transfer_reason_busy
import cash.p.terminal.resources.send_rejected_by_network
import cash.p.terminal.resources.tron_transaction_would_fail
import io.horizontalsystems.tronkit.TronKit.TransactionError
import io.horizontalsystems.tronkit.network.NodeResponseError
import org.jetbrains.compose.resources.StringResource
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class TronFailureTest {

    @Test
    fun toTronFailure_broadcastRefused_showsNodeReason() = assertText(
        TransactionError.BroadcastFailed("CONTRACT_VALIDATE_ERROR", "balance is not sufficient", "hash"),
        Res.string.send_rejected_by_network,
        "balance is not sufficient",
    )

    @Test
    fun toTronFailure_broadcastRefusedWithoutMessage_showsCode() = assertText(
        TransactionError.BroadcastFailed("SIGERROR", " ", null),
        Res.string.send_rejected_by_network,
        "SIGERROR",
    )

    @Test
    fun toTronFailure_nodeTextWithControlCharacters_isSanitizedAndCut() = assertText(
        TransactionError.BroadcastFailed("SIGERROR", "bad\n\u202Esig" + "x".repeat(500), null),
        Res.string.send_rejected_by_network,
        ("bad sig" + "x".repeat(500)).take(200),
    )

    @Test
    fun toTronFailure_busyNode_showsBusy() =
        assertText(NodeResponseError("busy", "SERVER_BUSY"), Res.string.emergency_transfer_reason_busy)

    @Test
    fun toTronFailure_revert_showsTransactionWouldFail() = assertText(
        NodeResponseError("estimateEnergy error: CONTRACT_EXE_ERROR - REVERT", "CONTRACT_EXE_ERROR"),
        Res.string.tron_transaction_would_fail,
    )

    @Test
    fun toTronFailure_refusedToBuild_showsReasonWithoutTechnicalPrefixes() = listOf(
        "createTransaction error: Validate TransferContract error, balance is not sufficient.",
        "createTransaction error: class org.tron.core.exception.ContractValidateException : " +
            "Validate TransferContract error, balance is not sufficient.",
    ).forEach { message ->
        assertText(
            NodeResponseError(message),
            Res.string.send_rejected_by_network,
            "Validate TransferContract error, balance is not sufficient.",
        )
    }

    @Test
    fun toTronFailure_notFromNode_returnsSameError() {
        val error = IOException("timeout")

        assertSame<Throwable>(error, error.toTronFailure())
    }

    private fun assertText(error: Throwable, text: StringResource, vararg args: Any) {
        val failure = error.toTronFailure() as LocalizedException
        assertEquals(text, failure.errorTextRes)
        assertEquals(args.toList(), failure.formatArgs.toList())
    }
}

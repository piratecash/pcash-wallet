package cash.p.terminal.core.adapters.zcash.session

import cash.p.zcash.PreparedTransaction
import cash.p.zcash.SendSummary
import cash.p.zcash.TransactionPlan

/** A transaction [ZcashSession.broadcastReserved] reserves and sends. */
sealed interface ZcashOutgoing {
    /** Signed elsewhere; with [requireOwnInputs] false it may spend no input of this account. */
    class Raw(val transaction: ByteArray, val height: Int, val requireOwnInputs: Boolean) : ZcashOutgoing

    /** Signed by this app. With a [summary] the SDK keeps the send and resends it until it is mined. */
    data class Signed(
        val signedPackage: PreparedTransaction,
        val plan: TransactionPlan,
        val summary: SendSummary?,
    ) : ZcashOutgoing
}

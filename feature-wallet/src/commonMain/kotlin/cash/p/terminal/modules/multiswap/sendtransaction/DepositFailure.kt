package cash.p.terminal.modules.multiswap.sendtransaction

import cash.p.terminal.core.EvmError
import cash.p.terminal.core.HardwareWalletSupport
import cash.p.terminal.ledger.domain.LedgerNotFoundException
import cash.p.terminal.ledger.domain.LedgerUsbPermissionDeniedException
import cash.p.terminal.modules.offline.OfflineOperationBlockedException
import cash.p.terminal.modules.send.isHardwareWalletCancelled
import cash.p.terminal.wallet.hardware.HardwareSigningException
import io.horizontalsystems.bitcoincore.managers.SendValueErrors

/** True when [this] is raised before the broadcast; any other failure may hide a sent transaction. */
internal fun Throwable.isBeforeBroadcast(): Boolean = when (this) {
    is HardwareSigningException,
    is LedgerNotFoundException,
    is LedgerUsbPermissionDeniedException,
    is OfflineOperationBlockedException,
    is EvmError.InsufficientBalanceWithFee,
    is SendValueErrors -> true

    else -> isHardwareWalletCancelled() ||
        HardwareWalletSupport.isReportedBySdk(this) ||
        cause is SendValueErrors
}

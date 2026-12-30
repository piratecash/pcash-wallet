package cash.p.terminal.modules.eip20approve

import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.adapters.toTronFailure
import cash.p.terminal.core.orUnexpectedError
import cash.p.terminal.modules.send.hardwareWalletErrorMessage
import cash.p.terminal.modules.send.toSendCaution

/** What a failed approve or revoke shows to the user. */
internal fun Throwable.approveErrorMessage(): String =
    hardwareWalletErrorMessage() ?: when (val failure = toTronFailure()) {
        is LocalizedException,
        is TransactionMaybeSentException,
        is IllegalStateException -> failure.toSendCaution().s.toString()

        else -> null.orUnexpectedError()
    }

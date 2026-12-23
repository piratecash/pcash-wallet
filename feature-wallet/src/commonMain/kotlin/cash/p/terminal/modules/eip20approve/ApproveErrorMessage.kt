package cash.p.terminal.modules.eip20approve

import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.adapters.toTronFailure
import cash.p.terminal.core.orUnexpectedError
import cash.p.terminal.core.toLocalizedString
import cash.p.terminal.modules.send.hardwareWalletErrorMessage
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.send_maybe_sent_title
import io.horizontalsystems.core.Translator

/** What a failed approve or revoke shows to the user. */
internal fun Throwable.approveErrorMessage(): String =
    hardwareWalletErrorMessage() ?: when (val failure = toTronFailure()) {
        is LocalizedException -> failure.toLocalizedString()
        is TransactionMaybeSentException -> Translator.getString(Res.string.send_maybe_sent_title)
        else -> (failure as? IllegalStateException)?.message.orUnexpectedError()
    }

package cash.p.terminal.modules.send

import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.orUnexpectedError
import cash.p.terminal.core.toCaution
import cash.p.terminal.core.toResString
import cash.p.terminal.core.unwrapIoCause
import cash.p.terminal.core.userMessage
import cash.p.terminal.ledger.ui.ledgerErrorMessageOrNull
import cash.p.terminal.resources.Hud_Text_NoInternet
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.swap_insufficient_fee_balance
import cash.p.terminal.strings.helpers.TranslatableString
import io.horizontalsystems.ethereumkit.api.jsonrpc.JsonRpc
import java.net.UnknownHostException

fun Throwable.toSendCaution(): HSCaution = when (val failure = unwrapIoCause()) {
    is UnknownHostException -> HSCaution(TranslatableString.ResString(Res.string.Hud_Text_NoInternet))
    is TransactionMaybeSentException -> failure.toCaution()
    is LocalizedException -> HSCaution(failure.toResString())
    is JsonRpc.ResponseError.RpcError ->
        HSCaution(TranslatableString.PlainString(failure.error.message.orUnexpectedError()))
    else -> HSCaution(TranslatableString.PlainString(ledgerErrorMessageOrNull(failure) ?: failure.userMessage))
}

/** Null on a hardware-wallet cancellation, which shows nothing. */
fun Throwable.sendFailureText(): String? = signingErrorText(toSendCaution().s.toString())

/** The exact text names the balance, so a hidden balance gets the generic one. */
fun TranslatableString.orHiddenBalanceText(balanceHidden: Boolean, coinCode: String): TranslatableString =
    if (balanceHidden) TranslatableString.ResString(Res.string.swap_insufficient_fee_balance, coinCode) else this

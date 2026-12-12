package cash.p.terminal.core

import cash.p.terminal.resources.Res
import cash.p.terminal.resources.unexpected_error
import io.horizontalsystems.core.Translator

fun String?.orUnexpectedError(): String =
    if (isNullOrBlank()) Translator.getString(Res.string.unexpected_error) else this

/** What to show the user for a failure; never the class name, which R8 renames. */
val Throwable.userMessage: String
    get() = message.orUnexpectedError()
